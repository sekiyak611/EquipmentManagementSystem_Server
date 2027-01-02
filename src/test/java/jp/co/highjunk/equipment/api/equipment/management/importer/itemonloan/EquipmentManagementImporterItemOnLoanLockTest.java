package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * I-03 今貸出中の情報のCSVを取り込むの同時操作（詳細設計 equipment/management/I-03_貸出中のCSV取り込み.md の8章の①〜⑧。
 * common.md 3.23）。別々のまとまりで動かすため、このテストには @Transactional を付けない。
 * 足した備品（管理番号は「I3L」で始める）と、その貸出は、テストのあとで消す。借用者は、最初からいる「開発 一般」。
 * ⑧（借用者の削除と同時。障害 ZPOP-497）だけは、テスト用の借用者（メールアドレスは「i3l-borrower」で始める）を足し、あとで消す。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("I-03 今貸出中の情報のCSVを取り込む（同時操作）")
class EquipmentManagementImporterItemOnLoanLockTest {

	private static final String SOUMU = "soumu@example.com";

	private static final String IPPAN = "ippan@example.com";

	private static final String BORROWER = "開発 一般";

	private static final String PREFIX = "I3L";

	private static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	private static final String NOT_FOUND = "管理番号が見つかりません";

	private static final String LENT_CANNOT_DELETE = "貸出中の備品は削除できません。先に返却を登録してください。";

	private static final int ROUNDS = 15;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	Clock clock;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	private RequestPostProcessor csrf;

	@BeforeEach
	void prepare() throws Exception {
		csrf = CsrfTestHelper.csrfToken(mockMvc);
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM loans WHERE equipment_id IN (SELECT id FROM equipment WHERE management_no LIKE ?)",
				PREFIX + "%");
		jdbc.update("DELETE FROM equipment WHERE management_no LIKE ?", PREFIX + "%");
		jdbc.update("DELETE FROM users WHERE email LIKE 'i3l-borrower%'");
	}

	// ---------------------------------------------------------------- 途中で失敗したとき

	@Test
	@DisplayName("2行目を足すときに重複禁止に当たった：400（その行のエラー）で、先に足した1行目の貸出も残らない（5章の No.1・No.8）")
	void nothingIsLeftWhenInsertFailsHalfway() throws Exception {
		long first = equipment("I3L-1");
		long second = equipment("I3L-2");
		activeLoan(second);
		// 読みの確かめ（Validator）を通して、INSERT で重複禁止に当てる
		doReturn(List.of()).when(loanCriteria).listByEquipmentIds(anyCollection());

		Result result = importCsv("I3L-1", "I3L-2");

		assertThat(result.getStatus()).as(result.getBody()).isEqualTo(400);
		assertThat(result.getBody()).contains(ALREADY_LENT);
		verify(loanCriteria, times(2)).insert(any());
		assertThat(loans(first)).isZero();
		assertThat(loans(second)).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ① 取り込みどうし

	@Test
	@DisplayName("① 同じ備品を違う順で同時に取り込む：15回とも、1つは 201、もう1つは 400（すでに貸し出されています）。503・500 にならない")
	void sameEquipmentsInReverseOrder() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			String a = "I3L-a" + round;
			String b = "I3L-b" + round;
			String c = "I3L-c" + round;
			long idA = equipment(a);
			long idB = equipment(b);
			long idC = equipment(c);

			List<Result> results = runAtTheSameTime(List.of(() -> importCsv(a, b, c), () -> importCsv(c, b, a)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactlyInAnyOrder(201, 400);
			assertThat(results).filteredOn(result -> result.getStatus() == 400)
					.extracting(Result::getBody).allSatisfy(body -> assertThat(body).contains(ALREADY_LENT));
			assertThat(List.of(activeLoans(idA), activeLoans(idB), activeLoans(idC))).as("%d 回目", round)
					.containsExactly(1, 1, 1);
		}
	}

	@Test
	@DisplayName("① 先の取り込みが貸出を足している間：あとの取り込みは備品の行で待ち、確定のあと 400（すでに貸し出されています）")
	void secondImportWaitsForTheFirst() throws Exception {
		long id = equipment("I3L-w");
		Gate gate = new Gate();
		stopBeforeInsert(gate, 1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> first = executor.submit(() -> importCsv("I3L-w"));
			gate.awaitReached();

			Future<Result> second = executor.submit(() -> importCsv("I3L-w"));
			verify(equipmentCriteria, timeout(5000).times(2)).listByIdsForUpdate(any());
			assertStillWaiting(second);

			gate.open();
			assertThat(first.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(second, 400, ALREADY_LENT);
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ② 取り込みと B-02

	@Test
	@DisplayName("② 取り込みと B-02（同じ備品）を同時に：15回とも、片方だけが成功し、貸出中の行は1つ。503・500 にならない")
	void importAndBorrowAtTheSameTime() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			String managementNo = "I3L-s" + round;
			long id = equipment(managementNo);

			List<Result> results = runAtTheSameTime(List.of(() -> importCsv(managementNo), () -> borrow(id)));

			Result imported = results.get(0);
			Result borrowed = results.get(1);
			if (imported.getStatus() == 201) {
				assertRejected(borrowed, 409, ALREADY_LENT);
			} else {
				assertRejected(imported, 400, ALREADY_LENT);
				assertThat(borrowed.getStatus()).as(borrowed.getBody()).isEqualTo(201);
			}
			assertThat(activeLoans(id)).as("%d 回目", round).isEqualTo(1);
		}
	}

	@Test
	@DisplayName("② 取り込みが先：B-02 は備品の行で待ち、確定のあと 409（すでに貸し出されています）")
	void importFirstThenBorrow() throws Exception {
		long id = equipment("I3L-f");
		Gate gate = new Gate();
		stopBeforeInsert(gate, 1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv("I3L-f"));
			gate.awaitReached();

			Future<Result> borrowing = executor.submit(() -> borrow(id));
			verify(equipmentCriteria, timeout(5000)).findByIdForUpdate(id);
			assertStillWaiting(borrowing);

			gate.open();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(borrowing, 409, ALREADY_LENT);
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isEqualTo(1);
	}

	@Test
	@DisplayName("② B-02 が先：取り込みは備品の行で待ち、確定のあと 400（すでに貸し出されています）")
	void borrowFirstThenImport() throws Exception {
		long id = equipment("I3L-g");
		Gate gate = new Gate();
		stopBeforeInsert(gate, 1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> borrowing = executor.submit(() -> borrow(id));
			gate.awaitReached();

			Future<Result> importing = executor.submit(() -> importCsv("I3L-g"));
			verify(equipmentCriteria, timeout(5000)).listByIdsForUpdate(any());
			assertStillWaiting(importing);

			gate.open();
			assertThat(borrowing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(importing, 400, ALREADY_LENT);
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ③ 取り込みと C-05

	@Test
	@DisplayName("③ 取り込みが先：取り込む備品の削除（C-05）は待ち、確定のあと 400（貸出中の備品は削除できません）")
	void importFirstThenDelete() throws Exception {
		long id = equipment("I3L-d");
		Gate gate = new Gate();
		stopBeforeInsert(gate, 1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv("I3L-d"));
			gate.awaitReached();

			Future<Result> deleting = executor.submit(() -> deleteEquipment(id));
			assertStillWaiting(deleting);

			gate.open();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(deleting, 400, LENT_CANNOT_DELETE);
		} finally {
			stop(executor, gate);
		}
		assertThat(deleted(id)).isFalse();
		assertThat(activeLoans(id)).isEqualTo(1);
	}

	@Test
	@DisplayName("③ C-05 が先：取り込みは待ち、確定のあと 400（管理番号が見つかりません）。削除済みの備品に貸出ができない")
	void deleteFirstThenImport() throws Exception {
		long id = equipment("I3L-e");
		Gate gate = new Gate();
		doAnswer(invocation -> {
			gate.reachedAndWait();
			return invocation.callRealMethod();
		}).when(equipmentCriteria).markDeleted(anyLong(), anyLong(), anyInt(), any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> deleting = executor.submit(() -> deleteEquipment(id));
			gate.awaitReached();

			Future<Result> importing = executor.submit(() -> importCsv("I3L-e"));
			verify(equipmentCriteria, timeout(5000)).listByIdsForUpdate(any());
			assertStillWaiting(importing);

			gate.open();
			assertThat(deleting.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
			assertRejected(importing, 400, NOT_FOUND);
		} finally {
			stop(executor, gate);
		}
		assertThat(deleted(id)).isTrue();
		assertThat(loans(id)).isZero();
	}

	// ---------------------------------------------------------------- ④ 取り込みと B-03 の返却

	@Test
	@DisplayName("④ B-03 が先（返却の確定の前）：取り込みは備品の行で待ち、確定のあと、返した備品を今日の貸出日で登録できる（201）")
	void returnFirstThenImport() throws Exception {
		long id = equipment("I3L-r");
		long loanId = activeLoan(id);
		Gate gate = new Gate();
		doAnswer(invocation -> {
			gate.reachedAndWait();
			return invocation.callRealMethod();
		}).when(equipmentCriteria).markConfirmed(anyLong(), any(), anyInt(), anyLong(), any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> returning = executor.submit(() -> returnLoan(loanId));
			gate.awaitReached();

			Future<Result> importing = executor.submit(() -> importCsvLentOn(today(), "I3L-r"));
			verify(equipmentCriteria, timeout(5000)).listByIdsForUpdate(any());
			assertStillWaiting(importing);

			gate.open();
			assertThat(returning.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
			Result result = importing.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).as(result.getBody()).isEqualTo(201);
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isEqualTo(1);
		assertThat(loans(id)).isEqualTo(2);
	}

	@Test
	@DisplayName("④ 取り込みが先（備品を押さえたあと）：B-03 は貸出を押さえたまま備品で待つ。取り込みは貸出を普通の読み方で読むので 400、返却は 200（503 にならない）")
	void importFirstThenReturn() throws Exception {
		long id = equipment("I3L-t");
		long loanId = activeLoan(id);
		Gate gate = new Gate();
		doAnswer(invocation -> {
			gate.reachedAndWait();
			return invocation.callRealMethod();
		}).when(loanCriteria).listByEquipmentIds(anyCollection());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsvLentOn(today(), "I3L-t"));
			gate.awaitReached();

			Future<Result> returning = executor.submit(() -> returnLoan(loanId));
			assertStillWaiting(returning);

			gate.open();
			assertRejected(importing.get(10, TimeUnit.SECONDS), 400, ALREADY_LENT);
			Result result = returning.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).as(result.getBody()).isEqualTo(200);
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isZero();
	}

	@Test
	@DisplayName("④ 取り込みと B-03 を同時に：15回とも、返却は 200、取り込みは 201 か 400。503・500 にならない")
	void importAndReturnAtTheSameTime() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			String managementNo = "I3L-u" + round;
			long id = equipment(managementNo);
			long loanId = activeLoan(id);

			List<Result> results = runAtTheSameTime(
					List.of(() -> importCsvLentOn(today(), managementNo), () -> returnLoan(loanId)));

			assertThat(results.get(1).getStatus()).as("%d 回目 返却 %s", round, results.get(1).getBody()).isEqualTo(200);
			assertThat(results.get(0).getStatus()).as("%d 回目 取り込み %s", round, results.get(0).getBody()).isIn(201, 400);
			assertThat(activeLoans(id)).as("%d 回目", round).isEqualTo(results.get(0).getStatus() == 201 ? 1 : 0);
		}
	}

	// ---------------------------------------------------------------- ⑤ 取り込みと D-02（返却日を空にする）

	@Test
	@DisplayName("⑤ D-02 が先：取り込みは備品の行で待ち、確定のあと 400（すでに貸し出されています）")
	void reopenFirstThenImport() throws Exception {
		long id = equipment("I3L-p");
		long returned = returnedLoan(id);
		Gate gate = new Gate();
		doAnswer(invocation -> {
			gate.reachedAndWait();
			return invocation.callRealMethod();
		}).when(loanCriteria).updateByIdAndVersion(anyLong(), anyInt(), any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> reopening = executor.submit(() -> reopen(returned));
			gate.awaitReached();

			Future<Result> importing = executor.submit(() -> importCsvLentOn(today().minusDays(1), "I3L-p"));
			verify(equipmentCriteria, timeout(5000)).listByIdsForUpdate(any());
			assertStillWaiting(importing);

			gate.open();
			assertThat(reopening.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
			assertRejected(importing, 400, ALREADY_LENT);
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isEqualTo(1);
		assertThat(loans(id)).isEqualTo(1);
	}

	@Test
	@DisplayName("⑤ 取り込みが先：D-02 は備品の行で待ち、確定のあと 400（新しい履歴があるので返却日を空にできない）。貸出中の行は1つ")
	void importFirstThenReopen() throws Exception {
		long id = equipment("I3L-q");
		long returned = returnedLoan(id);
		Gate gate = new Gate();
		stopBeforeInsert(gate, 1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsvLentOn(today().minusDays(1), "I3L-q"));
			gate.awaitReached();

			Future<Result> reopening = executor.submit(() -> reopen(returned));
			assertStillWaiting(reopening);

			gate.open();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(reopening, 400, "この履歴より新しい履歴があるため、返却日は空にできません");
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isEqualTo(1);
	}

	@Test
	@DisplayName("⑤ 取り込みと D-02（返却日を空にする）を同時に：15回とも、片方だけが成功し、貸出中の行は1つ。503・500 にならない")
	void importAndReopenAtTheSameTime() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			String managementNo = "I3L-v" + round;
			long id = equipment(managementNo);
			long returned = returnedLoan(id);

			List<Result> results = runAtTheSameTime(
					List.of(() -> importCsvLentOn(today().minusDays(1), managementNo), () -> reopen(returned)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目 %s / %s", round, results.get(0).getBody(),
					results.get(1).getBody()).isIn(List.of(201, 400), List.of(400, 200));
			assertThat(activeLoans(id)).as("%d 回目", round).isEqualTo(1);
		}
	}

	// ---------------------------------------------------------------- ⑥ 取り込みの途中の、別の備品の B-02

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	@DisplayName("⑥ 返却した直後の備品を取り込む途中の、隣の ID の別の備品の B-02：503・500 にならず、どちらも 201")
	void borrowOtherEquipmentDuringImport(boolean targetAlsoJustReturned) throws Exception {
		// ID の順：返した直後の備品 → B-02 で借りる備品 → 返した直後の備品
		long first = equipment("I3L-h1");
		long target = equipment("I3L-h2");
		long last = equipment("I3L-h3");
		Snapshot snapshot = new Snapshot();
		Gate gate = new Gate();
		ExecutorService executor = Executors.newFixedThreadPool(3);
		try {
			// 消した行の跡が残るように（InnoDB が片付けないように）、返却の前から読み取りのまとまりを開いておく
			snapshot.open(executor);
			returnedToday(first);
			returnedToday(last);
			if (targetAlsoJustReturned) {
				returnedToday(target);
			}
			// 1行目を足して、2行目を足す前で止める
			stopBeforeInsert(gate, 2);
			Future<Result> importing = executor.submit(() -> importCsvLentOn(today(), "I3L-h1", "I3L-h3"));
			gate.awaitReached();

			Future<Result> borrowing = executor.submit(() -> borrow(target));
			boolean waited = !doneWithin(borrowing, 3);
			gate.open();

			Result imported = importing.get(20, TimeUnit.SECONDS);
			Result borrowed = borrowing.get(20, TimeUnit.SECONDS);
			System.out.println("⑥ targetAlsoJustReturned=" + targetAlsoJustReturned + " B-02 が取り込みを待った=" + waited);
			assertThat(imported.getStatus()).as(imported.getBody()).isEqualTo(201);
			assertThat(borrowed.getStatus()).as(borrowed.getBody()).isEqualTo(201);
		} finally {
			gate.open();
			snapshot.close();
			stop(executor, gate);
		}
		assertThat(List.of(activeLoans(first), activeLoans(target), activeLoans(last))).containsExactly(1, 1, 1);
	}

	@Test
	@DisplayName("⑥ 返却した直後の備品が多いときに、取り込みと別の備品の B-02 を同時に：15回とも、どちらも 201。503・500 にならない")
	void borrowOtherEquipmentsAtTheSameTime() throws Exception {
		Snapshot snapshot = new Snapshot();
		ExecutorService executor = Executors.newSingleThreadExecutor();
		try {
			snapshot.open(executor);
			for (int round = 0; round < ROUNDS; round++) {
				String prefix = "I3L-m" + round + "-";
				List<Long> ids = new ArrayList<>();
				for (int i = 0; i < 6; i++) {
					ids.add(equipment(prefix + i));
					returnedToday(ids.get(i));
				}

				List<Result> results = runAtTheSameTime(List.of(
						() -> importCsvLentOn(today(), prefix + 0, prefix + 2, prefix + 4),
						() -> borrow(ids.get(1)),
						() -> borrow(ids.get(3)),
						() -> borrow(ids.get(5))));

				assertThat(results).extracting(Result::getStatus).as("%d 回目 %s", round,
						results.stream().map(Result::getBody).toList()).containsExactly(201, 201, 201, 201);
			}
		} finally {
			snapshot.close();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	// ---------------------------------------------------------------- ⑦ 取り込みの途中の、別の備品の B-03 の返却

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	@DisplayName("⑦ 返却した直後の備品を取り込む途中の、別の備品の B-03 の返却：503 にならず、取り込みは 201、返却は 200（CSV の行が ID の順でも逆でも）")
	void returnOtherEquipmentDuringImport(boolean reverseOrder) throws Exception {
		long first = equipment("I3L-k1");
		long last = equipment("I3L-k2");
		// 返す備品の ID は、取り込む2つより大きい
		long other = equipment("I3L-k3");
		long loanId = activeLoan(other);
		Snapshot snapshot = new Snapshot();
		Gate gate = new Gate();
		ExecutorService executor = Executors.newFixedThreadPool(3);
		try {
			snapshot.open(executor);
			returnedToday(first);
			returnedToday(last);
			stopBeforeInsert(gate, 2);
			Future<Result> importing = executor.submit(() -> reverseOrder
					? importCsvLentOn(today(), "I3L-k2", "I3L-k1")
					: importCsvLentOn(today(), "I3L-k1", "I3L-k2"));
			gate.awaitReached();

			Future<Result> returning = executor.submit(() -> returnLoan(loanId));
			doneWithin(returning, 3);
			gate.open();

			Result imported = importing.get(20, TimeUnit.SECONDS);
			Result returned = returning.get(20, TimeUnit.SECONDS);
			assertThat(imported.getStatus()).as(imported.getBody()).isEqualTo(201);
			assertThat(returned.getStatus()).as(returned.getBody()).isEqualTo(200);
		} finally {
			gate.open();
			snapshot.close();
			stop(executor, gate);
		}
		assertThat(List.of(activeLoans(first), activeLoans(last), activeLoans(other))).containsExactly(1, 1, 0);
	}

	@Test
	@DisplayName("⑥ 行の順が ID の大きい順で、返却した直後の備品があるときの、別の備品の B-02：503 にならず、どちらも 201")
	void borrowDuringImportInReverseOrder() throws Exception {
		long first = equipment("I3L-j1");
		long target = equipment("I3L-j2");
		long last = equipment("I3L-j3");
		Snapshot snapshot = new Snapshot();
		Gate gate = new Gate();
		ExecutorService executor = Executors.newFixedThreadPool(3);
		try {
			snapshot.open(executor);
			returnedToday(target);
			returnedToday(last);
			stopBeforeInsert(gate, 2);
			Future<Result> importing = executor.submit(() -> importCsvLentOn(today(), "I3L-j3", "I3L-j1"));
			gate.awaitReached();

			Future<Result> borrowing = executor.submit(() -> borrow(target));
			doneWithin(borrowing, 3);
			gate.open();

			Result imported = importing.get(20, TimeUnit.SECONDS);
			Result borrowed = borrowing.get(20, TimeUnit.SECONDS);
			assertThat(imported.getStatus()).as(imported.getBody()).isEqualTo(201);
			assertThat(borrowed.getStatus()).as(borrowed.getBody()).isEqualTo(201);
		} finally {
			gate.open();
			snapshot.close();
			stop(executor, gate);
		}
		assertThat(List.of(activeLoans(first), activeLoans(target), activeLoans(last))).containsExactly(1, 1, 1);
	}

	// ---------------------------------------------------------------- ⑧ 取り込みと借用者の削除（障害 ZPOP-497）

	@Test
	@DisplayName("⑧ 借用者の削除が先（削除にして、確定する前）：取り込みは借用者の行で待ち、確定のあと 400（この氏名のユーザがいません）。貸出ができない")
	void importWaitsForBorrowerDeletion() throws Exception {
		long borrower = borrower("取込 退職者", 1);
		long id = equipment("I3L-u1");
		Gate gate = new Gate();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> deletion = deleteAndHold(executor, borrower, gate);

			Future<Result> importing = executor.submit(() -> importCsvOf("取込 退職者", "I3L-u1"));
			verify(equipmentCriteria, timeout(5000)).listByIdsForUpdate(any());
			assertStillWaiting(importing);

			gate.open();
			deletion.get(10, TimeUnit.SECONDS);
			assertRejected(importing, 400, "この氏名のユーザがいません");
		} finally {
			stop(executor, gate);
		}
		assertThat(loans(id)).isZero();
	}

	@Test
	@DisplayName("⑧ 同じ氏名の2人の片方が、削除の確定の前：取り込みは待ち、確定のあと、残った1人に取り込む（201）")
	void importsToTheRemainingUserOfSameName() throws Exception {
		long removed = borrower("取込 同名", 1);
		long remaining = borrower("取込 同名", 2);
		long id = equipment("I3L-u2");
		Gate gate = new Gate();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> deletion = deleteAndHold(executor, removed, gate);

			Future<Result> importing = executor.submit(() -> importCsvOf("取込 同名", "I3L-u2"));
			verify(equipmentCriteria, timeout(5000)).listByIdsForUpdate(any());
			assertStillWaiting(importing);

			gate.open();
			deletion.get(10, TimeUnit.SECONDS);
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
		} finally {
			stop(executor, gate);
		}
		assertThat(jdbc.queryForObject("SELECT user_id FROM loans WHERE equipment_id = ?", Long.class, id))
				.isEqualTo(remaining);
	}

	@Test
	@DisplayName("⑧ 取り込みが先（借用者の行を押さえて、貸出を足す前）：借用者の削除は待ち、取り込みの確定のあとで進む")
	void deletionWaitsForImport() throws Exception {
		long borrower = borrower("取込 退職者", 1);
		long id = equipment("I3L-u3");
		Gate gate = new Gate();
		stopBeforeInsert(gate, 1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsvOf("取込 退職者", "I3L-u3"));
			gate.awaitReached();

			Future<Long> deletion = executor
					.submit(() -> transaction.execute(status -> markDeletedAndCountLent(borrower)));
			assertStillWaiting(deletion);

			gate.open();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			// 待ったあとの削除する側は、この貸出を数えられる
			assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(1);
		} finally {
			stop(executor, gate);
		}
		assertThat(activeLoans(id)).isEqualTo(1);
	}

	// ---------------------------------------------------------------- 道具

	@Getter
	@AllArgsConstructor
	private static class Result {

		private final int status;

		private final String body;
	}

	/** 処理を途中で止めるための合図 */
	private static class Gate {

		private final CountDownLatch reached = new CountDownLatch(1);

		private final CountDownLatch go = new CountDownLatch(1);

		void reachedAndWait() {
			reached.countDown();
			await(go);
		}

		void awaitReached() throws InterruptedException {
			assertThat(reached.await(10, TimeUnit.SECONDS)).isTrue();
		}

		void open() {
			go.countDown();
		}
	}

	/** 読み取りのまとまりを開いたままにする（InnoDB が、書き換える前の行の跡を片付けないようにする） */
	private class Snapshot {

		private final CountDownLatch read = new CountDownLatch(1);

		private final CountDownLatch end = new CountDownLatch(1);

		private Future<?> future;

		void open(ExecutorService executor) throws InterruptedException {
			future = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT COUNT(*) FROM loans", Integer.class);
				read.countDown();
				await(end);
			}));
			assertThat(read.await(10, TimeUnit.SECONDS)).isTrue();
		}

		void close() {
			end.countDown();
			try {
				if (future != null) {
					future.get(10, TimeUnit.SECONDS);
				}
			} catch (Exception ignored) {
				// 後始末
			}
		}
	}

	/** このテストだけの借用者を1人足して、ID を返す（number は、同じテストで2人入れるときの番号） */
	private long borrower(String name, int number) {
		String email = "i3l-borrower" + number + "@example.com";
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) VALUES (?, ?, ?, 2, NOW(), NOW())",
				"I3L-B" + number, name, email);
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	private void markDeleted(long userId) {
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", userId);
	}

	/** 削除する側（G-05）と同じ順：ユーザを削除にしてから、その人の貸出中の件数を数える（まとまりの中で呼ぶ） */
	private long markDeletedAndCountLent(long userId) {
		markDeleted(userId);
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM loans WHERE user_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				Long.class, userId);
	}

	/** ユーザを削除にして、確定せずに、合図（gate.open）まで待つ。削除にしたあとで返る。 */
	private Future<?> deleteAndHold(ExecutorService executor, long userId, Gate gate) throws InterruptedException {
		Future<?> deletion = executor.submit(() -> transaction.executeWithoutResult(status -> {
			markDeleted(userId);
			gate.reachedAndWait();
		}));
		gate.awaitReached();
		return deletion;
	}

	/** 借用者の氏名を指定した CSV（貸出日は10日前）を、総務が取り込む。 */
	private Result importCsvOf(String borrowerName, String managementNo) throws Exception {
		String content = "管理番号,借用者,貸出日,返却予定日\r\n" + managementNo + "," + borrowerName + ","
				+ today().minusDays(10).format(DateTimeFormatter.ISO_LOCAL_DATE) + ",\r\n";
		return send(SOUMU, multipart("/api/imports/loans").file(new MockMultipartFile("file", "a.csv", "text/csv",
				content.getBytes(StandardCharsets.UTF_8))));
	}

	/** number 回目の loans への INSERT の直前で止める（ほかの回は止めない）。 */
	private void stopBeforeInsert(Gate gate, int number) {
		AtomicInteger count = new AtomicInteger();
		doAnswer(invocation -> {
			if (count.incrementAndGet() == number) {
				gate.reachedAndWait();
			}
			return invocation.callRealMethod();
		}).when(loanCriteria).insert(any());
	}

	/** 全部の処理を、そろって動き出すように待たせてから、同時に動かし、結果を並べた順に返す。 */
	private List<Result> runAtTheSameTime(List<Callable<Result>> tasks) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
		CountDownLatch ready = new CountDownLatch(tasks.size());
		CountDownLatch go = new CountDownLatch(1);
		try {
			List<Future<Result>> futures = new ArrayList<>();
			for (Callable<Result> task : tasks) {
				futures.add(executor.submit(() -> {
					ready.countDown();
					go.await(10, TimeUnit.SECONDS);
					return task.call();
				}));
			}
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			go.countDown();
			List<Result> results = new ArrayList<>();
			for (Future<Result> future : futures) {
				results.add(future.get(60, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	/** 貸出日を10日前にして、総務が取り込む。 */
	private Result importCsv(String... managementNos) throws Exception {
		return importCsvLentOn(today().minusDays(10), managementNos);
	}

	/** 管理番号の行を並べた CSV（借用者は BORROWER、返却予定日はなし）を、総務が取り込む。 */
	private Result importCsvLentOn(LocalDate lentOn, String... managementNos) throws Exception {
		StringBuilder content = new StringBuilder("管理番号,借用者,貸出日,返却予定日\r\n");
		for (String managementNo : managementNos) {
			content.append(managementNo).append(',').append(BORROWER).append(',')
					.append(lentOn.format(DateTimeFormatter.ISO_LOCAL_DATE)).append(",\r\n");
		}
		return send(SOUMU, multipart("/api/imports/loans").file(new MockMultipartFile("file", "a.csv", "text/csv",
				content.toString().getBytes(StandardCharsets.UTF_8))));
	}

	/** B-02：一般社員が借りる。 */
	private Result borrow(long equipmentId) throws Exception {
		return send(IPPAN, post("/api/me/loans").contentType(MediaType.APPLICATION_JSON)
				.content("{\"equipmentId\":" + equipmentId + "}"));
	}

	/** B-03：一般社員が返す。 */
	private Result returnLoan(long loanId) throws Exception {
		return send(IPPAN, post("/api/me/loans/{loanId}/return", loanId));
	}

	/** C-05：総務が備品を削除する。 */
	private Result deleteEquipment(long equipmentId) throws Exception {
		return send(SOUMU, delete("/api/equipment/{id}", equipmentId));
	}

	/** D-02：総務が、returnedLoan で足した履歴の返却日を空にする。 */
	private Result reopen(long loanId) throws Exception {
		String body = "{\"userId\":" + userId(IPPAN) + ",\"lentOn\":\"" + today().minusDays(10)
				+ "\",\"dueOn\":null,\"returnedOn\":null,\"memo\":null,\"version\":0}";
		return send(SOUMU, put("/api/loans/{loanId}", loanId).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private Result send(String email, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
		LoginUser loginUser = new LoginUser(userId(email), LocalDateTime.now(clock));
		request.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of()))).with(csrf);
		var response = mockMvc.perform(request).andReturn().getResponse();
		return new Result(response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
	}

	private LocalDate today() {
		return LocalDate.now(clock);
	}

	private long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	/** 種別の ID が 1 の、管理中の備品を1件足して、ID を返す。 */
	private long equipment(String managementNo) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at) "
				+ "VALUES (?, 1, 'MANAGED', NOW(), NOW())", managementNo);
		return jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = ?", Long.class, managementNo);
	}

	/** 一般社員の貸出中の履歴（貸出日は10日前）を足して、ID を返す。 */
	private long activeLoan(long equipmentId) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) VALUES (?, ?, ?, NOW(), NOW())",
				equipmentId, userId(IPPAN), today().minusDays(10));
		return jdbc.queryForObject("SELECT MAX(id) FROM loans WHERE equipment_id = ?", Long.class, equipmentId);
	}

	/** 一般社員の返却した履歴（貸出日は10日前、返却日は5日前）を足して、ID を返す。 */
	private long returnedLoan(long equipmentId) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, NOW(), NOW())", equipmentId, userId(IPPAN), today().minusDays(10),
				today().minusDays(5));
		return jdbc.queryForObject("SELECT MAX(id) FROM loans WHERE equipment_id = ?", Long.class, equipmentId);
	}

	/** 貸出中の行を足してから返し、一意の索引に、消した行の跡を残す。 */
	private void returnedToday(long equipmentId) {
		long loanId = activeLoan(equipmentId);
		jdbc.update("UPDATE loans SET returned_on = ? WHERE id = ?", today(), loanId);
	}

	private int loans(long equipmentId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ?", Integer.class, equipmentId);
	}

	private int activeLoans(long equipmentId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				Integer.class, equipmentId);
	}

	private boolean deleted(long equipmentId) {
		return jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
				equipmentId);
	}

	private static void assertRejected(Future<Result> future, int status, String message) throws Exception {
		assertRejected(future.get(10, TimeUnit.SECONDS), status, message);
	}

	private static void assertRejected(Result result, int status, String message) {
		assertThat(result.getStatus()).as(result.getBody()).isEqualTo(status);
		assertThat(result.getBody()).contains(message);
	}

	/** 1秒待っても終わらないこと（行のロックを待っている）。 */
	private static void assertStillWaiting(Future<?> future) {
		assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	private static boolean doneWithin(Future<?> future, int seconds) throws Exception {
		try {
			future.get(seconds, TimeUnit.SECONDS);
			return true;
		} catch (TimeoutException e) {
			return false;
		}
	}

	private static void stop(ExecutorService executor, Gate gate) throws InterruptedException {
		gate.open();
		executor.shutdownNow();
		executor.awaitTermination(10, TimeUnit.SECONDS);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}

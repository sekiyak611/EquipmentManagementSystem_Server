package jp.co.highjunk.equipment.api.equipment.management.importer.item;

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

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * I-02 備品のCSVを取り込むの同時操作（詳細設計 equipment/management/I-02_備品のCSV取り込み.md の8章の①〜⑤。
 * common.md 3.23）。別々のまとまりで動かすため、このテストには @Transactional を付けない。
 * 足した備品と種別は、テストのあとで消す。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("I-02 備品のCSVを取り込む（同時操作）")
class EquipmentManagementImporterItemLockTest {

	private static final String SOUMU = "soumu@example.com";

	/** 最初のデータの、ID がいちばん小さい種別（順番の行）、E（モニター）、いちばん大きい ID の種別 */
	private static final long ORDER_ROW_ID = 1L;

	private static final long MONITOR_ID = 5L;

	private static final long LAST_ID = 6L;

	private static final String HEADER = "管理番号,メーカー,モデル,シリアルNo,サイズ,解像度,昇降,ピボット,購入日,保証期日,廃棄日,管理状態,最終確認日,備考";

	private static final String USED_BY_IMPORT = "この管理番号はすでに登録されています";

	private static final String USED_BY_ENTRY = "この管理番号はすでに使われています";

	private static final String NO_CATEGORY = "管理番号の頭文字に合う種別がありません";

	private static final String IN_USE = "この種別の備品があるため削除できません";

	/** このテストで足す種別の名前の頭と、頭文字（最初のデータにない文字） */
	private static final String CATEGORY_NAME = "IL種別";

	private static final String INITIAL = "Q";

	private static final int ROUNDS = 15;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@MockitoSpyBean
	CategoryCriteria categoryCriteria;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	private long maxEquipmentId;

	private long maxCategoryId;

	@BeforeEach
	void remember() {
		maxEquipmentId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM equipment", Long.class);
		maxCategoryId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM categories", Long.class);
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM equipment WHERE id > ?", maxEquipmentId);
		jdbc.update("DELETE FROM categories WHERE id > ?", maxCategoryId);
	}

	// ---------------------------------------------------------------- 途中で失敗したとき

	@Test
	@DisplayName("2行目を足すときに重複禁止に当たった：400（その行のエラー）で、先に足した1行目も残らない（5章の No.1・No.8）")
	void nothingIsLeftWhenInsertFailsHalfway() throws Exception {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at) "
				+ "VALUES ('AIL-used', ?, 'MANAGED', NOW(), NOW())", ORDER_ROW_ID);
		// 読みの確かめ（Validator）を通して、INSERT で重複禁止に当てる
		doReturn(List.of()).when(equipmentCriteria).listByManagementNos(anyCollection());

		Result result = importCsv(CsrfTestHelper.csrfToken(mockMvc), "AIL-1", "AIL-used");

		assertThat(result.getStatus()).as(result.getBody()).isEqualTo(400);
		assertThat(result.getBody()).contains(USED_BY_IMPORT);
		verify(equipmentCriteria, times(2)).insert(any());
		assertThat(equipmentCount("AIL-1")).isZero();
		assertThat(equipmentCount()).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ① 取り込みどうし

	@Test
	@DisplayName("① 同じ番号を違う順で同時に取り込む：15回とも、1つは 201、もう1つは 400（すでに登録されています）。503・500 にならない")
	void sameNumbersInReverseOrderAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			String a = "AIL-a" + round;
			String b = "EIL-b" + round;
			String c = "AIL-c" + round;

			List<Result> results = runAtTheSameTime(List.of(
					() -> importCsv(csrf, a, b, c),
					() -> importCsv(csrf, c, b, a)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactlyInAnyOrder(201, 400);
			assertThat(results).filteredOn(result -> result.getStatus() == 400)
					.extracting(Result::getBody).allSatisfy(body -> assertThat(body).contains(USED_BY_IMPORT));
		}
		assertThat(equipmentCount()).isEqualTo(ROUNDS * 3);
	}

	@Test
	@DisplayName("① 先の取り込みが備品を足している間：あとの取り込みは順番の行で待ち（ほかの行は押さえない）、確定のあと 400（すでに登録されています）")
	void secondImportWaitsForTheFirst() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> first = executor.submit(() -> importCsv(csrf, "AIL-w"));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> second = executor.submit(() -> importCsv(csrf, "AIL-w"));
			// 先の取り込みが順番の行を2回（順番の行と、読み直しのあと）、あとの取り込みが1回読みに行く
			verify(categoryCriteria, timeout(5000).times(3)).findByIdForUpdate(ORDER_ROW_ID);
			assertStillWaiting(second);
			verify(categoryCriteria, times(1)).findByIdForUpdate(LAST_ID);

			go.countDown();
			assertThat(first.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(second, USED_BY_IMPORT);
		} finally {
			stop(executor, go);
		}
		assertThat(equipmentCount()).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ② 取り込みと C-03

	@Test
	@DisplayName("② 取り込みと C-03（同じ番号）を同時に：15回とも、1つは 201、もう1つは 400。503・500 にならず、番号は1つだけ")
	void importAndEntryAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			String managementNo = "EIL-s" + round;

			List<Result> results = runAtTheSameTime(List.of(
					() -> importCsv(csrf, managementNo),
					() -> entry(csrf, managementNo, MONITOR_ID)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactlyInAnyOrder(201, 400);
			// 負けたのがどちらでも、管理番号の重なりの 400
			if (results.get(0).getStatus() == 400) {
				assertThat(results.get(0).getBody()).contains(USED_BY_IMPORT);
			} else {
				assertThat(results.get(1).getBody()).contains(USED_BY_ENTRY);
			}
			assertThat(equipmentCount(managementNo)).isEqualTo(1);
		}
	}

	@Test
	@DisplayName("② 取り込みが先：C-03 は種別の行で待ち、確定のあと 400（すでに使われています）。番号は1つだけ")
	void importFirstThenEntry() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv(csrf, "EIL-f"));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> entry = executor.submit(() -> entry(csrf, "EIL-f", MONITOR_ID));
			verify(categoryCriteria, timeout(5000)).findByIdForShare(MONITOR_ID);
			assertStillWaiting(entry);

			go.countDown();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(entry, USED_BY_ENTRY);
		} finally {
			stop(executor, go);
		}
		assertThat(equipmentCount("EIL-f")).isEqualTo(1);
	}

	@Test
	@DisplayName("② C-03 が先：取り込みは種別の行で待ち、確定のあと 400（すでに登録されています）。番号は1つだけ")
	void entryFirstThenImport() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> entry = executor.submit(() -> entry(csrf, "EIL-g", MONITOR_ID));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> importing = executor.submit(() -> importCsv(csrf, "EIL-g"));
			verify(categoryCriteria, timeout(5000)).findByIdForUpdate(MONITOR_ID);
			assertStillWaiting(importing);

			go.countDown();
			assertThat(entry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(importing, USED_BY_IMPORT);
		} finally {
			stop(executor, go);
		}
		assertThat(equipmentCount("EIL-g")).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ③ 取り込みと K-04

	@Test
	@DisplayName("③ 取り込みが先：取り込みで使う種別の削除（K-04）は待ち、確定のあと 400（備品があるため削除できません）")
	void importFirstThenCategoryDelete() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long categoryId = insertCategory();
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv(csrf, INITIAL + "IL-1"));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> deleting = executor.submit(() -> deleteCategory(csrf, categoryId));
			// 取り込みの1回と、K-04 の1回
			verify(categoryCriteria, timeout(5000).times(2)).findByIdForUpdate(categoryId);
			assertStillWaiting(deleting);

			go.countDown();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertRejected(deleting, IN_USE);
		} finally {
			stop(executor, go);
		}
		assertThat(deleted(categoryId)).isFalse();
		assertThat(equipmentCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("③ K-04 が先：取り込みは待ち、確定のあと 400（頭文字に合う種別がありません）。削除済みの種別の備品はできない")
	void categoryDeleteFirstThenImport() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long categoryId = insertCategory();
		CountDownLatch beforeDelete = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		doAnswer(invocation -> {
			beforeDelete.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(categoryCriteria).markDeleted(anyLong(), anyLong(), anyInt(), any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> deleting = executor.submit(() -> deleteCategory(csrf, categoryId));
			assertThat(beforeDelete.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> importing = executor.submit(() -> importCsv(csrf, INITIAL + "IL-1"));
			verify(categoryCriteria, timeout(5000).times(2)).findByIdForUpdate(categoryId);
			assertStillWaiting(importing);

			go.countDown();
			assertThat(deleting.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
			assertRejected(importing, NO_CATEGORY);
		} finally {
			stop(executor, go);
		}
		assertThat(deleted(categoryId)).isTrue();
		assertThat(equipmentCount()).isZero();
	}

	// ---------------------------------------------------------------- ④⑤ 取り込みと K-02

	@Test
	@DisplayName("④ 取り込み中の K-02：順番の行で待ち、取り込みの確定のあと 201")
	void categoryEntryWaitsForImport() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv(csrf, "AIL-k"));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> categoryEntry = executor.submit(() -> entryCategory(csrf));
			verify(categoryCriteria, timeout(5000)).findByIdForShare(ORDER_ROW_ID);
			assertStillWaiting(categoryEntry);

			go.countDown();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertThat(categoryEntry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
		} finally {
			stop(executor, go);
		}
	}

	@Test
	@DisplayName("⑤ K-02 が種別を足している途中（確定の前）に取り込みを始める：確定のあと、足した種別の頭文字の行も登録できる")
	void importStartedWhileCategoryIsBeingAdded() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		// 種別の行を足したあと、確定する前で、K-02 を止める
		doAnswer(invocation -> {
			Object result = invocation.callRealMethod();
			inserted.countDown();
			await(go);
			return result;
		}).when(categoryCriteria).insert(any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> categoryEntry = executor.submit(() -> entryCategory(csrf));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> importing = executor.submit(() -> importCsv(csrf, INITIAL + "IL-1"));
			verify(categoryCriteria, timeout(5000)).findByIdForUpdate(ORDER_ROW_ID);
			assertStillWaiting(importing);

			go.countDown();
			assertThat(categoryEntry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			Result result = importing.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).as(result.getBody()).isEqualTo(201);
		} finally {
			stop(executor, go);
		}
		assertThat(jdbc.queryForObject("SELECT category_id FROM equipment WHERE management_no = ?", Long.class,
				INITIAL + "IL-1")).isEqualTo(
						jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, CATEGORY_NAME));
	}

	// ---------------------------------------------------------------- 道具

	@Getter
	@AllArgsConstructor
	private static class Result {

		private final int status;

		private final String body;
	}

	/** 最初の equipment への INSERT の直前で止める（2つ目からの INSERT は止めない）。 */
	private void stopBeforeFirstInsert(CountDownLatch reached, CountDownLatch go) {
		AtomicBoolean first = new AtomicBoolean(true);
		doAnswer(invocation -> {
			if (first.getAndSet(false)) {
				reached.countDown();
				await(go);
			}
			return invocation.callRealMethod();
		}).when(equipmentCriteria).insert(any());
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
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	/** 管理番号と管理状態（管理中）だけの行を並べた CSV を取り込む。 */
	private Result importCsv(RequestPostProcessor csrf, String... managementNos) throws Exception {
		StringBuilder content = new StringBuilder(HEADER).append("\r\n");
		for (String managementNo : managementNos) {
			content.append(managementNo).append(",,,,,,,,,,,管理中,,\r\n");
		}
		return send(csrf, multipart("/api/imports/equipment").file(new MockMultipartFile("file", "a.csv", "text/csv",
				content.toString().getBytes(StandardCharsets.UTF_8))));
	}

	/** C-03 で備品を1件登録する。 */
	private Result entry(RequestPostProcessor csrf, String managementNo, long categoryId) throws Exception {
		return send(csrf, post("/api/equipment").contentType(MediaType.APPLICATION_JSON)
				.content("{\"managementNo\":\"" + managementNo + "\",\"categoryId\":" + categoryId + "}"));
	}

	/** K-02 で種別を足す。 */
	private Result entryCategory(RequestPostProcessor csrf) throws Exception {
		return send(csrf, post("/api/categories").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"" + CATEGORY_NAME + "\",\"initial\":\"" + INITIAL + "\"}"));
	}

	/** K-04 で種別を消す。 */
	private Result deleteCategory(RequestPostProcessor csrf, long categoryId) throws Exception {
		return send(csrf, delete("/api/categories/{id}", categoryId));
	}

	/** 総務として送る。 */
	private Result send(RequestPostProcessor csrf, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
		LoginUser loginUser = new LoginUser(
				jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, SOUMU), LocalDateTime.now());
		request.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of()))).with(csrf);
		var response = mockMvc.perform(request).andReturn().getResponse();
		return new Result(response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
	}

	/** このテストで使う種別を1つ入れて、ID を返す（最初のデータの種別は、消すテストに使わない）。 */
	private long insertCategory() {
		jdbc.update("INSERT INTO categories (name, initial, created_at, updated_at) VALUES (?, ?, NOW(), NOW())",
				CATEGORY_NAME, INITIAL);
		return jdbc.queryForObject("SELECT id FROM categories WHERE name = ? AND deleted_at IS NULL", Long.class,
				CATEGORY_NAME);
	}

	private boolean deleted(long categoryId) {
		return jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM categories WHERE id = ?", Boolean.class,
				categoryId);
	}

	private int equipmentCount() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE id > ?", Integer.class, maxEquipmentId);
	}

	private int equipmentCount(String managementNo) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE management_no = ?", Integer.class,
				managementNo);
	}

	/** 待っていた処理が、400 で、message の文を返すこと。 */
	private static void assertRejected(Future<Result> future, String message) throws Exception {
		Result result = future.get(10, TimeUnit.SECONDS);
		assertThat(result.getStatus()).as(result.getBody()).isEqualTo(400);
		assertThat(result.getBody()).contains(message);
	}

	/** 1秒待っても終わらないこと（行のロックを待っている）。 */
	private static void assertStillWaiting(Future<?> future) {
		assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	private static void stop(ExecutorService executor, CountDownLatch go) throws InterruptedException {
		go.countDown();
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

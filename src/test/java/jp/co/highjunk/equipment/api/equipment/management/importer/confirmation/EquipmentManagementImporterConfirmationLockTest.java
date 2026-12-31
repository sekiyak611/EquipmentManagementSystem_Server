package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.model.EquipmentManagementImporterConfirmationRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.service.EquipmentManagementImporterConfirmationService;
import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.service.EquipmentManagementImporterConfirmationServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;

/**
 * E-02 の、同時に操作されたときの守りと、途中で失敗したときの動き（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md の8章）のテスト。
 * E-02 は、備品の行だけを、備品の ID の昇順に押さえる。C-04（備品を変える。ここでは廃棄にする）と B-04（確認した）の本物の Service と
 * 組み合わせる。先に動く側は、外側のまとまりの中で Service を呼び、確定させずに待たせる（押さえた行は、確定まで放されない）。
 * 「待たされている」ことは、あとの側が終わらないこと（1秒）と、そのあとの結果で確かめる。遅い機械でも、動き出す前に確かめてしまわないよう、
 * 先に別の備品で1回ずつ動かして、温めておく。
 * 2つのまとまりを別々に確定させるので、@Transactional を付けない。入れた行は、管理番号の頭で見つけて、テストが終わるたびに消す。
 */
@SpringBootTest
@DisplayName("E-02 確認日を入れたCSVを取り込む：同時に操作されたとき・途中で失敗したとき")
class EquipmentManagementImporterConfirmationLockTest {

	/** このテストが入れる備品の管理番号の頭（ほかのテストと重ならない名前にする） */
	static final String PREFIX = "E2LOCK";

	static final String HEADER = "管理番号,種別,メーカー,モデル,前回の最終確認日,確認日";

	/** MySQL のエラー番号：NOWAIT で行を押さえられない（ER_LOCK_NOWAIT） */
	static final int ER_LOCK_NOWAIT = 3572;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	Clock clock;

	@Autowired
	EquipmentManagementImporterConfirmationService importService;

	@Autowired
	EquipmentManagementUpdateItemService updateService;

	@Autowired
	EquipmentMineUpdateItemService confirmService;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	/** 日付が変わる直前（深夜0時の1分前から。繰り返すテストがあるため長めにする）なら、0時を過ぎるまで待つ */
	@BeforeEach
	void waitIfNearMidnight() throws InterruptedException {
		LocalTime now = LocalTime.now(clock);
		if (now.isAfter(LocalTime.of(23, 59, 0))) {
			Thread.sleep(Duration.between(now, LocalTime.MAX).toMillis() + 1500);
		}
	}

	@AfterEach
	void cleanUpRows() {
		jdbc.update("DELETE FROM loans WHERE equipment_id IN (SELECT id FROM equipment WHERE management_no LIKE ?)",
				PREFIX + "%");
		jdbc.update("DELETE FROM equipment WHERE management_no LIKE ?", PREFIX + "%");
	}

	// ---------- C-04（廃棄にする）との組み合わせ ----------

	@Test
	@DisplayName("C-04 が先に廃棄にして、確定する前：E-02 は待たされ、確定したあとの値で確かめて「廃棄した備品です」。何も更新しない")
	void waitsForDisposal() throws Exception {
		warmUp();
		long id = equipment(PREFIX + "1");
		long other = equipment(PREFIX + "2");
		CountDownLatch done = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> disposing = executor.submit(() -> transaction.executeWithoutResult(status -> {
				dispose(id);
				done.countDown();
				await(commit);
			}));
			assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> importing = executor.submit(() -> importCsv(PREFIX + "2", PREFIX + "1"));
			assertThatThrownBy(() -> importing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			disposing.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> importing.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOfSatisfying(CsvErrorException.class, e -> assertThat(e.getErrors())
							.extracting("row", "managementNo", "message")
							.containsExactly(org.assertj.core.api.Assertions.tuple(3, PREFIX + "1", "E00050")));
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(row(id).get("status")).isEqualTo("DISPOSED");
		assertThat(row(id).get("version")).isEqualTo(1); // C-04 の分だけ
		assertThat(row(other).get("version")).isEqualTo(0);
		assertThat(row(other).get("last_confirmed_on")).isNull();
	}

	@Test
	@DisplayName("E-02 が先に行を押さえて、確定する前：C-04 は待たされ、確定したあとは version が変わっているので 409。確認日は残る")
	void disposalWaitsForImport() throws Exception {
		warmUp();
		long id = equipment(PREFIX + "1");
		CountDownLatch done = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> importing = executor.submit(() -> transaction.executeWithoutResult(status -> {
				importCsv(PREFIX + "1");
				done.countDown();
				await(commit);
			}));
			assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> disposing = executor.submit(() -> dispose(id));
			assertThatThrownBy(() -> disposing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			importing.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> disposing.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(ConflictException.class);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(row(id).get("status")).isEqualTo("MANAGED");
		assertThat(row(id).get("version")).isEqualTo(1);
		assertThat(row(id).get("last_confirmed_on")).hasToString(yesterday().toString());
	}

	// ---------- B-04（確認した）との組み合わせ ----------

	@Test
	@DisplayName("B-04 が先に「確認した」にして、確定する前：E-02 は待たされ、確定したあとの最終確認日（今日）より古いので、更新しないで「古い」に数える")
	void waitsForConfirmation() throws Exception {
		long userId = ippanId();
		warmUp();
		long id = lentEquipment(PREFIX + "1", userId);
		CountDownLatch done = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> confirming = executor.submit(() -> transaction.executeWithoutResult(status -> {
				confirm(userId, id);
				done.countDown();
				await(commit);
			}));
			assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

			Future<EquipmentManagementImporterConfirmationRestOutDto> importing = executor
					.submit(() -> importCsv(PREFIX + "1"));
			assertThatThrownBy(() -> importing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			confirming.get(10, TimeUnit.SECONDS);
			EquipmentManagementImporterConfirmationRestOutDto result = importing.get(10, TimeUnit.SECONDS);
			assertThat(result.getUpdatedCount()).isZero();
			assertThat(result.getOlderCount()).isEqualTo(1);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(row(id).get("last_confirmed_on")).hasToString(today().toString());
		assertThat(row(id).get("version")).isEqualTo(1);
	}

	@Test
	@DisplayName("E-02 が先に行を押さえて、確定する前：B-04 は待たされ、確定したあとで成功する（version は2つ増え、最終確認日は今日）")
	void confirmationWaitsForImport() throws Exception {
		long userId = ippanId();
		warmUp();
		long id = lentEquipment(PREFIX + "1", userId);
		CountDownLatch done = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> importing = executor.submit(() -> transaction.executeWithoutResult(status -> {
				importCsv(PREFIX + "1");
				done.countDown();
				await(commit);
			}));
			assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> confirming = executor.submit(() -> confirm(userId, id));
			assertThatThrownBy(() -> confirming.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			importing.get(10, TimeUnit.SECONDS);
			confirming.get(10, TimeUnit.SECONDS);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(row(id).get("last_confirmed_on")).hasToString(today().toString());
		assertThat(row(id).get("version")).isEqualTo(2);
	}

	@Test
	@DisplayName("E-02（行は大きい ID が先）と B-04 を、同じ2つの備品に、何度同時に動かしても、デッドロックせず、両方成功する")
	void doesNotDeadlockWithConfirmation() throws Exception {
		long userId = ippanId();
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 15; round++) {
				String smallNo = PREFIX + "S" + round;
				String largeNo = PREFIX + "L" + round;
				long small = lentEquipment(smallNo, userId);
				long large = lentEquipment(largeNo, userId);
				CountDownLatch start = new CountDownLatch(1);
				Future<?> importing = executor.submit(() -> {
					await(start);
					importCsv(largeNo, smallNo);
				});
				Future<?> confirming = executor.submit(() -> {
					await(start);
					confirm(userId, large, small);
				});
				start.countDown();
				importing.get(20, TimeUnit.SECONDS);
				confirming.get(20, TimeUnit.SECONDS);

				// どちらが先でも、最終確認日は今日。E-02 が先なら version は2（取込と確認）、B-04 が先なら1（E-02 は「古い」）
				for (long id : new long[] { small, large }) {
					assertThat(row(id).get("last_confirmed_on")).hasToString(today().toString());
					assertThat(row(id).get("version")).isIn(1, 2);
				}
				assertThat(row(small).get("version")).isEqualTo(row(large).get("version"));
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 押さえる行と順番 ----------

	@Test
	@DisplayName("備品を、CSV の行の順ではなく、ID の昇順に押さえる：小さい ID の備品を別の人が押さえている間、E-02 は、大きい ID の備品を、まだ押さえていない")
	void locksInAscendingOrder() throws Exception {
		warmUp();
		long small = equipment(PREFIX + "1");
		long large = equipment(PREFIX + "2");
		assertThat(small).isLessThan(large);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> holder = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, small);
				locked.countDown();
				await(release);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> importing = executor.submit(() -> importCsv(PREFIX + "2", PREFIX + "1"));
			assertThatThrownBy(() -> importing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
			assertThat(canLockNowait("equipment", large)).as("大きい ID の備品は、まだ押さえられていない").isTrue();

			release.countDown();
			holder.get(10, TimeUnit.SECONDS);
			importing.get(10, TimeUnit.SECONDS);
		} finally {
			release.countDown();
			stop(executor);
		}
		assertThat(row(small).get("version")).isEqualTo(1);
		assertThat(row(large).get("version")).isEqualTo(1);
	}

	@Test
	@DisplayName("押さえるのは、確認日のある行の備品だけ：間の ID の備品（CSV にない・確認日が空）、種別、貸出履歴は、押さえない")
	void locksOnlyTargetRows() throws Exception {
		long userId = ippanId();
		warmUp();
		long first = lentEquipment(PREFIX + "1", userId);
		long notInFile = equipment(PREFIX + "2");
		long blank = equipment(PREFIX + "3");
		long last = equipment(PREFIX + "4");
		long loanId = jdbc.queryForObject("SELECT id FROM loans WHERE equipment_id = ?", Long.class, first);
		CountDownLatch done = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(1);
		try {
			Future<?> importing = executor.submit(() -> transaction.executeWithoutResult(status -> {
				importService.importCsv(new EquipmentManagementImporterConfirmationServiceInDto(
						csv(line(PREFIX + "1", yesterday()), PREFIX + "3,PC,,,,", line(PREFIX + "4", yesterday())),
						soumuId()));
				done.countDown();
				await(commit);
			}));
			assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

			assertThat(canLockNowait("equipment", first)).as("対象の備品は押さえている").isFalse();
			assertThat(canLockNowait("equipment", last)).as("対象の備品は押さえている").isFalse();
			assertThat(canLockNowait("equipment", notInFile)).as("CSV にない備品").isTrue();
			assertThat(canLockNowait("equipment", blank)).as("確認日が空の行の備品").isTrue();
			assertThat(canLockNowait("categories", 1)).as("種別").isTrue();
			assertThat(canLockNowait("loans", loanId)).as("貸出履歴").isTrue();

			commit.countDown();
			importing.get(10, TimeUnit.SECONDS);
		} finally {
			commit.countDown();
			stop(executor);
		}
	}

	@Test
	@DisplayName("管理番号を読んだあと、押さえる前に削除された備品：「管理番号が見つかりません」。何も更新しない")
	void deletedWhileWaiting() throws Exception {
		warmUp();
		long id = equipment(PREFIX + "1");
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> deleting = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.update("UPDATE equipment SET deleted_at = ?, version = version + 1 WHERE id = ?",
						LocalDateTime.now(clock), id);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> importing = executor.submit(() -> importCsv(PREFIX + "1"));
			assertThatThrownBy(() -> importing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			deleting.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> importing.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOfSatisfying(CsvErrorException.class, e -> assertThat(e.getErrors())
							.extracting("row", "managementNo", "message")
							.containsExactly(org.assertj.core.api.Assertions.tuple(2, PREFIX + "1", "E00049")));
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(row(id).get("version")).isEqualTo(1);
		assertThat(row(id).get("last_confirmed_on")).isNull();
	}

	@Test
	@DisplayName("管理番号を読んだあと、押さえる前に管理番号が変わった備品：「管理番号が見つかりません」。何も更新しない")
	void renamedWhileWaiting() throws Exception {
		warmUp();
		long id = equipment(PREFIX + "1");
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> renaming = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.update("UPDATE equipment SET management_no = ?, version = version + 1 WHERE id = ?", PREFIX + "9",
						id);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> importing = executor.submit(() -> importCsv(PREFIX + "1"));
			assertThatThrownBy(() -> importing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			renaming.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> importing.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOfSatisfying(CsvErrorException.class, e -> assertThat(e.getErrors())
							.extracting("row", "managementNo", "message")
							.containsExactly(org.assertj.core.api.Assertions.tuple(2, PREFIX + "1", "E00049")));
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(row(id).get("version")).isEqualTo(1);
		assertThat(row(id).get("last_confirmed_on")).isNull();
	}

	// ---------- 読み書きの回数 ----------

	@Test
	@DisplayName("備品を読むのは、行の数に関係なく1回ずつ。更新は、行ごとではなく、確認日ごとに1回")
	void readsOnceAndUpdatesPerDate() {
		equipment(PREFIX + "1");
		equipment(PREFIX + "2");
		equipment(PREFIX + "3");
		clearInvocations(equipmentCriteria);

		importService.importCsv(new EquipmentManagementImporterConfirmationServiceInDto(csv(
				line(PREFIX + "1", yesterday()), line(PREFIX + "2", yesterday().minusDays(1)),
				line(PREFIX + "3", yesterday())), soumuId()));

		verify(equipmentCriteria, times(1)).listByManagementNos(any());
		verify(equipmentCriteria, times(1)).listByIdsForUpdate(anyList());
		verify(equipmentCriteria, times(2)).markConfirmedByIds(anyList(), any(LocalDate.class),
				any(LocalDateTime.class), anyLong());
	}

	// ---------- 途中で失敗したとき ----------

	@Test
	@DisplayName("2つ目の確認日の更新で失敗した：先に更新した1つ目の確認日も元に戻る（1つのまとまり）")
	void rollsBackWhenSecondUpdateFails() {
		long first = equipment(PREFIX + "1");
		long second = equipment(PREFIX + "2");
		LocalDate later = yesterday();
		doThrow(new IllegalStateException("備品の更新の失敗")).when(equipmentCriteria).markConfirmedByIds(anyList(),
				eq(later), any(LocalDateTime.class), anyLong());

		byte[] content = csv(line(PREFIX + "1", later.minusDays(1)), line(PREFIX + "2", later));
		assertThatThrownBy(() -> importService
				.importCsv(new EquipmentManagementImporterConfirmationServiceInDto(content, soumuId())))
				.isInstanceOf(IllegalStateException.class).hasMessage("備品の更新の失敗");
		// 1つ目の確認日の更新は、実際に動いている（動いたうえで、元に戻る）
		verify(equipmentCriteria).markConfirmedByIds(anyList(), eq(later.minusDays(1)), any(LocalDateTime.class),
				anyLong());

		for (long id : new long[] { first, second }) {
			assertThat(row(id).get("last_confirmed_on")).isNull();
			assertThat(row(id).get("version")).isEqualTo(0);
		}
	}

	// ---------- 道具 ----------

	/** 渡した順の行で、確認日を昨日にして取り込む（日本時間の今日より前なので、未来にならない） */
	private EquipmentManagementImporterConfirmationRestOutDto importCsv(String... managementNos) {
		String[] lines = new String[managementNos.length];
		for (int i = 0; i < managementNos.length; i++) {
			lines[i] = line(managementNos[i], yesterday());
		}
		return importService
				.importCsv(new EquipmentManagementImporterConfirmationServiceInDto(csv(lines), soumuId()));
	}

	/** C-04 で、廃棄にする（画面を開いたときの version は 0） */
	private void dispose(long equipmentId) {
		updateService.update(new EquipmentManagementUpdateItemServiceInDto(equipmentId, 0, 1L, EquipmentStatus.DISPOSED,
				null, null, null, null, null, null, null, null, null, today(), null, soumuId()));
	}

	/** B-04 で「確認した」にする */
	private void confirm(long userId, long... equipmentIds) {
		confirmService.confirm(new EquipmentMineUpdateItemServiceInDto(
				java.util.Arrays.stream(equipmentIds).boxed().toList(), userId));
	}

	/** 別の備品で、3つの操作を1回ずつ動かし、最初の呼び出しの遅さが、待ちの確かめに混ざらないようにする。 */
	private void warmUp() {
		long userId = ippanId();
		long disposed = equipment(PREFIX + "W1");
		long confirmed = lentEquipment(PREFIX + "W2", userId);
		importCsv(PREFIX + "W2");
		confirm(userId, confirmed);
		dispose(disposed);
	}

	private static String line(String managementNo, LocalDate confirmedOn) {
		return managementNo + ",PC,,,," + confirmedOn;
	}

	private static byte[] csv(String... lines) {
		return (HEADER + "\r\n" + String.join("\r\n", lines) + "\r\n").getBytes(StandardCharsets.UTF_8);
	}

	private LocalDate today() {
		return LocalDate.now(clock);
	}

	private LocalDate yesterday() {
		return today().minusDays(1);
	}

	private long soumuId() {
		return userId("soumu@example.com");
	}

	private long ippanId() {
		return userId("ippan@example.com");
	}

	private long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	/** 備品を1つ入れる（管理中。借りられていない） */
	private long equipment(String managementNo) {
		LocalDateTime now = LocalDateTime.now(clock);
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at)"
				+ " VALUES (?, 1, 'MANAGED', ?, ?)", managementNo, now, now);
		return jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = ?", Long.class, managementNo);
	}

	/** 備品を1つ入れ、その人が借りている貸出履歴も入れる */
	private long lentEquipment(String managementNo, long userId) {
		long equipmentId = equipment(managementNo);
		LocalDateTime now = LocalDateTime.now(clock);
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
				equipmentId, userId, today().minusDays(2), now, now);
		return equipmentId;
	}

	private Map<String, Object> row(long equipmentId) {
		return jdbc.queryForMap("SELECT last_confirmed_on, version, status FROM equipment WHERE id = ?", equipmentId);
	}

	/** 別の接続で、その行を NOWAIT で押さえてみる。押さえられれば true、押さえられない（3572）なら false。 */
	private boolean canLockNowait(String table, long id) {
		try {
			transaction.executeWithoutResult(status -> jdbc
					.queryForObject("SELECT id FROM " + table + " WHERE id = ? FOR UPDATE NOWAIT", Long.class, id));
			return true;
		} catch (RuntimeException e) {
			Throwable root = NestedExceptionUtils.getRootCause(e);
			if (root instanceof SQLException sql && sql.getErrorCode() == ER_LOCK_NOWAIT) {
				return false;
			}
			throw e;
		}
	}

	/** 動いているまとまりを止め、終わるのを待つ（残ったまとまりが、後始末の削除や、次のテストの邪魔をしないため） */
	private static void stop(ExecutorService executor) throws InterruptedException {
		executor.shutdownNow();
		executor.awaitTermination(10, TimeUnit.SECONDS);
	}

	private static void await(CountDownLatch latch) {
		try {
			if (!latch.await(30, TimeUnit.SECONDS)) {
				throw new IllegalStateException("合図が来なかった");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("待っている途中で止められた", e);
		}
	}
}

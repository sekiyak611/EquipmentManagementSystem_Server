package jp.co.highjunk.equipment.batch.reminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemServiceInDto;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderLogCriteria;
import jp.co.highjunk.equipment.dao.entity.ReminderLog;
import jp.co.highjunk.equipment.testsupport.ReminderTestBase;

/**
 * 催促の記録を作る処理（ReminderRecorder#start）を、ほかの処理と同時に動かすテスト（詳細設計 batch/reminder/reminder.md 1.9、
 * common.md 3.23 の9）。B-04（確認した）とは、両方の順で確かめる。2台のサーバーが同時に始める場合も確かめる。
 * 「待たされている」ことは、終わらないこと（1秒）で確かめる。動き出す前に確かめてしまわないよう、先に1回動かして温めておく。
 */
@DisplayName("Slack催促の記録を作る処理：同時に動いたとき")
class ReminderRecorderLockTest extends ReminderTestBase {

	/** MySQL のエラー番号：NOWAIT で行を押さえられない（ER_LOCK_NOWAIT） */
	static final int ER_LOCK_NOWAIT = 3572;

	static final String MONTH = "2031-04";

	@Autowired
	ReminderRecorder recorder;

	@Autowired
	EquipmentMineUpdateItemService confirmService;

	@Autowired
	TransactionTemplate transaction;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	@MockitoSpyBean
	ReminderLogCriteria reminderLogCriteria;

	/** 日付が変わる直前なら、0時を過ぎるまで待つ（2台目が、日付の変わったあとに動かないように） */
	@BeforeEach
	void waitIfNearMidnight() throws InterruptedException {
		LocalTime time = LocalTime.now();
		if (time.isAfter(LocalTime.of(23, 59, 40))) {
			Thread.sleep(Duration.between(time, LocalTime.MAX).toMillis() + 1500);
		}
	}

	@Test
	@DisplayName("B-04 が先：B-04 が備品を押さえて確定する前は、start は待たされる。B-04 の確定のあと、記録できる（デッドロックしない）")
	void startWaitsForConfirm() throws Exception {
		long userId = newUser("sato");
		long low = newUnconfirmedLoan("B", userId);
		long high = newUnconfirmedLoan("A", userId);
		warmUp(userId);
		CountDownLatch paused = new CountDownLatch(1);
		CountDownLatch proceed = new CountDownLatch(1);
		// B-04 が、備品を押さえたあと、確認を書く所で止まる
		doAnswer(invocation -> pause(invocation, paused, proceed)).when(equipmentCriteria)
				.markConfirmedByIds(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> confirming = executor.submit(() -> confirm(userId, high, low));
			assertThat(paused.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Optional<ReminderRunRecord>> starting = executor
					.submit(() -> recorder.start(MONTH, null, targets(userId, high, low)));
			assertThatThrownBy(() -> starting.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			proceed.countDown();
			confirming.get(10, TimeUnit.SECONDS);
			assertThat(starting.get(10, TimeUnit.SECONDS)).isPresent();
		} finally {
			proceed.countDown();
			stop(executor);
		}
		assertThat(logs()).hasSize(1);
		assertThat(confirmedOn(low)).isNotNull();
		assertThat(confirmedOn(high)).isNotNull();
	}

	@Test
	@DisplayName("start が先：start が記録を作っている間は、B-04 は備品の行で待たされ、そのあとで成功する（デッドロックしない）")
	void confirmWaitsForStart() throws Exception {
		long userId = newUser("sato");
		long low = newUnconfirmedLoan("B", userId);
		long high = newUnconfirmedLoan("A", userId);
		warmUp(userId);
		CountDownLatch paused = new CountDownLatch(1);
		CountDownLatch proceed = new CountDownLatch(1);
		pauseFirstLogInsert(paused, proceed);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Optional<ReminderRunRecord>> starting = executor
					.submit(() -> recorder.start(MONTH, null, targets(userId, high, low)));
			assertThat(paused.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> confirming = executor.submit(() -> confirm(userId, high, low));
			assertThatThrownBy(() -> confirming.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			proceed.countDown();
			assertThat(starting.get(10, TimeUnit.SECONDS)).isPresent();
			confirming.get(10, TimeUnit.SECONDS);
		} finally {
			proceed.countDown();
			stop(executor);
		}
		assertThat(logs()).hasSize(1);
		assertThat(confirmedOn(low)).isNotNull();
		assertThat(confirmedOn(high)).isNotNull();
	}

	@Test
	@DisplayName("start は、書く前に、対象の備品を内部IDの小さい順に押さえる：大きいIDの備品で待つ間に、小さいIDの備品はもう押さえている")
	void locksEquipmentInIdOrderBeforeWriting() throws Exception {
		long userId = newUser("sato");
		long low = newUnconfirmedLoan("B", userId); // 管理番号はあと、内部IDは小さい
		long high = newUnconfirmedLoan("A", userId);
		warmUp(userId);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> holding = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, high);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			// 宛先の備品は管理番号の順（大きいID、小さいID）で渡す
			Future<Optional<ReminderRunRecord>> starting = executor
					.submit(() -> recorder.start(MONTH, null, targets(userId, high, low)));
			assertThatThrownBy(() -> starting.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
			assertThatThrownBy(() -> transaction.executeWithoutResult(status -> jdbc
					.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE NOWAIT", Long.class, low)))
					.satisfies(e -> assertThat(((SQLException) NestedExceptionUtils.getMostSpecificCause(e))
							.getErrorCode()).isEqualTo(ER_LOCK_NOWAIT));

			commit.countDown();
			holding.get(10, TimeUnit.SECONDS);
			assertThat(starting.get(10, TimeUnit.SECONDS)).isPresent();
		} finally {
			commit.countDown();
			stop(executor);
		}
	}

	@Test
	@DisplayName("2台が同時に初めて始める：あとの方は先の確定を待ち、重複禁止に当たって、何も残さない")
	void onlyOneServerStarts() throws Exception {
		long userId = newUser("sato");
		long equipmentId = newUnconfirmedLoan("A", userId);
		warmUp(userId);
		CountDownLatch paused = new CountDownLatch(1);
		CountDownLatch proceed = new CountDownLatch(1);
		pauseFirstLogInsert(paused, proceed);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Optional<ReminderRunRecord>> first = executor
					.submit(() -> recorder.start(MONTH, null, targets(userId, equipmentId)));
			assertThat(paused.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Optional<ReminderRunRecord>> second = executor
					.submit(() -> recorder.start(MONTH, null, targets(userId, equipmentId)));
			assertThatThrownBy(() -> second.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			proceed.countDown();
			assertThat(first.get(10, TimeUnit.SECONDS)).isPresent();
			assertThatThrownBy(() -> second.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(DuplicateKeyException.class);
		} finally {
			proceed.countDown();
			stop(executor);
		}
		assertThat(runs()).hasSize(1);
		assertThat(logs()).hasSize(1);
	}

	@Test
	@DisplayName("2台が同時に送り直す：あとの方は先の確定を待ち、条件に合わず0件になって、何も足さない")
	void onlyOneServerRetries() throws Exception {
		long userId = newUser("sato");
		long equipmentId = newUnconfirmedLoan("A", userId);
		warmUp(userId);
		jdbc.update("INSERT INTO reminder_runs (target_month, started_at, success_count, failure_count)"
				+ " VALUES (?, ?, 0, 1)", MONTH, LocalDateTime.of(2020, 1, 1, 9, 0));
		long runId = (Long) runs().get(0).get("id");
		CountDownLatch paused = new CountDownLatch(1);
		CountDownLatch proceed = new CountDownLatch(1);
		pauseFirstLogInsert(paused, proceed);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Optional<ReminderRunRecord>> first = executor
					.submit(() -> recorder.start(MONTH, runId, targets(userId, equipmentId)));
			assertThat(paused.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Optional<ReminderRunRecord>> second = executor
					.submit(() -> recorder.start(MONTH, runId, targets(userId, equipmentId)));
			assertThatThrownBy(() -> second.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			proceed.countDown();
			assertThat(first.get(10, TimeUnit.SECONDS)).isPresent();
			assertThat(second.get(10, TimeUnit.SECONDS)).isEmpty();
		} finally {
			proceed.countDown();
			stop(executor);
		}
		assertThat(runs()).hasSize(1);
		assertThat(logs()).hasSize(1);
	}

	// ---------- 道具 ----------

	/** 別の月の記録を1回作って消し、B-04 も別の備品で1回動かして、温めておく */
	private void warmUp(long userId) {
		long equipmentId = newUnconfirmedLoan("W", userId);
		recorder.start("2000-01", null, targets(userId, equipmentId));
		confirm(userId, equipmentId);
		jdbc.update("DELETE FROM reminder_log_items");
		jdbc.update("DELETE FROM reminder_logs");
		jdbc.update("DELETE FROM reminder_runs");
	}

	private void confirm(long userId, long... equipmentIds) {
		confirmService.confirm(new EquipmentMineUpdateItemServiceInDto(
				java.util.Arrays.stream(equipmentIds).boxed().toList(), userId));
	}

	private static List<ReminderTarget> targets(long userId, long... equipmentIds) {
		List<ReminderItem> items = java.util.Arrays.stream(equipmentIds)
				.mapToObj(id -> new ReminderItem(id, NO + id, "PC", null, null)).toList();
		return List.of(new ReminderTarget(userId, "sato" + DOMAIN, items));
	}

	/** 最初の1回の宛先の記録の追加で止まる（備品と reminder_runs の行を押さえたまま） */
	private void pauseFirstLogInsert(CountDownLatch paused, CountDownLatch proceed) {
		AtomicBoolean first = new AtomicBoolean(true);
		doAnswer(invocation -> first.getAndSet(false) ? pause(invocation, paused, proceed)
				: invocation.callRealMethod()).when(reminderLogCriteria).insert(any(ReminderLog.class));
	}

	private static Object pause(InvocationOnMock invocation, CountDownLatch paused, CountDownLatch proceed)
			throws Throwable {
		paused.countDown();
		await(proceed);
		return invocation.callRealMethod();
	}

	private LocalDate confirmedOn(long equipmentId) {
		return jdbc.queryForObject("SELECT last_confirmed_on FROM equipment WHERE id = ?", LocalDate.class,
				equipmentId);
	}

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

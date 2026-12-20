package jp.co.highjunk.equipment.api.equipment.management.delete.history;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DeadlockLoserDataAccessException;

import jp.co.highjunk.equipment.api.equipment.management.delete.history.service.EquipmentManagementDeleteHistoryService;
import jp.co.highjunk.equipment.api.equipment.management.delete.history.service.EquipmentManagementDeleteHistoryServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemService;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.confirmationitem.service.EquipmentManagementUpdateConfirmationItemService;
import jp.co.highjunk.equipment.api.equipment.management.update.confirmationitem.service.EquipmentManagementUpdateConfirmationItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.history.service.EquipmentManagementUpdateHistoryService;
import jp.co.highjunk.equipment.api.equipment.management.update.history.service.EquipmentManagementUpdateHistoryServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemServiceInDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * D-03 の、同時に操作されたときの守りと、デッドロックにならないこと
 * （詳細設計 equipment/management/D-03_貸出履歴を取り消す.md の8章「実機で確かめること」、common.md 3.23）のテスト。
 * D-03 は、貸出履歴の1行だけを FOR UPDATE で押さえる（最初の読みから）。備品の行は押さえない・書き換えない。
 * 相手のまとまり（トランザクション）を本当に開いたままにして、押さえる順番と待ち方を確かめる。
 * 「待たされている」ことは、1秒たっても終わらないことで確かめる。遅い機械でも、動き出す前に確かめてしまわないよう、
 * 最初に別の備品で D-03 を1回動かして、温めておく。
 * 2つのまとまりを別々に確定させるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * 8章の確かめる項目：同じ貸出履歴の D-03 と D-03、D-03 と D-02、D-03 と C-08・B-03。同じ備品の D-03 と C-07、D-03 と C-05、
 * D-03 と C-06・C-04（待ち合わない）、D-03 と D-02（別の履歴）。ない・取り消し済みのIDの D-03 と C-07。別々の備品の D-03 と C-07。
 */
@DisplayName("D-03 貸出履歴を取り消す：同時に操作されたとき")
class EquipmentManagementDeleteHistoryLockTest extends EquipmentMineLockTestBase {

	static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	static final String ALREADY_RETURNED = "この備品はすでに返却されています";

	@Autowired
	EquipmentManagementDeleteHistoryService deleteService;

	@Autowired
	EquipmentManagementUpdateHistoryService updateService;

	@Autowired
	EquipmentManagementUpdateItemForManagerService returnByManagerService;

	@Autowired
	EquipmentMineUpdateReturnItemService returnByOwnerService;

	@Autowired
	EquipmentManagementEntryItemForManagerService lendService;

	@Autowired
	EquipmentManagementDeleteItemService deleteItemService;

	@Autowired
	EquipmentManagementUpdateConfirmationItemService confirmService;

	@Override
	protected String prefix() {
		return "D3L";
	}

	// ---------- 同じ貸出履歴 ----------

	@Test
	@DisplayName("最初の読みが FOR UPDATE：別の処理が貸出履歴の行を押さえている間、D-03 は待たされ、放されたあとで取り消せる")
	void firstReadWaitsForLoanRow() throws Exception {
		warmUp();
		long loanId = newLoan("D3L001");
		Holder other = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			other.start(executor, () -> jdbc.queryForObject(
					"SELECT id FROM loans WHERE id = ? AND deleted_at IS NULL FOR UPDATE", Long.class, loanId));
			Future<?> delete = executor.submit(() -> deleteService.delete(dto(loanId)));
			assertBlocked(delete);

			other.release();
			delete.get(10, TimeUnit.SECONDS);
			assertThat(deletedAt(loanId)).isNotNull();
			assertThat(version(loanId)).isEqualTo(1);
		} finally {
			other.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-03 と D-03 がほぼ同時：1人だけ成功し、あとの人は 404。version は1だけ増え、取り消した日時は先の人のまま")
	void deleteAndDelete() throws Exception {
		warmUp();
		for (int round = 0; round < 10; round++) {
			long loanId = newLoan("D3L01" + round);
			CyclicBarrier start = new CyclicBarrier(2);
			ExecutorService executor = Executors.newFixedThreadPool(2);
			try {
				List<Future<?>> both = new ArrayList<>();
				for (int i = 0; i < 2; i++) {
					both.add(executor.submit(() -> {
						start.await(10, TimeUnit.SECONDS);
						deleteService.delete(dto(loanId));
						return null;
					}));
				}
				List<Throwable> errors = new ArrayList<>();
				for (Future<?> f : both) {
					Throwable error = outcome(f);
					if (error != null) {
						errors.add(error);
					}
				}
				assertThat(errors).as("round %d", round).hasSize(1);
				assertThat(errors.get(0)).as("round %d", round).isInstanceOf(NotFoundException.class);
				assertThat(version(loanId)).as("round %d", round).isEqualTo(1);
				assertThat(deletedAt(loanId)).as("round %d", round).isNotNull();
			} finally {
				stop(executor);
			}
		}
	}

	@Test
	@DisplayName("D-02 が貸出履歴の行を押さえている間、D-03 は待たされ、D-02 が確定したあとで、直した履歴を取り消す（version は2）")
	void deleteWaitsForUpdate() throws Exception {
		warmUp();
		long loanId = newLoan("D3L020");
		Holder update = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			update.start(executor, () -> updateService.update(updateDto(loanId, "直した", 0)));
			Future<?> delete = executor.submit(() -> deleteService.delete(dto(loanId)));
			assertBlocked(delete);

			update.release();
			delete.get(10, TimeUnit.SECONDS);
			assertThat(deletedAt(loanId)).isNotNull();
			assertThat(version(loanId)).isEqualTo(2);
			assertThat(jdbc.queryForObject("SELECT memo FROM loans WHERE id = ?", String.class, loanId)).isEqualTo("直した");
		} finally {
			update.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-03 が貸出履歴の行を押さえている間、D-02 は待たされ、D-03 が確定したあとは 404（取り消された履歴は直せない）")
	void updateWaitsForDelete() throws Exception {
		warmUp();
		long loanId = newLoan("D3L021");
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(loanId)));
			Future<?> update = executor.submit(() -> updateService.update(updateDto(loanId, "直した", 0)));
			assertBlocked(update);

			delete.release();
			failure(update, NotFoundException.class);
			assertThat(version(loanId)).isEqualTo(1);
			assertThat(jdbc.queryForObject("SELECT memo FROM loans WHERE id = ?", String.class, loanId)).isNull();
		} finally {
			delete.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-03 が貸出履歴の行を押さえている間、C-08（総務の返却登録）は待たされ、D-03 が確定したあとは 409（すでに返却されています）。返却日は入らない")
	void returnByManagerWaitsForDelete() throws Exception {
		warmUp();
		long loanId = newLoan("D3L030");
		long equipmentId = equipmentIdOf(loanId);
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(loanId)));
			Future<?> returning = executor.submit(() -> returnByManagerService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumuId())));
			assertBlocked(returning);

			delete.release();
			ConflictException error = failure(returning, ConflictException.class);
			assertThat(error).hasMessage(ALREADY_RETURNED);
			assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", java.sql.Date.class, loanId)).isNull();
			assertThat(deletedAt(loanId)).isNotNull();
		} finally {
			delete.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("C-08 が貸出履歴の行を押さえている間、D-03 は待たされ、C-08 が確定したあとで、返却済みの履歴を取り消す")
	void deleteWaitsForReturnByManager() throws Exception {
		warmUp();
		long loanId = newLoan("D3L031");
		long equipmentId = equipmentIdOf(loanId);
		Holder returning = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			returning.start(executor, () -> returnByManagerService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumuId())));
			Future<?> delete = executor.submit(() -> deleteService.delete(dto(loanId)));
			assertBlocked(delete);

			returning.release();
			delete.get(10, TimeUnit.SECONDS);
			assertThat(deletedAt(loanId)).isNotNull();
			assertThat(jdbc.queryForObject("SELECT returned_on IS NOT NULL FROM loans WHERE id = ?", Boolean.class, loanId))
					.isTrue();
		} finally {
			returning.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-03 が貸出履歴の行を押さえている間、B-03（自分の返却）は待たされ、D-03 が確定したあとは 404。返却日は入らない")
	void returnByOwnerWaitsForDelete() throws Exception {
		warmUp();
		long loanId = newLoan("D3L032");
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(loanId)));
			Future<?> returning = executor.submit(
					() -> returnByOwnerService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, ippanId())));
			assertBlocked(returning);

			delete.release();
			failure(returning, NotFoundException.class);
			assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", java.sql.Date.class, loanId)).isNull();
		} finally {
			delete.release();
			stop(executor);
		}
	}

	// ---------- 同じ備品（備品の行は押さえないので、待ち合わない） ----------

	@Test
	@DisplayName("D-03 が確定する前に、C-07（貸出の登録）が来ても待たされず、取り消し前の「貸出中」を見て 409。確定したあとなら登録できる（二重貸出にならない）")
	void lendBeforeAndAfterDeleteCommit() throws Exception {
		warmUp();
		long loanId = newLoan("D3L040");
		long equipmentId = equipmentIdOf(loanId);
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(loanId)));
			Future<?> lend = executor.submit(() -> lendService.entry(lendDto(equipmentId)));
			ConflictException error = failure(lend, ConflictException.class);
			assertThat(error).hasMessage(ALREADY_LENT);

			delete.release();
			lendService.entry(lendDto(equipmentId));
			assertThat(activeLoans(equipmentId)).isEqualTo(1);
			assertThat(deletedAt(loanId)).isNotNull();
		} finally {
			delete.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("C-07 が備品の行を押さえている間も、D-03 は待たされない（同じ備品のほかの履歴を取り消せる）。C-07 の貸出も入る")
	void deleteIsNotBlockedByLend() throws Exception {
		warmUp();
		String no = "D3L041";
		long equipmentId = newEquipment(no);
		long returned = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		Holder lend = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			lend.start(executor, () -> lendService.entry(lendDto(equipmentId)));
			Future<?> delete = executor.submit(() -> deleteService.delete(dto(returned)));
			delete.get(5, TimeUnit.SECONDS);

			lend.release();
			assertThat(deletedAt(returned)).isNotNull();
			assertThat(activeLoans(equipmentId)).isEqualTo(1);
		} finally {
			lend.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-03 が確定する前に、C-05（備品の削除）が来ても待たされず、取り消し前の「貸出中」を見て 400（貸出中）。備品は削除されない")
	void deleteItemBeforeDeleteCommit() throws Exception {
		warmUp();
		long loanId = newLoan("D3L042");
		long equipmentId = equipmentIdOf(loanId);
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(loanId)));
			Future<?> deleteItem = executor.submit(
					() -> deleteItemService.delete(new EquipmentManagementDeleteItemServiceInDto(equipmentId, soumuId(), false)));
			BusinessRuleException error = failure(deleteItem, BusinessRuleException.class);
			assertThat(error).hasMessage("E00022");

			delete.release();
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class, equipmentId))
					.isTrue();
			// 確定したあとなら、貸出中でないので、削除できる
			deleteItemService.delete(new EquipmentManagementDeleteItemServiceInDto(equipmentId, soumuId(), false));
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
					equipmentId)).isTrue();
		} finally {
			delete.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-03 が貸出履歴の行を押さえている間も、C-06（確認した）は待たされない。備品の version・最終確認日が更新される")
	void confirmIsNotBlockedByDelete() throws Exception {
		warmUp();
		long loanId = newLoan("D3L043");
		long equipmentId = equipmentIdOf(loanId);
		jdbc.update("UPDATE equipment SET last_confirmed_on = ? WHERE id = ?", today().minusDays(30), equipmentId);
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(loanId)));
			Future<?> confirm = executor.submit(
					() -> confirmService.confirm(new EquipmentManagementUpdateConfirmationItemServiceInDto(equipmentId, soumuId())));
			confirm.get(5, TimeUnit.SECONDS);

			delete.release();
			assertThat(deletedAt(loanId)).isNotNull();
			assertThat(jdbc.queryForObject("SELECT last_confirmed_on FROM equipment WHERE id = ?", java.sql.Date.class,
					equipmentId).toLocalDate()).isEqualTo(today());
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId)).isEqualTo(1);
		} finally {
			delete.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-03 が貸出履歴の行を押さえている間も、同じ備品のほかの履歴の D-02 は待たされない（備品の行は D-03 が押さえていない）。D-03 の履歴は変わらない")
	void updateOtherLoanIsNotBlockedByDelete() throws Exception {
		warmUp();
		String no = "D3L044";
		long equipmentId = newEquipment(no);
		long target = returnedLoan(equipmentId, today().minusDays(30), today().minusDays(25));
		long other = returnedLoan(equipmentId, today().minusDays(20), today().minusDays(15));
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(target)));
			Future<?> update = executor.submit(() -> updateService.update(updateDto(other, "直した", 0)));
			update.get(5, TimeUnit.SECONDS);

			delete.release();
			assertThat(deletedAt(target)).isNotNull();
			assertThat(deletedAt(other)).isNull();
			assertThat(jdbc.queryForObject("SELECT memo FROM loans WHERE id = ?", String.class, other)).isEqualTo("直した");
		} finally {
			delete.release();
			stop(executor);
		}
	}

	// ---------- ない・別々の備品・デッドロック ----------

	@Test
	@DisplayName("別々の備品：D-03（備品 A の履歴）が確定する前でも、C-07（備品 B）は待たされず、どちらも成功する")
	void differentEquipment() throws Exception {
		warmUp();
		long loanId = newLoan("D3L050");
		long otherEquipment = newEquipment("D3L051");
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteService.delete(dto(loanId)));
			Future<?> lend = executor.submit(() -> lendService.entry(lendDto(otherEquipment)));
			lend.get(5, TimeUnit.SECONDS);

			delete.release();
			assertThat(deletedAt(loanId)).isNotNull();
			assertThat(activeLoans(otherEquipment)).isEqualTo(1);
		} finally {
			delete.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("ない貸出履歴の ID の D-03（404）と C-07 が同時：C-07 は待たされず、デッドロックにならない（何度か繰り返す）")
	void missingLoanAndLend() throws Exception {
		warmUp();
		long missing = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 100000 FROM loans", Long.class);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 15; round++) {
				long equipmentId = newEquipment("D3L06" + round);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> delete = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					deleteService.delete(dto(missing));
					return null;
				});
				Future<?> lend = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return lendService.entry(lendDto(equipmentId));
				});
				Throwable deleteError = outcome(delete);
				Throwable lendError = outcome(lend);
				assertThat(deleteError).as("round %d D-03", round).isInstanceOf(NotFoundException.class);
				assertThat(lendError).as("round %d C-07", round).isNull();
				assertThat(activeLoans(equipmentId)).as("round %d", round).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("同じ備品で、D-03（貸出中の履歴を取り消す）と C-07（貸出の登録）を同時に何度も：デッドロックにならず、D-03 は必ず成功し、貸出中の履歴は多くても1件")
	void noDeadlockWhenRacingWithLend() throws Exception {
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 25; round++) {
				long loanId = newLoan("D3L07" + round);
				long equipmentId = equipmentIdOf(loanId);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> delete = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					deleteService.delete(dto(loanId));
					return null;
				});
				Future<?> lend = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return lendService.entry(lendDto(equipmentId));
				});
				Throwable deleteError = outcome(delete);
				Throwable lendError = outcome(lend);
				assertThat(hasDeadlock(deleteError)).as("round %d D-03: %s", round, deleteError).isFalse();
				assertThat(hasDeadlock(lendError)).as("round %d C-07: %s", round, lendError).isFalse();
				assertThat(deleteError).as("round %d D-03", round).isNull();
				if (lendError == null) {
					// C-07 が、D-03 の確定のあとで読んだ：登録できた（取り消した行は、重複禁止から外れている）
					assertThat(activeLoans(equipmentId)).as("round %d", round).isEqualTo(1);
				} else {
					// C-07 が、D-03 の確定の前に読んだ：取り消し前の「貸出中」を見て 409
					assertThat(lendError).as("round %d", round).isInstanceOf(ConflictException.class).hasMessage(ALREADY_LENT);
					assertThat(activeLoans(equipmentId)).as("round %d", round).isZero();
				}
				assertThat(deletedAt(loanId)).as("round %d", round).isNotNull();
			}
		} finally {
			stop(executor);
		}
	}

	// ここから下は、テストの道具

	/** 別のまとまりに、貸出履歴の ID を渡して取り消す DTO */
	EquipmentManagementDeleteHistoryServiceInDto dto(long loanId) {
		return new EquipmentManagementDeleteHistoryServiceInDto(loanId, soumuId());
	}

	EquipmentManagementUpdateHistoryServiceInDto updateDto(long loanId, String memo, int version) {
		return new EquipmentManagementUpdateHistoryServiceInDto(loanId, ippanId(), today().minusDays(2), null, null, memo,
				version, soumuId());
	}

	EquipmentManagementEntryItemForManagerServiceInDto lendDto(long equipmentId) {
		return new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippanId(), today(), null, soumuId());
	}

	LocalDate today() {
		return LocalDate.now(clock);
	}

	long soumuId() {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, "soumu@example.com");
	}

	/** 返却済みの貸出履歴を、指定した備品に入れる */
	long returnedLoan(long equipmentId, LocalDate lentOn, LocalDate returnedOn) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, NOW(), NOW())", equipmentId, ippanId(), lentOn, returnedOn);
		return jdbc.queryForObject("SELECT MAX(id) FROM loans WHERE equipment_id = ?", Long.class, equipmentId);
	}

	Object deletedAt(long loanId) {
		return jdbc.queryForMap("SELECT deleted_at FROM loans WHERE id = ?", loanId).get("deleted_at");
	}

	int version(long loanId) {
		return jdbc.queryForObject("SELECT version FROM loans WHERE id = ?", Integer.class, loanId);
	}

	int activeLoans(long equipmentId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				Integer.class, equipmentId);
	}

	/** 最初に別の備品で D-03 を1回動かして、温めておく（動き出す前に「待たされている」と確かめてしまわないため） */
	void warmUp() {
		long loanId = newLoan("D3L000");
		deleteService.delete(dto(loanId));
	}

	/** まとまりを開いたまま待つ側（確定の合図が来るまで、押さえた行を放さない） */
	class Holder {

		final CountDownLatch commit = new CountDownLatch(1);

		Future<?> future;

		void start(ExecutorService executor, Runnable work) throws Exception {
			CountDownLatch worked = new CountDownLatch(1);
			future = executor.submit(() -> transaction.executeWithoutResult(status -> {
				work.run();
				worked.countDown();
				await(commit);
			}));
			assertThat(worked.await(10, TimeUnit.SECONDS)).isTrue();
		}

		void release() {
			commit.countDown();
			if (future != null) {
				try {
					future.get(10, TimeUnit.SECONDS);
				} catch (Exception ignored) {
					// 後始末。失敗は、テスト本体の確かめで見つかる
				}
			}
		}
	}

	/** 1秒待っても終わらない（待たされている）ことを確かめる。 */
	static void assertBlocked(Future<?> future) throws Exception {
		try {
			future.get(1, TimeUnit.SECONDS);
			throw new AssertionError("待たされずに終わった");
		} catch (TimeoutException expected) {
			// 待たされている
		}
	}

	/** 終わるのを待ち、投げた例外が type であることを確かめて返す。 */
	static <T extends Throwable> T failure(Future<?> future, Class<T> type) throws Exception {
		try {
			future.get(10, TimeUnit.SECONDS);
		} catch (ExecutionException e) {
			assertThat(e.getCause()).isInstanceOf(type);
			return type.cast(e.getCause());
		}
		throw new AssertionError(type.getSimpleName() + " にならなかった");
	}

	/** 終わるのを待ち、成功なら null、失敗なら投げた例外を返す。 */
	static Throwable outcome(Future<?> future) throws Exception {
		try {
			future.get(30, TimeUnit.SECONDS);
			return null;
		} catch (ExecutionException e) {
			return e.getCause();
		}
	}

	static boolean hasDeadlock(Throwable error) {
		List<Throwable> seen = new ArrayList<>();
		for (Throwable t = error; t != null && !seen.contains(t); t = t.getCause()) {
			seen.add(t);
			if (t instanceof DeadlockLoserDataAccessException) {
				return true;
			}
		}
		return false;
	}
}

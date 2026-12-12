package jp.co.highjunk.equipment.api.equipment.management.delete.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemService;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.error.WarningException;

/**
 * C-05 の、同時に操作されたときの守りと、デッドロックにならないこと
 * （詳細設計 equipment/management/C-05_備品を削除する.md の8章、common.md 3.23「デッドロックを許さない」）のテスト。
 * 相手のまとまり（トランザクション）を本当に開いたままにして、押さえる順番と待ち方を確かめる。
 * 貸出を足す側（B-02・C-07。まだ作っていない）は、設計書どおりの押さえ方（備品の行を FOR UPDATE で押さえてから貸出履歴を足す）を SQL で真似る。
 * 2つのまとまりを別々に確定させるので、このテストは @Transactional を付けず、最後に元に戻す。
 * 「警告を見ている間に変わったら」のテストも、ここに置く（API のテストは1つのまとまりの中で動き、MyBatis が同じ読みを覚えているため、間に書き換えても読み直さない）。
 */
@SpringBootTest
@DisplayName("C-05 備品を削除する：同時に操作されたとき")
class EquipmentManagementDeleteItemLockTest {

	static final long PC_ID = 1;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	EquipmentManagementDeleteItemService deleteService;

	@Autowired
	EquipmentManagementUpdateItemService updateService;

	@Autowired
	EquipmentMineUpdateReturnItemService returnService;

	@Autowired
	EquipmentMineUpdateItemService mineConfirmService;

	long userId;

	long equipmentId;

	@BeforeEach
	void setUp() {
		userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at)"
				+ " VALUES ('LOCK501', ?, 'MANAGED', NOW(), NOW())", PC_ID);
		equipmentId = jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = 'LOCK501'", Long.class);
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("DELETE FROM loans WHERE equipment_id = ?", equipmentId);
		jdbc.update("DELETE FROM equipment WHERE id = ?", equipmentId);
	}

	@Test
	@DisplayName("貸出を足す側が備品の行を押さえている間、C-05 は待たされ、貸出が確定したのを見て 400（貸出中）。削除しない")
	void deleteWaitsForLoanInsert() throws Exception {
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 貸出を足す側（詳細設計 8章）：備品の行を FOR UPDATE で押さえてから、貸出履歴を足し、確定させずに待つ
			Future<?> lend = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? AND deleted_at IS NULL FOR UPDATE", Long.class,
						equipmentId);
				insertLoan();
				inserted.countDown();
				await(commit);
			}));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> delete = executor.submit(() -> deleteService.delete(deleteDto(false)));
			assertBlocked(delete);

			commit.countDown();
			lend.get(10, TimeUnit.SECONDS);
			BusinessRuleException error = failure(delete, BusinessRuleException.class);
			assertThat(error).hasMessage("E00022");
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class, equipmentId))
					.isTrue();
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId)).isZero();
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ?", Integer.class, equipmentId))
					.isEqualTo(1);
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("C-05 が備品の行を押さえている間、貸出を足す側は待たされ、C-05 が確定したあとは、削除済みで備品が見つからない（貸出履歴は足されない）")
	void loanInsertWaitsForDelete() throws Exception {
		CountDownLatch deleted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> delete = executor.submit(() -> transaction.executeWithoutResult(status -> {
				deleteService.delete(deleteDto(false));
				deleted.countDown();
				await(commit);
			}));
			assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Integer> lend = executor.submit(() -> transaction.execute(status -> {
				List<Long> found = jdbc.queryForList("SELECT id FROM equipment WHERE id = ? AND deleted_at IS NULL FOR UPDATE",
						Long.class, equipmentId);
				if (!found.isEmpty()) {
					insertLoan();
				}
				return found.size();
			}));
			assertBlocked(lend);

			commit.countDown();
			delete.get(10, TimeUnit.SECONDS);
			assertThat(lend.get(10, TimeUnit.SECONDS)).as("削除済みの備品は見つからない").isZero();
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ?", Integer.class, equipmentId))
					.isZero();
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
					equipmentId)).isTrue();
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("C-04（備品を変える）が備品の行を押さえている間、C-05 は待たされ、C-04 が確定したあとの version に1を足して削除する")
	void deleteWaitsForUpdate() throws Exception {
		CountDownLatch updated = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> update = executor.submit(() -> transaction.executeWithoutResult(status -> {
				updateService.update(updateDto("先"));
				updated.countDown();
				await(commit);
			}));
			assertThat(updated.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> delete = executor.submit(() -> deleteService.delete(deleteDto(false)));
			assertBlocked(delete);

			commit.countDown();
			update.get(10, TimeUnit.SECONDS);
			delete.get(10, TimeUnit.SECONDS);
			// C-04 の保存（version 0 → 1）が残り、そのあとで C-05 が削除した（version 1 → 2）
			assertThat(jdbc.queryForObject("SELECT maker FROM equipment WHERE id = ?", String.class, equipmentId)).isEqualTo("先");
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
					.isEqualTo(2);
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
					equipmentId)).isTrue();
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("C-05 が備品の行を押さえている間、C-04 は待たされ、C-05 が確定したあとは 404（削除済み）。備品は書き換えない")
	void updateWaitsForDelete() throws Exception {
		CountDownLatch deleted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> delete = executor.submit(() -> transaction.executeWithoutResult(status -> {
				deleteService.delete(deleteDto(false));
				deleted.countDown();
				await(commit);
			}));
			assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> update = executor.submit(() -> updateService.update(updateDto("後")));
			assertBlocked(update);

			commit.countDown();
			delete.get(10, TimeUnit.SECONDS);
			failure(update, NotFoundException.class);
			assertThat(jdbc.queryForObject("SELECT maker FROM equipment WHERE id = ?", String.class, equipmentId)).isNull();
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
					.isEqualTo(1);
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("同じ備品を2人が同時に削除：あとの人は待たされ、先の人が確定すると 404。version は1回しか増えない")
	void sameEquipmentDeletedTwice() throws Exception {
		CountDownLatch deleted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
				deleteService.delete(deleteDto(false));
				deleted.countDown();
				await(commit);
			}));
			assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> second = executor.submit(() -> deleteService.delete(deleteDto(false)));
			assertBlocked(second);

			commit.countDown();
			first.get(10, TimeUnit.SECONDS);
			failure(second, NotFoundException.class);
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
					.isEqualTo(1);
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("返却する B-03 が貸出履歴と備品の行を押さえている間、C-05 は待たされ、返却が確定したあとは、貸出中でなくなっているので削除できる")
	void deleteWaitsForReturn() throws Exception {
		long loanId = insertLoan();
		CountDownLatch returned = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// B-03：貸出履歴を FOR UPDATE で押さえ、そのあと備品の行を FOR UPDATE で押さえて、返却して、確定させずに待つ
			Future<?> giveBack = executor.submit(() -> transaction.executeWithoutResult(status -> {
				returnService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, userId));
				returned.countDown();
				await(commit);
			}));
			assertThat(returned.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> delete = executor.submit(() -> deleteService.delete(deleteDto(false)));
			assertBlocked(delete);

			commit.countDown();
			giveBack.get(10, TimeUnit.SECONDS);
			delete.get(10, TimeUnit.SECONDS);
			assertThat(jdbc.queryForObject("SELECT returned_on IS NOT NULL FROM loans WHERE id = ?", Boolean.class, loanId))
					.isTrue();
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
					equipmentId)).isTrue();
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("返却 B-03 と C-05 を同時に何度も動かしても、デッドロックにならない。結果は「返却が先なら削除できる」「削除が先なら貸出中で 400」のどちらかだけ")
	void noDeadlockWhenRacingWithReturn() throws Exception {
		long loanId = insertLoan();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 40; round++) {
				jdbc.update("UPDATE loans SET returned_on = NULL, version = 0 WHERE id = ?", loanId);
				jdbc.update("UPDATE equipment SET deleted_at = NULL, version = 0 WHERE id = ?", equipmentId);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> giveBack = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return returnService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, userId));
				});
				Future<?> delete = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					deleteService.delete(deleteDto(false));
					return null;
				});
				Throwable returnError = outcome(giveBack);
				Throwable deleteError = outcome(delete);
				assertThat(hasDeadlock(returnError)).as("round %d B-03: %s", round, returnError).isFalse();
				assertThat(hasDeadlock(deleteError)).as("round %d C-05: %s", round, deleteError).isFalse();
				// 貸出中のあいだは削除できないので、返却は、いつも成功する
				assertThat(returnError).as("round %d B-03", round).isNull();
				boolean deleted = jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
						equipmentId);
				if (deleteError == null) {
					assertThat(deleted).as("round %d", round).isTrue();
				} else {
					assertThat(deleteError).as("round %d", round).isInstanceOf(BusinessRuleException.class);
					assertThat(deleted).as("round %d", round).isFalse();
				}
			}
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("借りている本人の「確認した」B-04 が備品の行を押さえている間、C-05 は待たされ、確定したあとも貸出中なので 400。削除しない")
	void deleteWaitsForConfirm() throws Exception {
		insertLoan();
		CountDownLatch confirmed = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> confirm = executor.submit(() -> transaction.executeWithoutResult(status -> {
				mineConfirmService.confirm(new EquipmentMineUpdateItemServiceInDto(List.of(equipmentId), userId));
				confirmed.countDown();
				await(commit);
			}));
			assertThat(confirmed.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> delete = executor.submit(() -> deleteService.delete(deleteDto(false)));
			assertBlocked(delete);

			commit.countDown();
			confirm.get(10, TimeUnit.SECONDS);
			failure(delete, BusinessRuleException.class);
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class, equipmentId))
					.isTrue();
			assertThat(jdbc.queryForObject("SELECT last_confirmed_on IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
					equipmentId)).isTrue();
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("警告を見ている間に貸出中に変わったら、warningConfirmed=true で呼び直しても、削除せずに貸出中のエラー（400）。貸出が戻れば削除できる")
	void lentWhileWarned() {
		jdbc.update("UPDATE equipment SET status = 'DISPOSED', disposed_on = '2026-12-01' WHERE id = ?", equipmentId);
		assertThatThrownBy(() -> deleteService.delete(deleteDto(false))).isInstanceOf(WarningException.class);
		long loanId = insertLoan();
		assertThatThrownBy(() -> deleteService.delete(deleteDto(true))).isInstanceOf(BusinessRuleException.class)
				.hasMessage("E00022");
		assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class, equipmentId))
				.isTrue();
		jdbc.update("UPDATE loans SET returned_on = '2026-12-05' WHERE id = ?", loanId);
		deleteService.delete(deleteDto(true));
		assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
				equipmentId)).isTrue();
	}

	@Test
	@DisplayName("警告を見ている間に、管理状態が廃棄から不明に変わっても、warningConfirmed=true ならそのまま削除する（C-05 設計 12章 No.8）")
	void statusChangedWhileWarned() {
		jdbc.update("UPDATE equipment SET status = 'DISPOSED', disposed_on = '2026-12-01' WHERE id = ?", equipmentId);
		assertThatThrownBy(() -> deleteService.delete(deleteDto(false))).isInstanceOf(WarningException.class);
		jdbc.update("UPDATE equipment SET status = 'MISSING', disposed_on = NULL WHERE id = ?", equipmentId);
		deleteService.delete(deleteDto(true));
		assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
				equipmentId)).isTrue();
	}

	@Test
	@DisplayName("警告を返したとき（廃棄で warningConfirmed が false）、備品の行の押さえは放される（待たずに押さえられる）。何も書き換えていない")
	void warningReleasesTheLock() {
		jdbc.update("UPDATE equipment SET status = 'DISPOSED', disposed_on = '2026-12-01' WHERE id = ?", equipmentId);
		assertThatThrownBy(() -> deleteService.delete(deleteDto(false))).isInstanceOf(WarningException.class);

		transaction.executeWithoutResult(status -> jdbc.queryForObject(
				"SELECT id FROM equipment WHERE id = ? FOR UPDATE NOWAIT", Long.class, equipmentId));
		assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class, equipmentId))
				.isTrue();
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId)).isZero();
	}

	@Test
	@DisplayName("備品を削除する C-05 と、貸出を足す側を同時に何度も動かしても、デッドロックにならない。「削除済みなのに貸出中」にはならない")
	void noDeadlockWhenRacingWithLoanInsert() throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 40; round++) {
				jdbc.update("DELETE FROM loans WHERE equipment_id = ?", equipmentId);
				jdbc.update("UPDATE equipment SET deleted_at = NULL, version = 0 WHERE id = ?", equipmentId);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> delete = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					deleteService.delete(deleteDto(false));
					return null;
				});
				Future<?> lend = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return transaction.execute(status -> {
						List<Long> found = jdbc.queryForList(
								"SELECT id FROM equipment WHERE id = ? AND deleted_at IS NULL FOR UPDATE", Long.class, equipmentId);
						if (!found.isEmpty()) {
							insertLoan();
						}
						return found.size();
					});
				});
				Throwable deleteError = outcome(delete);
				Throwable lendError = outcome(lend);
				assertThat(hasDeadlock(deleteError)).as("round %d C-05: %s", round, deleteError).isFalse();
				assertThat(hasDeadlock(lendError)).as("round %d 貸出: %s", round, lendError).isFalse();
				assertThat(lendError).as("round %d 貸出", round).isNull();
				boolean deleted = jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
						equipmentId);
				int loans = jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL",
						Integer.class, equipmentId);
				if (deleteError == null) {
					// C-05 が先：削除され、貸出を足す側は削除済みを見て、何も足さない
					assertThat(deleted).as("round %d", round).isTrue();
					assertThat(loans).as("round %d", round).isZero();
				} else {
					// 貸出を足す側が先：貸出中になり、C-05 は 400 で削除しない
					assertThat(deleteError).as("round %d", round).isInstanceOf(BusinessRuleException.class);
					assertThat(deleted).as("round %d", round).isFalse();
					assertThat(loans).as("round %d", round).isEqualTo(1);
				}
			}
		} finally {
			executor.shutdownNow();
		}
	}

	// ここから下は、テストの道具

	EquipmentManagementDeleteItemServiceInDto deleteDto(boolean warningConfirmed) {
		return new EquipmentManagementDeleteItemServiceInDto(equipmentId, userId, warningConfirmed);
	}

	EquipmentManagementUpdateItemServiceInDto updateDto(String maker) {
		return new EquipmentManagementUpdateItemServiceInDto(equipmentId, 0, PC_ID, EquipmentStatus.MANAGED, maker, null, null,
				null, null, null, null, null, null, null, null, userId);
	}

	long insertLoan() {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at)"
				+ " VALUES (?, ?, '2026-12-01', NOW(), NOW())", equipmentId, userId);
		return jdbc.queryForObject("SELECT MAX(id) FROM loans WHERE equipment_id = ?", Long.class, equipmentId);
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

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}

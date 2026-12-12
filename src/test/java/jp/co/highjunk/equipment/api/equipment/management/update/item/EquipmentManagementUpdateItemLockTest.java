package jp.co.highjunk.equipment.api.equipment.management.update.item;

import static org.assertj.core.api.Assertions.assertThat;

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

import jp.co.highjunk.equipment.api.equipment.category.delete.item.service.EquipmentCategoryDeleteItemService;
import jp.co.highjunk.equipment.api.equipment.category.delete.item.service.EquipmentCategoryDeleteItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * C-04 の、同時に操作されたときの守りと、デッドロックにならないこと
 * （詳細設計 equipment/management/C-04_備品を変える.md の8章、common.md 3.23「デッドロックを許さない」）のテスト。
 * 相手のまとまり（トランザクション）を本当に開いたままにして、押さえる順番と待ち方を、両方の順で確かめる。
 * 2つのまとまりを別々に確定させるので、このテストは @Transactional を付けず、最後に元に戻す。
 */
@SpringBootTest
@DisplayName("C-04 備品を変える：同時に操作されたとき")
class EquipmentManagementUpdateItemLockTest {

	static final long PC_ID = 1;

	static final long MOUSE_ID = 3;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	EquipmentManagementUpdateItemService updateService;

	@Autowired
	EquipmentCategoryDeleteItemService categoryDeleteService;

	@Autowired
	EquipmentMineUpdateItemService mineUpdateService;

	long userId;

	long equipmentId;

	@BeforeEach
	void setUp() {
		userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at)"
				+ " VALUES ('LOCK401', ?, 'MANAGED', NOW(), NOW())", PC_ID);
		equipmentId = jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = 'LOCK401'", Long.class);
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("DELETE FROM loans WHERE equipment_id = ?", equipmentId);
		jdbc.update("DELETE FROM equipment WHERE management_no = 'LOCK401'");
		jdbc.update("UPDATE categories SET deleted_at = NULL, version = 0 WHERE id = ?", MOUSE_ID);
	}

	@Test
	@DisplayName("種別を消すまとまり（K-04）が種別の行を押さえている間、C-04 は待たされ、消されたのを見て 400（種別を選んでください）。備品は変えない")
	void updateWaitsForCategoryDelete() throws Exception {
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// K-04 と同じ押さえ方：種別の行を FOR UPDATE で読み、消して、確定させずに待つ
			Future<?> delete = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM categories WHERE id = ? AND deleted_at IS NULL FOR UPDATE", Long.class,
						MOUSE_ID);
				jdbc.update("UPDATE categories SET deleted_at = NOW(), version = version + 1 WHERE id = ?", MOUSE_ID);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			// C-04：種別をマウスに変えようとして、種別の行を FOR SHARE で読もうとして待たされる
			Future<?> update = executor.submit(() -> updateService.update(dto(0, MOUSE_ID, EquipmentStatus.MANAGED, "X")));
			assertBlocked(update);
			// 種別の行で待っている間は、備品の行をまだ押さえていない（種別 → 備品の順。common.md 3.23）
			assertEquipmentRowNotLocked();

			commit.countDown();
			delete.get(10, TimeUnit.SECONDS);
			FieldErrorException error = failure(update, FieldErrorException.class);
			assertThat(error.getErrors().get(0).field()).isEqualTo("categoryId");
			assertThat(error.getErrors().get(0).message()).isEqualTo("種別を選んでください");
			assertThat(jdbc.queryForObject("SELECT category_id FROM equipment WHERE id = ?", Long.class, equipmentId))
					.isEqualTo(PC_ID);
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
					.isZero();
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("種別を変えなくても（同じ種別を送っても）、C-04 は種別の行を先に押さえるので、種別を消すまとまりが持つ間は待たされる")
	void updateWithSameCategoryAlsoWaits() throws Exception {
		jdbc.update("UPDATE equipment SET category_id = ? WHERE id = ?", MOUSE_ID, equipmentId);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> delete = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM categories WHERE id = ? AND deleted_at IS NULL FOR UPDATE", Long.class,
						MOUSE_ID);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> update = executor.submit(() -> updateService.update(dto(0, MOUSE_ID, EquipmentStatus.MANAGED, "Y")));
			assertBlocked(update);
			// 種別を変えなくても種別の行を先に読むので、備品の行はまだ押さえていない
			assertEquipmentRowNotLocked();

			// 種別の行を放すと、C-04 が進んで保存できる
			commit.countDown();
			delete.get(10, TimeUnit.SECONDS);
			update.get(10, TimeUnit.SECONDS);
			assertThat(jdbc.queryForObject("SELECT maker FROM equipment WHERE id = ?", String.class, equipmentId))
					.isEqualTo("Y");
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("C-04 が種別を押さえている間、K-04 は待たされ、C-04 が確定したあとで備品を数えて 400（消さない）。待ち合ってデッドロックにならない")
	void categoryDeleteWaitsForUpdate() throws Exception {
		CountDownLatch updated = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// C-04：備品をマウスに変えて、確定させずに待つ（種別の行を FOR SHARE、備品の行を FOR UPDATE で押さえている）
			Future<?> update = executor.submit(() -> transaction.executeWithoutResult(status -> {
				updateService.update(dto(0, MOUSE_ID, EquipmentStatus.MANAGED, null));
				updated.countDown();
				await(commit);
			}));
			assertThat(updated.await(10, TimeUnit.SECONDS)).isTrue();

			// K-04：種別の行を FOR UPDATE で押さえようとして、待たされる
			Future<?> delete = executor.submit(
					() -> categoryDeleteService.delete(new EquipmentCategoryDeleteItemServiceInDto(MOUSE_ID, userId)));
			assertBlocked(delete);

			commit.countDown();
			update.get(10, TimeUnit.SECONDS);
			BusinessRuleException error = failure(delete, BusinessRuleException.class);
			assertThat(error).hasMessage("この種別の備品があるため削除できません");
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM categories WHERE id = ?", Boolean.class,
					MOUSE_ID)).isTrue();
			assertThat(jdbc.queryForObject("SELECT category_id FROM equipment WHERE id = ?", Long.class, equipmentId))
					.isEqualTo(MOUSE_ID);
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("同じ備品を2人が同じ version で保存：あとの人は備品の行で待たされ、先の人が確定すると version が増えたのを見て 409。先の人の内容が残る")
	void sameEquipmentTwice() throws Exception {
		CountDownLatch updated = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
				updateService.update(dto(0, PC_ID, EquipmentStatus.MANAGED, "先"));
				updated.countDown();
				await(commit);
			}));
			assertThat(updated.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> second = executor.submit(() -> updateService.update(dto(0, PC_ID, EquipmentStatus.MANAGED, "後")));
			assertBlocked(second);

			commit.countDown();
			first.get(10, TimeUnit.SECONDS);
			ConflictException error = failure(second, ConflictException.class);
			assertThat(error).hasMessage("ほかの人が先にこの備品を更新しました。画面を開き直して、最新の内容を確かめてください。");
			assertThat(jdbc.queryForObject("SELECT maker FROM equipment WHERE id = ?", String.class, equipmentId))
					.isEqualTo("先");
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
					.isEqualTo(1);
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("C-04 が備品の行を押さえている間、備品を押さえる別の操作（B-04 確認した）は待たされ、C-04 が不明にしたあとは 400（管理中でない備品）")
	void mineConfirmWaitsForUpdate() throws Exception {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) VALUES (?, ?, '2026-12-01', NOW(), NOW())",
				equipmentId, userId);
		CountDownLatch updated = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 貸出中の備品を、不明（MISSING）にして、確定させずに待つ（貸出中でも不明にはできる）
			Future<?> update = executor.submit(() -> transaction.executeWithoutResult(status -> {
				updateService.update(dto(0, PC_ID, EquipmentStatus.MISSING, null));
				updated.countDown();
				await(commit);
			}));
			assertThat(updated.await(10, TimeUnit.SECONDS)).isTrue();

			// 借りている本人の「確認した」：貸出履歴を押さえてから備品を押さえようとして、備品の行で待たされる
			Future<?> confirm = executor.submit(
					() -> mineUpdateService.confirm(new EquipmentMineUpdateItemServiceInDto(List.of(equipmentId), userId)));
			assertBlocked(confirm);

			commit.countDown();
			update.get(10, TimeUnit.SECONDS);
			failure(confirm, BusinessRuleException.class);
			assertThat(jdbc.queryForObject("SELECT status FROM equipment WHERE id = ?", String.class, equipmentId))
					.isEqualTo("MISSING");
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("貸出を足す側が備品の行を押さえている間、廃棄にする C-04 は待たされ、貸出が確定したのを見て 400（status 欄。貸出中の備品は廃棄にできません）。備品は変えない")
	void disposeWaitsForLoanInsert() throws Exception {
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 貸出を足す側（詳細設計 8章 ②）：備品の行を FOR UPDATE で押さえてから、貸出履歴を足し、確定させずに待つ
			Future<?> lend = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at)"
						+ " VALUES (?, ?, '2026-12-01', NOW(), NOW())", equipmentId, userId);
				inserted.countDown();
				await(commit);
			}));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> dispose = executor.submit(() -> updateService.update(disposeDto()));
			assertBlocked(dispose);

			commit.countDown();
			lend.get(10, TimeUnit.SECONDS);
			FieldErrorException error = failure(dispose, FieldErrorException.class);
			assertThat(error.getErrors().get(0).field()).isEqualTo("status");
			assertThat(error.getErrors().get(0).message()).isEqualTo("貸出中の備品は廃棄にできません。先に返却を登録してください");
			assertThat(jdbc.queryForObject("SELECT status FROM equipment WHERE id = ?", String.class, equipmentId))
					.isEqualTo("MANAGED");
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("廃棄にする C-04 が備品の行を押さえている間、貸出を足す側は待たされ、C-04 が確定したあとで進む（備品は廃棄になる）")
	void loanInsertWaitsForDispose() throws Exception {
		CountDownLatch updated = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> dispose = executor.submit(() -> transaction.executeWithoutResult(status -> {
				updateService.update(disposeDto());
				updated.countDown();
				await(commit);
			}));
			assertThat(updated.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> lend = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at)"
						+ " VALUES (?, ?, '2026-12-01', NOW(), NOW())", equipmentId, userId);
			}));
			assertBlocked(lend);

			commit.countDown();
			dispose.get(10, TimeUnit.SECONDS);
			lend.get(10, TimeUnit.SECONDS);
			assertThat(jdbc.queryForObject("SELECT status FROM equipment WHERE id = ?", String.class, equipmentId))
					.isEqualTo("DISPOSED");
		} finally {
			commit.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	@DisplayName("K-04（種別を消す）と C-04（その種別に変える）を同時に何度も動かしても、デッドロックにならない。結果は「C-04 が先」か「K-04 が先」のどちらかだけ")
	void noDeadlockWhenRacingWithCategoryDelete() throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 40; round++) {
				jdbc.update("UPDATE categories SET deleted_at = NULL, version = 0 WHERE id = ?", MOUSE_ID);
				jdbc.update("UPDATE equipment SET category_id = ?, version = 0 WHERE id = ?", PC_ID, equipmentId);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> update = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return updateService.update(dto(0, MOUSE_ID, EquipmentStatus.MANAGED, null));
				});
				Future<?> delete = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					categoryDeleteService.delete(new EquipmentCategoryDeleteItemServiceInDto(MOUSE_ID, userId));
					return null;
				});
				Throwable updateError = outcome(update);
				Throwable deleteError = outcome(delete);
				assertThat(hasDeadlock(updateError)).as("round %d C-04: %s", round, updateError).isFalse();
				assertThat(hasDeadlock(deleteError)).as("round %d K-04: %s", round, deleteError).isFalse();
				boolean categoryDeleted = jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM categories WHERE id = ?",
						Boolean.class, MOUSE_ID);
				long category = jdbc.queryForObject("SELECT category_id FROM equipment WHERE id = ?", Long.class, equipmentId);
				if (updateError == null) {
					// C-04 が先：備品がマウスに入り、K-04 は「備品がある」で 400、種別は残る
					assertThat(deleteError).as("round %d", round).isInstanceOf(BusinessRuleException.class);
					assertThat(categoryDeleted).isFalse();
					assertThat(category).isEqualTo(MOUSE_ID);
				} else {
					// K-04 が先：種別が消え、C-04 は「種別を選んでください」で 400、備品は元のまま
					assertThat(updateError).as("round %d", round).isInstanceOf(FieldErrorException.class);
					assertThat(deleteError).as("round %d", round).isNull();
					assertThat(categoryDeleted).isTrue();
					assertThat(category).isEqualTo(PC_ID);
				}
			}
		} finally {
			executor.shutdownNow();
		}
	}

	// ここから下は、テストの道具

	EquipmentManagementUpdateItemServiceInDto dto(int version, long categoryId, EquipmentStatus status, String maker) {
		return new EquipmentManagementUpdateItemServiceInDto(equipmentId, version, categoryId, status, maker, null, null,
				null, null, null, null, null, null, null, null, userId);
	}

	EquipmentManagementUpdateItemServiceInDto disposeDto() {
		return new EquipmentManagementUpdateItemServiceInDto(equipmentId, 0, PC_ID, EquipmentStatus.DISPOSED, null, null,
				null, null, null, null, null, null, null, java.time.LocalDate.of(2026, 12, 1), null, userId);
	}

	/** 備品の行を、待たずに押さえられる（だれも押さえていない）ことを確かめる。押さえられていれば、すぐ例外になる（NOWAIT）。 */
	void assertEquipmentRowNotLocked() {
		transaction.executeWithoutResult(status -> jdbc.queryForObject(
				"SELECT id FROM equipment WHERE id = ? FOR UPDATE NOWAIT", Long.class, equipmentId));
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

package jp.co.highjunk.equipment.api.user.delete.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemService;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemServiceInDto;
import jp.co.highjunk.equipment.api.user.delete.item.service.UserDeleteItemService;
import jp.co.highjunk.equipment.api.user.delete.item.service.UserDeleteItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.dao.criteria.PersistentLoginCriteria;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;

/**
 * G-05 が、ほかの処理と同時に動くとき・途中で失敗したとき（詳細設計 user/G-05_ユーザを削除する.md の8章）のテスト。
 * 本当に別々のまとまりを同時に動かして確定させるので、@Transactional を付けず、最後に足したものを消して元に戻す。
 * 「同時に始める」テストは、どちらが先になるかは決まらない（デッドロックや、あってはならない結果が出ないことを確かめる）。
 */
@SpringBootTest
@DisplayName("G-05 ユーザを削除する：同時に動いたとき・途中の失敗")
class UserDeleteItemLockTest {

	/** このテストで足す権限の名前・ユーザの userCode・管理番号の頭 */
	static final String PREFIX = "G5Lk";

	static final long IPPAN_ROLE_ID = 2;

	static final int ROUNDS = 15;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	UserDeleteItemService service;

	@Autowired
	RoleUpdateItemService roleUpdateService;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	@MockitoSpyBean
	UserCriteria userCriteria;

	@MockitoSpyBean
	PersistentLoginCriteria persistentLoginCriteria;

	private long maxUserId;

	private long maxRoleId;

	private long maxEquipmentId;

	private long loginUserId;

	/** 最初のデータで総務の権限の人（テストで一般社員にしたら、戻す） */
	private List<Long> firstManagers;

	@BeforeEach
	void remember() {
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
		maxRoleId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM roles", Long.class);
		maxEquipmentId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM equipment", Long.class);
		loginUserId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		firstManagers = jdbc.queryForList("SELECT id FROM users WHERE role_id = 1", Long.class);
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM loans WHERE equipment_id > ?", maxEquipmentId);
		jdbc.update("DELETE FROM equipment WHERE id > ?", maxEquipmentId);
		jdbc.update("DELETE FROM persistent_logins WHERE series LIKE 'g5lk-%'");
		jdbc.update("DELETE FROM users WHERE id > ?", maxUserId);
		jdbc.update("DELETE FROM role_permissions WHERE role_id > ?", maxRoleId);
		jdbc.update("DELETE FROM roles WHERE id > ?", maxRoleId);
		firstManagers.forEach(id -> jdbc.update("UPDATE users SET role_id = 1 WHERE id = ?", id));
	}

	@Test
	@DisplayName("貸出が確定していない間：削除するユーザの行で待ち、確定のあと数えて「借りている備品がある」（E00062）になる（8章の①）")
	void waitsForUncommittedLoan() throws Exception {
		long target = user("a", IPPAN_ROLE_ID);
		long equipment = equipment("a");
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> lending = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) "
						+ "VALUES (?, ?, '2026-11-01', NOW(), NOW())", equipment, target);
				inserted.countDown();
				await(commit);
			}));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> deletion = executor.submit(() -> delete(target, loginUserId));
			verify(userCriteria, timeout(5000)).findIdByIdForUpdateIncludingDeleted(target);
			assertStillWaiting(deletion);

			commit.countDown();
			lending.get(10, TimeUnit.SECONDS);
			assertThat(failure(deletion)).isInstanceOf(BusinessRuleException.class).hasMessage("E00062");
		} finally {
			stop(executor, commit);
		}

		assertThat(deleted(target)).isFalse();
	}

	@Test
	@DisplayName("順番の行をほかが押さえている間：ユーザの行より前にそこで待ち、確定のあと、最新の内容を数えて E00064 になる（8章の②。READ_COMMITTED）")
	void waitsOnOrderRowFirst() throws Exception {
		demoteFirstManagers();
		long managerRole = role("b", "PERMISSION_MANAGE");
		long target = user("b1", managerRole);
		long another = user("b2", managerRole);
		CountDownLatch removed = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// ほかの削除と同じ形：順番の行を押さえて、もう1人の管理できる人を削除する
			Future<?> other = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM roles WHERE id = ? FOR UPDATE", Long.class, IPPAN_ROLE_ID);
				jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", another);
				removed.countDown();
				await(commit);
			}));
			assertThat(removed.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> deletion = executor.submit(() -> delete(target, loginUserId));
			verify(roleCriteria, timeout(5000)).findIdByIdForUpdate(IPPAN_ROLE_ID);
			assertStillWaiting(deletion);
			verify(userCriteria, never()).findIdByIdForUpdateIncludingDeleted(anyLong());

			commit.countDown();
			other.get(10, TimeUnit.SECONDS);
			assertThat(failure(deletion)).isInstanceOf(BusinessRuleException.class).hasMessage("E00064");
		} finally {
			stop(executor, commit);
		}

		assertThat(deleted(target)).isFalse();
	}

	@Test
	@DisplayName("借りている貸出と備品の行を、ほかが押さえていても、待たずに E00062 になる（貸出履歴・備品の行は、押さえない・待たない）")
	void doesNotWaitForLoanOrEquipmentRows() throws Exception {
		long target = user("g", IPPAN_ROLE_ID);
		long equipment = equipment("g");
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) "
				+ "VALUES (?, ?, '2026-11-01', NOW(), NOW())", equipment, target);
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 備品の行と貸出履歴の行を押さえて、止まる。書き換えはしない
			// （返却日を書き換えると、データベースが借りた人のユーザの行にもロックをかけ、G-05 はそちらで待つ）
			Future<?> holder = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipment);
				jdbc.queryForObject("SELECT id FROM loans WHERE equipment_id = ? FOR UPDATE", Long.class, equipment);
				held.countDown();
				await(commit);
			}));
			assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> deletion = executor.submit(() -> delete(target, loginUserId));

			assertThat(failure(deletion)).isInstanceOf(BusinessRuleException.class).hasMessage("E00062");
			assertThat(holder.isDone()).isFalse();
			commit.countDown();
			holder.get(10, TimeUnit.SECONDS);
		} finally {
			stop(executor, commit);
		}

		assertThat(deleted(target)).isFalse();
	}

	@Test
	@DisplayName("管理できる2人が、同時にお互いを削除する：15回とも、片方だけ成功し、片方は E00064（0人にならない）")
	void deleteEachOther() throws Exception {
		demoteFirstManagers();
		long managerRole = role("c", "PERMISSION_MANAGE");
		for (int i = 0; i < ROUNDS; i++) {
			long first = user("c" + i + "x", managerRole);
			long second = user("c" + i + "y", managerRole);

			List<Throwable> failures = together(() -> delete(second, first), () -> delete(first, second));

			assertThat(failures).as("%d回目", i + 1).singleElement()
					.isInstanceOf(BusinessRuleException.class);
			assertThat(failures.get(0)).hasMessage("E00064");
			assertThat(List.of(deleted(first), deleted(second))).as("%d回目", i + 1).containsExactlyInAnyOrder(true, false);
			jdbc.update("UPDATE users SET role_id = ? WHERE id IN (?, ?)", IPPAN_ROLE_ID, first, second);
		}
	}

	@Test
	@DisplayName("2つの G-05 が同時に、同じユーザを削除する：15回とも、片方だけ成功し、片方は 404。version は1")
	void sameUserAtTheSameTime() throws Exception {
		for (int i = 0; i < ROUNDS; i++) {
			long target = user("d" + i, IPPAN_ROLE_ID);

			List<Throwable> failures = together(() -> delete(target, loginUserId), () -> delete(target, loginUserId));

			assertThat(failures).as("%d回目", i + 1).singleElement().isInstanceOf(NotFoundException.class);
			assertThat(jdbc.queryForObject("SELECT version FROM users WHERE id = ?", Integer.class, target)).isEqualTo(1);
		}
	}

	@Test
	@DisplayName("G-05（管理できる人を削除）と H-04（もう1人の権限から「権限を管理する」を外す）が同時：15回とも、片方だけ成功する（0人にならない）")
	void deleteAndRoleUpdateAtTheSameTime() throws Exception {
		demoteFirstManagers();
		for (int i = 0; i < ROUNDS; i++) {
			long roleOfTarget = role("e" + i + "x", "PERMISSION_MANAGE");
			long roleOfAnother = role("e" + i + "y", "PERMISSION_MANAGE");
			long target = user("e" + i + "x", roleOfTarget);
			long another = user("e" + i + "y", roleOfAnother);
			String name = PREFIX + "e" + i + "y";

			List<Throwable> failures = together(() -> delete(target, loginUserId),
					() -> roleUpdateService.update(new RoleUpdateItemServiceInDto(roleOfAnother, name,
							List.of(PermissionCode.LOAN_SELF), 0, loginUserId)));

			assertThat(failures).as("%d回目", i + 1).singleElement().isInstanceOf(BusinessRuleException.class);
			// 負けるのは、G-05（E00064）か H-04（E00074）。ほかの理由で失敗していないことも確かめる
			assertThat(failures.get(0).getMessage()).as("%d回目", i + 1).isIn("E00064", "E00074");
			long managers = jdbc.queryForObject("SELECT COUNT(*) FROM users u JOIN role_permissions p "
					+ "ON p.role_id = u.role_id WHERE p.permission_code = 'PERMISSION_MANAGE' AND u.deleted_at IS NULL",
					Long.class);
			assertThat(managers).as("%d回目", i + 1).isEqualTo(1);
			jdbc.update("UPDATE users SET role_id = ? WHERE id IN (?, ?)", IPPAN_ROLE_ID, target, another);
		}
	}

	@Test
	@DisplayName("「ログインしたまま」の行を消すところで失敗したら、削除も取り消す（1つのまとまり）")
	void rollback() {
		long target = user("f", IPPAN_ROLE_ID);
		jdbc.update("INSERT INTO persistent_logins (username, series, token, last_used) "
				+ "VALUES ('g5lk-f@example.com', 'g5lk-f', 'token', NOW())");
		doThrow(new IllegalStateException("テストの失敗")).when(persistentLoginCriteria).deleteBySeriesIn(any());

		assertThatThrownBy(() -> delete(target, loginUserId)).hasMessage("テストの失敗");

		assertThat(deleted(target)).isFalse();
		assertThat(jdbc.queryForObject("SELECT version FROM users WHERE id = ?", Integer.class, target)).isZero();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM persistent_logins WHERE series = 'g5lk-f'", Integer.class))
				.isEqualTo(1);
	}

	private void delete(long id, long by) {
		service.delete(new UserDeleteItemServiceInDto(id, by));
	}

	/** 最初のデータの総務の人を一般社員にする（管理できる人を、このテストで足した人だけにする）。 */
	private void demoteFirstManagers() {
		firstManagers.forEach(id -> jdbc.update("UPDATE users SET role_id = ? WHERE id = ?", IPPAN_ROLE_ID, id));
	}

	/** 2つの処理を同時に始めて、失敗したほうの例外を返す（両方成功なら空）。 */
	private static List<Throwable> together(Runnable first, Runnable second) throws Exception {
		CyclicBarrier start = new CyclicBarrier(2);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			List<Future<?>> futures = List.of(first, second).stream().<Future<?>>map(task -> executor.submit(() -> {
				start.await(10, TimeUnit.SECONDS);
				task.run();
				return null;
			})).toList();
			List<Throwable> failures = new ArrayList<>();
			for (Future<?> future : futures) {
				try {
					future.get(20, TimeUnit.SECONDS);
				} catch (ExecutionException e) {
					failures.add(e.getCause());
				}
			}
			return failures;
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	private long role(String suffix, String code) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())",
				PREFIX + suffix);
		long id = jdbc.queryForObject("SELECT id FROM roles WHERE name = ? AND deleted_at IS NULL", Long.class,
				PREFIX + suffix);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", id, code);
		return id;
	}

	private long user(String suffix, long roleId) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) "
				+ "VALUES (?, '山田 太郎', ?, ?, NOW(), NOW())", PREFIX + suffix, "g5lk-" + suffix + "@example.com",
				roleId);
		return jdbc.queryForObject("SELECT id FROM users WHERE user_code = ?", Long.class, PREFIX + suffix);
	}

	private long equipment(String suffix) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at) "
				+ "VALUES (?, 1, 'MANAGED', NOW(), NOW())", PREFIX + suffix);
		return jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = ?", Long.class, PREFIX + suffix);
	}

	private boolean deleted(long userId) {
		return jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM users WHERE id = ?", Boolean.class, userId);
	}

	private static void assertStillWaiting(Future<?> future) {
		assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	private static Throwable failure(Future<?> future) throws Exception {
		try {
			future.get(10, TimeUnit.SECONDS);
			throw new AssertionError("G-05 がエラーにならなかった");
		} catch (ExecutionException e) {
			return e.getCause();
		}
	}

	private static void stop(ExecutorService executor, CountDownLatch commit) throws InterruptedException {
		commit.countDown();
		executor.shutdown();
		executor.awaitTermination(30, TimeUnit.SECONDS);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}

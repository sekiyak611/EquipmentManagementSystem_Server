package jp.co.highjunk.equipment.api.role.update.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemService;
import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemServiceInDto;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemService;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * H-04 が、ほかの処理と同時に動くとき（詳細設計 role/H-04_権限を変える.md の8章）のテスト。
 * 本当に別々のまとまりを同時に動かして確定させるので、@Transactional を付けず、最後に元に戻す
 * （テストで作った権限・ユーザは消し、総務の権限は、始める前の内容に書き戻す）。
 * H-04 と G-03（ユーザを登録する）の組み合わせは、UserEntryItemLockTest で確かめる。
 */
@SpringBootTest
@DisplayName("H-04 権限を変える：同時に動いたとき")
class RoleUpdateItemLockTest {

	static final String PREFIX = "H4LOCK";

	static final String MANAGE = "PERMISSION_MANAGE";

	static final long SOUMU_ROLE_ID = 1;

	static final long IPPAN_ROLE_ID = 2;

	static final int ROUNDS = 15;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	RoleUpdateItemService service;

	@Autowired
	RoleEntryItemService entryService;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	private Map<String, Object> soumuRole;

	private List<String> soumuCodes;

	private long loginUserId;

	@BeforeEach
	void remember() {
		soumuRole = jdbc.queryForMap("SELECT name, version, updated_at, updated_by FROM roles WHERE id = ?",
				SOUMU_ROLE_ID);
		soumuCodes = codes(SOUMU_ROLE_ID);
		loginUserId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM users WHERE user_code LIKE ?", PREFIX + "%");
		for (Long id : jdbc.queryForList("SELECT id FROM roles WHERE name LIKE ?", Long.class, PREFIX + "%")) {
			jdbc.update("DELETE FROM role_permissions WHERE role_id = ?", id);
			jdbc.update("DELETE FROM roles WHERE id = ?", id);
		}
		jdbc.update("UPDATE roles SET name = ?, version = ?, updated_at = ?, updated_by = ? WHERE id = ?",
				soumuRole.get("name"), soumuRole.get("version"), soumuRole.get("updated_at"), soumuRole.get("updated_by"),
				SOUMU_ROLE_ID);
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ?", SOUMU_ROLE_ID);
		for (String code : soumuCodes) {
			jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", SOUMU_ROLE_ID, code);
		}
	}

	@Test
	@DisplayName("ほかのまとまりが、もう片方の権限から「権限を管理する」を外して確定していない間：H-04 は順番の行で待ち、確定のあと、最新の内容を数えて「0人になる」（E00074）になる")
	void waitsOnOrderRowAndReadsCommitted() throws Exception {
		long other = managerRole("a");
		CountDownLatch removed = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> remover = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM roles WHERE id = ? FOR UPDATE", Long.class, IPPAN_ROLE_ID);
				jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_code = ?", other, MANAGE);
				removed.countDown();
				await(commit);
			}));
			assertThat(removed.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> update = executor.submit(() -> update(SOUMU_ROLE_ID, "総務", 0, PermissionCode.LOAN_SELF));
			verify(roleCriteria, timeout(5000)).findIdByIdForUpdate(IPPAN_ROLE_ID);
			assertStillWaiting(update);

			commit.countDown();
			remover.get(10, TimeUnit.SECONDS);
			assertThat(failure(update)).isInstanceOf(BusinessRuleException.class).hasMessage("E00074");
		} finally {
			stop(executor, commit);
		}

		assertThat(codes(SOUMU_ROLE_ID)).containsExactlyInAnyOrderElementsOf(soumuCodes);
	}

	@Test
	@DisplayName("ほかの人（H-03）が同じ名前の権限を足して確定していない間：H-04 は待ち、確定のあと、入力欄 name のエラー（E00058）。変えない")
	void sameNameAsUncommittedEntry() throws Exception {
		long target = role("b", "LOAN_SELF");
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> entry = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())",
						PREFIX + "同じ名前");
				inserted.countDown();
				await(commit);
			}));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> update = executor
					.submit(() -> update(target, PREFIX + "同じ名前", 0, PermissionCode.EQUIPMENT_VIEW));
			// 名前の確かめを通って、書き換えるところまで進んだことを確かめる（そのあとで待たされる）
			verify(roleCriteria, timeout(5000)).updateByIdAndVersion(any(Long.class), any(Integer.class),
					any(Role.class));
			assertStillWaiting(update);

			commit.countDown();
			entry.get(10, TimeUnit.SECONDS);
			assertThat(failure(update)).isInstanceOfSatisfying(FieldErrorException.class,
					e -> assertThat(e.getErrors()).containsExactly(ErrorItem.ofField("name", "E00058")));
		} finally {
			stop(executor, commit);
		}

		assertThat(codes(target)).containsExactly("LOAN_SELF");
	}

	@Test
	@DisplayName("2つの H-04 が同時に、別々の権限から「権限を管理する」を外す：15回とも、片方だけ成功し、片方は E00074。管理できる人は0人にならない")
	void twoRolesLoseManageAtTheSameTime() throws Exception {
		long first = managerRole("c");
		long second = managerRole("d");
		// 管理できる人を、テストの2つの権限だけにする（終わったら書き戻す）
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_code = ?", SOUMU_ROLE_ID, MANAGE);

		for (int i = 0; i < ROUNDS; i++) {
			int version = i;
			List<Throwable> failures = together(
					() -> update(first, PREFIX + "c", version(first), PermissionCode.LOAN_SELF),
					() -> update(second, PREFIX + "d", version(second), PermissionCode.LOAN_SELF));

			assertThat(failures).as("%d回目", version + 1).hasSize(1);
			assertThat(failures.get(0)).isInstanceOf(BusinessRuleException.class).hasMessage("E00074");
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM role_permissions WHERE role_id IN (?, ?) "
					+ "AND permission_code = ?", Long.class, first, second, MANAGE)).isEqualTo(1);
			for (long id : new long[] { first, second }) {
				jdbc.update("INSERT IGNORE INTO role_permissions (role_id, permission_code) VALUES (?, ?)", id, MANAGE);
			}
		}
	}

	@Test
	@DisplayName("2つの H-04 が同時に、同じ権限を同じ version で保存する：15回とも、片方だけ成功し、片方は 409（E00075）")
	void sameRoleSameVersion() throws Exception {
		long target = role("e", "LOAN_SELF");

		for (int i = 0; i < ROUNDS; i++) {
			int version = i;
			List<Throwable> failures = together(
					() -> update(target, PREFIX + "e", version, PermissionCode.EQUIPMENT_VIEW),
					() -> update(target, PREFIX + "e", version, PermissionCode.LOAN_MANAGE));

			assertThat(failures).as("%d回目", version + 1).hasSize(1);
			assertThat(failures.get(0)).isInstanceOf(ConflictException.class).hasMessage("E00075");
			assertThat(version(target)).isEqualTo(version + 1);
			assertThat(codes(target)).hasSize(1);
		}
	}

	@Test
	@DisplayName("2つの H-04 が同時に、違う権限の権限項目を入れ替える：15回とも、両方成功する（デッドロックにならない）")
	void differentRolesAtTheSameTime() throws Exception {
		long first = role("f", "LOAN_SELF");
		long second = role("g", "LOAN_SELF");

		for (int i = 0; i < ROUNDS; i++) {
			int version = i;
			PermissionCode code = i % 2 == 0 ? PermissionCode.EQUIPMENT_VIEW : PermissionCode.LOAN_SELF;

			assertThat(together(() -> update(first, PREFIX + "f", version, code),
					() -> update(second, PREFIX + "g", version, code))).as("%d回目", version + 1).isEmpty();
		}
		assertThat(codes(first)).containsExactly("EQUIPMENT_VIEW");
		assertThat(codes(second)).containsExactly("EQUIPMENT_VIEW");
	}

	@Test
	@DisplayName("H-04（権限項目を入れ替える）と H-03（違う名前で作る）が同時：15回とも、両方成功する（デッドロックにならない）")
	void updateAndEntryAtTheSameTime() throws Exception {
		long target = role("h", "LOAN_SELF");

		for (int i = 0; i < ROUNDS; i++) {
			int version = i;
			PermissionCode code = i % 2 == 0 ? PermissionCode.EQUIPMENT_VIEW : PermissionCode.LOAN_SELF;
			String newName = PREFIX + "new" + i;

			assertThat(together(() -> update(target, PREFIX + "h", version, code),
					() -> entryService.entry(new RoleEntryItemServiceInDto(newName,
							List.of(PermissionCode.LOAN_SELF, PermissionCode.CONFIRM_SELF), loginUserId))))
					.as("%d回目", version + 1).isEmpty();
		}
	}

	private void update(long id, String name, int version, PermissionCode code) {
		service.update(new RoleUpdateItemServiceInDto(id, name, List.of(code), version, loginUserId));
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

	private long role(String suffix, String... codes) {
		LocalDateTime now = LocalDateTime.now();
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, ?, ?)",
				PREFIX + suffix, now, now);
		long id = jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", Long.class, PREFIX + suffix);
		for (String code : codes) {
			jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", id, code);
		}
		return id;
	}

	/** 「権限を管理する」を持ち、ユーザが1人いる権限を作る。 */
	private long managerRole(String suffix) {
		long id = role(suffix, MANAGE, "LOAN_SELF");
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) "
				+ "VALUES (?, '山田 太郎', ?, ?, NOW(), NOW())", PREFIX + suffix, "h4lock-" + suffix + "@example.com", id);
		return id;
	}

	private int version(long roleId) {
		return jdbc.queryForObject("SELECT version FROM roles WHERE id = ?", Integer.class, roleId);
	}

	private List<String> codes(long roleId) {
		return jdbc.queryForList("SELECT permission_code FROM role_permissions WHERE role_id = ?", String.class, roleId);
	}

	private static void assertStillWaiting(Future<?> future) throws Exception {
		try {
			future.get(1, TimeUnit.SECONDS);
			throw new AssertionError("H-04 が待たされずに終わった");
		} catch (TimeoutException expected) {
			// 待たされている
		}
	}

	private static Throwable failure(Future<?> future) throws Exception {
		try {
			future.get(10, TimeUnit.SECONDS);
			throw new AssertionError("H-04 がエラーにならなかった");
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

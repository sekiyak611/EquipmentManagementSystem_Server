package jp.co.highjunk.equipment.api.role.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.api.role.entry.item.model.RoleEntryItemRestOutDto;
import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemService;
import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;

/**
 * H-03 がほかの処理と同時に動くとき（詳細設計 role/H-03_権限を作る.md の4章の6・8、8章）のテスト。
 * ほかの処理が行を押さえて、確定させずにいる状態を本当に作り、その間に H-03 を動かす。
 * 2つのまとまりを別々に確定させるので、このテストは @Transactional を付けず、最後に消す。
 */
@SpringBootTest
@DisplayName("H-03 権限を作る：同時に動くとき")
class RoleEntryItemLockTest {

	static final String NAME = "H3LOCK";

	static final String OTHER_NAME = "H3LOCK別";

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	RoleEntryItemService service;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	@AfterEach
	void cleanUp() {
		for (Long id : jdbc.queryForList("SELECT id FROM roles WHERE name IN (?, ?)", Long.class, NAME, OTHER_NAME)) {
			jdbc.update("DELETE FROM role_permissions WHERE role_id = ?", id);
			jdbc.update("DELETE FROM roles WHERE id = ?", id);
		}
	}

	@Test
	@DisplayName("同じ名前：先の人の確定を待たされ、確定したあと、重複禁止に当たって入力欄 name のエラー（「この名前はすでに使われています」のコード E00058）。権限は1つだけ")
	void sameName() throws Exception {
		whileOtherHolds(NAME, (create, commit) -> {
			// 名前の確かめを通って、足すところまで進んだことを確かめる（そのあとで待たされる）
			verify(roleCriteria, timeout(5000)).insert(any(Role.class));
			try {
				create.get(1, TimeUnit.SECONDS);
				throw new AssertionError("H-03 が待たされずに終わった");
			} catch (TimeoutException expected) {
				// 待たされている
			}
			commit.countDown();
			try {
				create.get(10, TimeUnit.SECONDS);
				throw new AssertionError("H-03 がエラーにならなかった");
			} catch (ExecutionException e) {
				assertThat(e.getCause()).isInstanceOfSatisfying(FieldErrorException.class,
						error -> assertThat(error.getErrors()).containsExactly(ErrorItem.ofField("name", "E00058")));
			}
		});

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE name = ?", Long.class, NAME)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM role_permissions p, roles r WHERE p.role_id = r.id AND r.name = ?",
				Long.class, NAME)).isZero();
	}

	@Test
	@DisplayName("違う名前：先の人が確定していなくても、待たされずに作れる（8章）")
	void differentName() throws Exception {
		whileOtherHolds(OTHER_NAME, (create, commit) -> assertThat(create.get(5, TimeUnit.SECONDS).getName())
				.isEqualTo(NAME));
	}

	@Test
	@DisplayName("順番の行が FOR UPDATE で押さえられている（取り込み・権限の変更と削除の間）：何も足さずに確定まで待ち、そのあと作れる（障害 ZPOP-483）")
	void waitsForOrderRow() throws Exception {
		whileHolding(() -> lockDefaultRole("FOR UPDATE"), (create, commit) -> {
			assertWaitingForOrderRow(create);
			commit.countDown();
			assertThat(create.get(10, TimeUnit.SECONDS).getName()).isEqualTo(NAME);
		});

		assertThat(countRoles(NAME)).isEqualTo(1);
	}

	@Test
	@DisplayName("順番の行を待つ間に、同じ名前が確定した：待ったあとの名前の確かめで見つけて、足そうとせずに入力欄 name のエラー（READ_COMMITTED。障害 ZPOP-483）")
	void sameNameCommittedWhileWaiting() throws Exception {
		whileHolding(() -> {
			lockDefaultRole("FOR UPDATE");
			insertRole(NAME);
		}, (create, commit) -> {
			assertWaitingForOrderRow(create);
			commit.countDown();
			assertNameDuplicated(create);
		});

		verify(roleCriteria, never()).insert(any(Role.class));
		assertThat(countRoles(NAME)).isEqualTo(1);
	}

	@Test
	@DisplayName("順番の行が FOR SHARE で押さえられている（ユーザの登録など）：待たされずに作れる（8章）")
	void doesNotWaitForSharedOrderRow() throws Exception {
		whileHolding(() -> lockDefaultRole("FOR SHARE"),
				(create, commit) -> assertThat(create.get(5, TimeUnit.SECONDS).getName()).isEqualTo(NAME));
	}

	@Test
	@DisplayName("H-03 が先：順番の行を確定まで持ち続けるので、あとから FOR UPDATE で押さえる側（取り込みなど）は、H-03 が終わるまで待つ（障害 ZPOP-483）")
	void holdsOrderRowUntilCommit() throws Exception {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch resume = new CountDownLatch(1);
		// 権限の行を足したあと、確定する前で、H-03 を止める
		doAnswer(invocation -> {
			Object result = invocation.callRealMethod();
			inserted.countDown();
			await(resume);
			return result;
		}).when(roleCriteria).insert(any(Role.class));
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<RoleEntryItemRestOutDto> create = executor.submit(
					() -> service.entry(new RoleEntryItemServiceInDto(NAME, List.of(PermissionCode.LOAN_SELF), userId)));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> later = executor
					.submit(() -> transaction.executeWithoutResult(status -> lockDefaultRole("FOR UPDATE")));
			try {
				later.get(1, TimeUnit.SECONDS);
				throw new AssertionError("H-03 が順番の行を持っていないので、待たされずに押さえられた");
			} catch (TimeoutException expected) {
				// 待たされている
			}

			resume.countDown();
			assertThat(create.get(10, TimeUnit.SECONDS).getName()).isEqualTo(NAME);
			later.get(10, TimeUnit.SECONDS);
		} finally {
			resume.countDown();
			executor.shutdown();
			executor.awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	/** 別のまとまりが otherName の権限を足して確定させずにいる間に、NAME の権限を H-03 で作り始めて、確かめる。 */
	private void whileOtherHolds(String otherName, Verification verification) throws Exception {
		whileHolding(() -> insertRole(otherName), verification);
	}

	/** 別のまとまりが work をして確定させずにいる間に、NAME の権限を H-03 で作り始めて、確かめる。 */
	private void whileHolding(Runnable work, Verification verification) throws Exception {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> other = executor.submit(() -> transaction.executeWithoutResult(status -> {
				work.run();
				held.countDown();
				await(commit);
			}));
			assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();

			Future<RoleEntryItemRestOutDto> create = executor.submit(
					() -> service.entry(new RoleEntryItemServiceInDto(NAME, List.of(PermissionCode.LOAN_SELF), userId)));
			verification.verify(create, commit);

			commit.countDown();
			other.get(10, TimeUnit.SECONDS);
		} finally {
			commit.countDown();
			executor.shutdown();
			executor.awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	private void insertRole(String name) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())", name);
	}

	/**
	 * 順番の行（一般社員の権限の行）を、lock（FOR UPDATE か FOR SHARE）で押さえる。本物の処理と同じく、ID を普通の読みで調べてから、
	 * ID で1行だけを押さえる（is_default で探しながら押さえると、索引がなく、ほかの行と行の追加まで止めてしまう）。
	 */
	private void lockDefaultRole(String lock) {
		long id = jdbc.queryForObject("SELECT id FROM roles WHERE is_default = TRUE AND deleted_at IS NULL", Long.class);
		jdbc.queryForObject("SELECT id FROM roles WHERE id = ? " + lock, Long.class, id);
	}

	/** H-03 が順番の行を読みに行き、そこで待たされていて、まだ何も足していないことを確かめる。 */
	private void assertWaitingForOrderRow(Future<RoleEntryItemRestOutDto> create) throws Exception {
		verify(roleCriteria, timeout(5000)).findIdByIdForShare(anyLong());
		try {
			create.get(1, TimeUnit.SECONDS);
			throw new AssertionError("H-03 が待たされずに終わった");
		} catch (TimeoutException expected) {
			// 待たされている
		}
		verify(roleCriteria, never()).insert(any(Role.class));
	}

	private static void assertNameDuplicated(Future<RoleEntryItemRestOutDto> create) throws Exception {
		try {
			create.get(10, TimeUnit.SECONDS);
			throw new AssertionError("H-03 がエラーにならなかった");
		} catch (ExecutionException e) {
			assertThat(e.getCause()).isInstanceOfSatisfying(FieldErrorException.class,
					error -> assertThat(error.getErrors()).containsExactly(ErrorItem.ofField("name", "E00058")));
		}
	}

	private long countRoles(String name) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE name = ?", Long.class, name);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private interface Verification {

		void verify(Future<RoleEntryItemRestOutDto> create, CountDownLatch commit) throws Exception;
	}
}

package jp.co.highjunk.equipment.api.role.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
 * H-03 どうしが同時に動くとき（詳細設計 role/H-03_権限を作る.md の4章の8・8章）のテスト。
 * 先の人が権限を足して、確定させずにいる状態を本当に作り、その間に H-03 を動かす。
 * 2つのまとまりを別々に確定させるので、このテストは @Transactional を付けず、最後に消す。
 */
@SpringBootTest
@DisplayName("H-03 権限を作る：同時に作られたとき")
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

	/** 別のまとまりが otherName の権限を足して確定させずにいる間に、NAME の権限を H-03 で作り始めて、確かめる。 */
	private void whileOtherHolds(String otherName, Verification verification) throws Exception {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> other = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())",
						otherName);
				inserted.countDown();
				await(commit);
			}));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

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

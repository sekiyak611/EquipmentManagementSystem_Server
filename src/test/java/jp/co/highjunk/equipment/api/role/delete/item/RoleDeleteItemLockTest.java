package jp.co.highjunk.equipment.api.role.delete.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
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
import java.util.concurrent.atomic.AtomicReference;

import jp.co.highjunk.equipment.api.role.delete.item.service.RoleDeleteItemService;
import jp.co.highjunk.equipment.api.role.delete.item.service.RoleDeleteItemServiceInDto;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemService;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * H-05 が、ほかの処理と同時に動くとき（詳細設計 role/H-05_権限を消す.md の8章）のテスト。
 * 本当に別々のまとまりを同時に動かして確定させるので、@Transactional を付けず、最後に足したものを消して元に戻す。
 * 1・2つ目は、ほかの処理の代わりに SQL でまとまりを作る。本物の G-03 と組み合わせる順は、H-05 が先・G-03 が先の2件で固定して確かめる。
 * 「同時に始める」テストは、どちらが先になるかは決まらない（デッドロックや、あってはならない結果が出ないことを確かめる）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("H-05 権限を消す：同時に動いたとき")
class RoleDeleteItemLockTest {

	/** このテストで足す権限の名前・ユーザの userCode の頭 */
	static final String PREFIX = "H5Lk";

	static final long IPPAN_ROLE_ID = 2;

	static final int ROUNDS = 15;

	static final String ONE_USER = "この権限を使っている人がいるため削除できません（1人）";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	RoleDeleteItemService service;

	@Autowired
	RoleUpdateItemService updateService;

	@Autowired
	FakeSlackSender slack;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	@MockitoSpyBean
	UserCriteria userCriteria;

	private long maxTokenId;

	private long maxUserId;

	private long maxRoleId;

	private long loginUserId;

	@BeforeEach
	void remember() {
		maxTokenId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM password_tokens", Long.class);
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
		maxRoleId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM roles", Long.class);
		loginUserId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		slack.clear();
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
		jdbc.update("DELETE FROM users WHERE id > ?", maxUserId);
		jdbc.update("DELETE FROM role_permissions WHERE role_id > ?", maxRoleId);
		jdbc.update("DELETE FROM roles WHERE id > ?", maxRoleId);
		slack.clear();
	}

	@Test
	@DisplayName("その権限のユーザの登録が確定していない間：H-05 は消す権限の行で待ち、確定のあと数えて「1人」（E00072）になる。消さない")
	void waitsForUncommittedUserAndCountsIt() throws Exception {
		long target = role("a");
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> entry = executor.submit(() -> transaction.executeWithoutResult(status -> {
				user("a", target);
				inserted.countDown();
				await(commit);
			}));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> deletion = executor.submit(() -> delete(target));
			verify(roleCriteria, timeout(5000)).findIdByIdForUpdate(target);
			assertStillWaiting(deletion);

			commit.countDown();
			entry.get(10, TimeUnit.SECONDS);
			assertThat(failure(deletion)).isInstanceOf(BusinessRuleException.class).hasMessage(ONE_USER);
		} finally {
			stop(executor, commit);
		}

		assertThat(deletedAt(target)).isNull();
	}

	@Test
	@DisplayName("順番の行（一般社員の権限の行）をほかが押さえている間：H-05 は消す権限の行より前にそこで待ち、確定のあと、最新の内容を数える（READ_COMMITTED）")
	void waitsOnOrderRowFirst() throws Exception {
		long target = role("b");
		long userId = user("b", IPPAN_ROLE_ID);
		CountDownLatch moved = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// これから作る G-04 の形：順番の行を押さえて、ユーザの権限を付け替える
			Future<?> mover = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM roles WHERE id = ? FOR UPDATE", Long.class, IPPAN_ROLE_ID);
				jdbc.update("UPDATE users SET role_id = ? WHERE id = ?", target, userId);
				moved.countDown();
				await(commit);
			}));
			assertThat(moved.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> deletion = executor.submit(() -> delete(target));
			verify(roleCriteria, timeout(5000)).findIdByIdForUpdate(IPPAN_ROLE_ID);
			assertStillWaiting(deletion);
			verify(roleCriteria, never()).findIdByIdForUpdate(target);

			commit.countDown();
			mover.get(10, TimeUnit.SECONDS);
			assertThat(failure(deletion)).isInstanceOf(BusinessRuleException.class).hasMessage(ONE_USER);
		} finally {
			stop(executor, commit);
		}

		assertThat(deletedAt(target)).isNull();
	}

	@Test
	@DisplayName("2つの H-05 が同時に、同じ権限を消す：15回とも、片方だけ成功し、片方は 404")
	// 結果の確かめ。行の押さえの守りは、1・2つ目のテストで確かめる
	void sameRoleAtTheSameTime() throws Exception {
		for (int i = 0; i < ROUNDS; i++) {
			long target = role("c" + i);

			List<Throwable> failures = together(() -> delete(target), () -> delete(target));

			assertThat(failures).as("%d回目", i + 1).hasSize(1);
			assertThat(failures.get(0)).isInstanceOf(NotFoundException.class);
			assertThat(jdbc.queryForObject("SELECT version FROM roles WHERE id = ?", Integer.class, target)).isEqualTo(1);
		}
	}

	@Test
	@DisplayName("H-05 と H-04 が同時に、同じ権限に対して動く：15回とも、削除は成功し、H-04 は成功か 404（デッドロックにならない）")
	void deleteAndUpdateAtTheSameTime() throws Exception {
		for (int i = 0; i < ROUNDS; i++) {
			long target = role("d" + i);
			String name = PREFIX + "d" + i;

			List<Throwable> failures = together(() -> delete(target), () -> updateService.update(
					new RoleUpdateItemServiceInDto(target, name, List.of(PermissionCode.EQUIPMENT_VIEW), 0, loginUserId)));

			assertThat(failures).as("%d回目", i + 1).hasSizeLessThanOrEqualTo(1)
					.allSatisfy(failure -> assertThat(failure).isInstanceOf(NotFoundException.class));
			assertThat(deletedAt(target)).as("%d回目", i + 1).isNotNull();
			// H-04 が先なら変えてから消える（version 2）。H-05 が先なら H-04 は何も変えない（version 1）
			assertThat(jdbc.queryForObject("SELECT version FROM roles WHERE id = ?", Integer.class, target))
					.as("%d回目", i + 1).isEqualTo(failures.isEmpty() ? 2 : 1);
			assertThat(jdbc.queryForList("SELECT permission_code FROM role_permissions WHERE role_id = ?", String.class,
					target)).as("%d回目", i + 1).containsExactly(failures.isEmpty() ? "EQUIPMENT_VIEW" : "LOAN_SELF");
		}
	}

	@Test
	@DisplayName("H-05 が先（消す書き換えの直前で止める）：G-03 は権限の行で待ち、確定のあと「権限を選んでください」。ユーザはできない")
	void deleteFirstThenUserEntry() throws Exception {
		long target = role("g");
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeUpdate = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		doAnswer(invocation -> {
			beforeUpdate.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(roleCriteria).markDeleted(eq(target), any(), anyInt(), any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> deletion = executor.submit(() -> delete(target));
			assertThat(beforeUpdate.await(10, TimeUnit.SECONDS)).isTrue();

			Future<MockHttpServletResponse> entry = executor.submit(() -> entry(csrf, PREFIX + "g", target));
			verify(roleCriteria, timeout(5000)).findIdByIdForShare(target);
			assertStillWaiting(entry);

			go.countDown();
			deletion.get(10, TimeUnit.SECONDS);
			assertRoleChoiceError(entry.get(10, TimeUnit.SECONDS));
		} finally {
			stop(executor, go);
		}

		assertThat(deletedAt(target)).isNotNull();
		assertThat(userCount(target)).isZero();
	}

	@Test
	@DisplayName("G-03 が先（ユーザを足す直前で止める）：H-05 は消す権限の行で待ち、登録の確定のあと数えて「1人」（E00072）。消さない")
	void userEntryFirstThenDelete() throws Exception {
		long target = role("h");
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		// users の INSERT の直前で止める（外部キーのロックがまだないので、G-03 が先に権限の行を押さえていることを確かめられる）
		doAnswer(invocation -> {
			beforeInsert.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(userCriteria).insert(any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<MockHttpServletResponse> entry = executor.submit(() -> entry(csrf, PREFIX + "h", target));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> deletion = executor.submit(() -> delete(target));
			verify(roleCriteria, timeout(5000)).findIdByIdForUpdate(target);
			assertStillWaiting(deletion);

			go.countDown();
			assertThat(entry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertThat(failure(deletion)).isInstanceOf(BusinessRuleException.class).hasMessage(ONE_USER);
		} finally {
			stop(executor, go);
		}

		assertThat(deletedAt(target)).isNull();
		assertThat(userCount(target)).isEqualTo(1);
	}

	@Test
	@DisplayName("H-05 と G-03（その権限でユーザを登録する）が同時：15回とも、登録が成功して削除は「1人」か、削除が成功して登録は「権限を選んでください」。削除済みの権限のユーザはできない")
	void deleteAndUserEntryAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int i = 0; i < ROUNDS; i++) {
			long target = role("e" + i);
			String code = PREFIX + "e" + i;
			AtomicReference<MockHttpServletResponse> response = new AtomicReference<>();

			List<Throwable> failures = together(() -> delete(target), () -> response.set(entry(csrf, code, target)));

			if (failures.isEmpty()) {
				assertRoleChoiceError(response.get());
				assertThat(deletedAt(target)).isNotNull();
				assertThat(userCount(target)).isZero();
			} else {
				assertThat(failures).as("%d回目", i + 1).hasSize(1);
				assertThat(failures.get(0)).isInstanceOf(BusinessRuleException.class).hasMessage(ONE_USER);
				assertThat(response.get().getStatus()).as("%d回目", i + 1).isEqualTo(201);
				assertThat(deletedAt(target)).isNull();
				assertThat(userCount(target)).isEqualTo(1);
			}
		}
	}

	/** G-03（POST /api/users）で、その権限のユーザを1人登録して、応答を返す。 */
	private MockHttpServletResponse entry(RequestPostProcessor csrf, String userCode, long roleId) {
		try {
			return mockMvc.perform(post("/api/users")
					.with(authentication(new UsernamePasswordAuthenticationToken(
							new LoginUser(loginUserId, LocalDateTime.now()), null, List.of())))
					.with(csrf)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"userCode\":\"" + userCode + "\",\"name\":\"同時テスト\",\"email\":\"" + userCode
							+ "@example.com\",\"roleId\":" + roleId + "}"))
					.andReturn().getResponse();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static void assertRoleChoiceError(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).isEqualTo(400);
		assertThat(response.getContentAsString(StandardCharsets.UTF_8))
				.contains("\"field\":\"roleId\"")
				.contains("権限を選んでください");
	}

	private long userCount(long roleId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role_id = ?", Long.class, roleId);
	}

	private void delete(long id) {
		service.delete(new RoleDeleteItemServiceInDto(id, loginUserId));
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

	/** 使っている人がいない権限を作る。 */
	private long role(String suffix) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())",
				PREFIX + suffix);
		long id = jdbc.queryForObject("SELECT id FROM roles WHERE name = ? AND deleted_at IS NULL", Long.class,
				PREFIX + suffix);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'LOAN_SELF')", id);
		return id;
	}

	private long user(String suffix, long roleId) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) "
				+ "VALUES (?, '山田 太郎', ?, ?, NOW(), NOW())", PREFIX + suffix, "h5lk-" + suffix + "@example.com",
				roleId);
		return jdbc.queryForObject("SELECT id FROM users WHERE user_code = ?", Long.class, PREFIX + suffix);
	}

	private LocalDateTime deletedAt(long roleId) {
		return jdbc.queryForObject("SELECT deleted_at FROM roles WHERE id = ?", LocalDateTime.class, roleId);
	}

	private static void assertStillWaiting(Future<?> future) {
		assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	private static Throwable failure(Future<?> future) throws Exception {
		try {
			future.get(10, TimeUnit.SECONDS);
			throw new AssertionError("H-05 がエラーにならなかった");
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

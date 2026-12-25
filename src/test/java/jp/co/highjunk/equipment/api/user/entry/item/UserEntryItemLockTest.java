package jp.co.highjunk.equipment.api.user.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-03 の、同時に動いたときの守り（詳細設計 user/G-03_ユーザを登録する.md の8章「実機で確かめること」の①②③⑤。common.md 3.23）のテスト。
 * 実際のデータベースで、複数の処理を同時に動かし、デッドロック（503）や不具合（500）にならないことを確かめる。
 * 2つ以上の処理を別々に動かすので、このテストは @Transactional を付けず、最後に足したものを消して元に戻す。
 * ⑤（権限の削除と同時。ZPOP-471）は、H-05 の代わりに、権限の行を FOR UPDATE するまとまりを、このテストの中で動かして確かめる。
 * あわせて、同じ roles の行を押さえる H-04（権限を変える）と同時に動かしても、失敗しないことを確かめる。
 * ④（G-04 と同時）は、G-04 の実装がそろってから確かめる（未実施）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("G-03 ユーザを登録する：同時に動いたとき")
class UserEntryItemLockTest {

	private static final String SOUMU = "soumu@example.com";

	private static final String IPPAN = "ippan@example.com";

	/** このテストで足すユーザの userCode の頭（あとで消すときの目印） */
	private static final String PREFIX = "Lk";

	private static final int ROUNDS = 15;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	FakeSlackSender slack;

	@Autowired
	PlatformTransactionManager transactionManager;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	@MockitoSpyBean
	UserCriteria userCriteria;

	private long maxTokenId;

	private long maxUserId;

	private long maxRoleId;

	@BeforeEach
	void remember() {
		maxTokenId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM password_tokens", Long.class);
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
		maxRoleId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM roles", Long.class);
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
	@DisplayName("① G-03 と G-03 が、別の userCode・メールアドレス・同じ権限で同時：どちらも 201。デッドロック（503）・500 にならない")
	void differentUsersAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			List<Result> results = runAtTheSameTime(List.of(
					() -> entry(csrf, PREFIX + "a" + r, "lk-a" + r + "@example.com"),
					() -> entry(csrf, PREFIX + "b" + r, "lk-b" + r + "@example.com"),
					() -> entry(csrf, PREFIX + "c" + r, "lk-c" + r + "@example.com")));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactly(201, 201, 201);
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE user_code LIKE ?", Integer.class, PREFIX + "%"))
				.isEqualTo(ROUNDS * 3);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE id > ? AND purpose = 'REGISTER'",
				Integer.class, maxTokenId)).isEqualTo(ROUNDS * 3);
	}

	@Test
	@DisplayName("② 同じ userCode が同時（3つ）：1つだけ 201、残りは 400（userCode「このユーザIDはすでに使われています」）。500・503 にならない。ユーザは1行")
	void sameUserCodeAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			String code = PREFIX + "same" + r;
			List<Result> results = runAtTheSameTime(List.of(
					() -> entry(csrf, code, "lk-x" + r + "@example.com"),
					() -> entry(csrf, code, "lk-y" + r + "@example.com"),
					() -> entry(csrf, code, "lk-z" + r + "@example.com")));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactlyInAnyOrder(201, 400, 400);
			for (Result result : results) {
				if (result.getStatus() == 400) {
					assertThat(result.getBody()).contains("\"field\":\"userCode\"").contains("このユーザIDはすでに使われています");
				}
			}
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE user_code = ?", Integer.class, code)).isEqualTo(1);
		}
	}

	@Test
	@DisplayName("② 同じメールアドレスが同時（3つ。大文字・小文字が違っても）：1つだけ 201、残りは 400（email「このメールアドレスはすでに使われています」）。500・503 にならない")
	void sameEmailAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			String email = "lk-same" + r + "@example.com";
			List<Result> results = runAtTheSameTime(List.of(
					() -> entry(csrf, PREFIX + "p" + r, email),
					() -> entry(csrf, PREFIX + "q" + r, email.toUpperCase()),
					() -> entry(csrf, PREFIX + "s" + r, email)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactlyInAnyOrder(201, 400, 400);
			for (Result result : results) {
				if (result.getStatus() == 400) {
					assertThat(result.getBody()).contains("\"field\":\"email\"").contains("このメールアドレスはすでに使われています");
				}
			}
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email)).isEqualTo(1);
		}
	}

	@Test
	@DisplayName("③ G-03 と A-04（リンクの依頼。前のリンクがない既存のユーザへ）が同時：どちらも成功（201・202）。デッドロック（503）・500 にならない")
	void withPasswordResetRequestAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			// 前のリンクがない状態にしてから（このテストが足したリンクだけを消す。もとからあるリンクは消さない）、足す人の ID に近い
			// 既存のユーザへ依頼する（索引の隙間のロックの確かめ。詳細設計 8章）。前のリンクがあるときは、PasswordLinkIssuerLockTest で確かめる
			jdbc.update("DELETE FROM password_tokens WHERE id > ? AND user_id = (SELECT id FROM users WHERE email = ?)",
					maxTokenId, IPPAN);
			List<Result> results = runAtTheSameTime(List.of(
					() -> entry(csrf, PREFIX + "m" + r, "lk-m" + r + "@example.com"),
					() -> resetRequest(csrf, IPPAN),
					() -> entry(csrf, PREFIX + "n" + r, "lk-n" + r + "@example.com"),
					() -> resetRequest(csrf, IPPAN)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactly(201, 202, 201, 202);
		}
	}

	@Test
	@DisplayName("⑤(a) 権限の削除が先：G-03 は確定を待ち、400（roleId「権限を選んでください」）。ユーザ・リンク・DM は増えない（ZPOP-471）")
	void roleDeletedFirst() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("Lk権限a");
		CountDownLatch deleted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		CountDownLatch checked = new CountDownLatch(1);
		// G-03 の「権限があるか」の確かめ（ロックをかけない読み）が終わったことを知るための目印
		doAnswer(invocation -> {
			Object result = invocation.callRealMethod();
			checked.countDown();
			return result;
		}).when(roleCriteria).existsById(roleId);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 権限を消す側：権限の行を押さえて deleted_at を入れ、確定させずに待つ
			Future<?> deleter = executor.submit(() -> readCommitted().executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM roles WHERE id = ? FOR UPDATE", Long.class, roleId);
				jdbc.update("UPDATE roles SET deleted_at = NOW() WHERE id = ?", roleId);
				deleted.countDown();
				await(commit);
			}));
			assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> entry = executor
					.submit(() -> entry(csrf, SOUMU, PREFIX + "da", "lk-da@example.com", roleId));
			assertThat(checked.await(10, TimeUnit.SECONDS)).isTrue();
			assertStillWaiting(entry);

			commit.countDown();
			deleter.get(10, TimeUnit.SECONDS);
			Result result = entry.get(10, TimeUnit.SECONDS);

			assertThat(result.getStatus()).isEqualTo(400);
			assertThat(result.getBody()).contains("\"field\":\"roleId\"").contains("権限を選んでください");
		} finally {
			commit.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id > ?", Integer.class, maxUserId)).isZero();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE id > ?", Integer.class, maxTokenId))
				.isZero();
		assertThat(slack.findAll()).isEmpty();
	}

	@Test
	@DisplayName("⑤(b) G-03 が先：users に足す前に権限の行を押さえているので、削除の側は待ち、確定したあとに数えると 1人（ZPOP-471）")
	void roleDeletedLater() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("Lk権限b");
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		// users の INSERT の直前で止める（INSERT のあとだと、直す前でも外部キーの確かめのロックで削除の側が待つ）
		doAnswer(invocation -> {
			beforeInsert.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(userCriteria).insert(any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> entry = executor
					.submit(() -> entry(csrf, SOUMU, PREFIX + "db", "lk-db@example.com", roleId));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			// 権限を消す側：権限の行を押さえてから、使っている人を数える
			Future<Integer> deleter = executor.submit(() -> readCommitted().execute(status -> {
				jdbc.queryForObject("SELECT id FROM roles WHERE id = ? FOR UPDATE", Long.class, roleId);
				return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role_id = ? AND deleted_at IS NULL",
						Integer.class, roleId);
			}));
			assertStillWaiting(deleter);

			go.countDown();
			assertThat(entry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertThat(deleter.get(10, TimeUnit.SECONDS)).isEqualTo(1);
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("同じ権限を付ける G-03 どうしは、権限の行の共有ロックで待たない：2つとも users に足す直前まで進み、どちらも 201")
	void sameRoleDoesNotWait() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("Lk権限d");
		CountDownLatch bothBeforeInsert = new CountDownLatch(2);
		CountDownLatch go = new CountDownLatch(1);
		// 権限の行を押さえたまま、users に足す直前で止める。押さえ方が排他ロックなら、2つ目はここまで来られない
		doAnswer(invocation -> {
			bothBeforeInsert.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(userCriteria).insert(any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> first = executor
					.submit(() -> entry(csrf, SOUMU, PREFIX + "h1", "lk-h1@example.com", roleId));
			Future<Result> second = executor
					.submit(() -> entry(csrf, SOUMU, PREFIX + "h2", "lk-h2@example.com", roleId));

			assertThat(bothBeforeInsert.await(10, TimeUnit.SECONDS)).isTrue();
			go.countDown();
			assertThat(first.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertThat(second.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("G-03 と H-04（権限を変える）が同時：付ける権限を変えている間も、権限を選べない人の登録も、成功する。デッドロック（503）・500 にならない")
	void withRoleUpdateAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("Lk権限c");
		long creatorRoleId = insertRole("Lk登録だけ");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'USER_CREATE')", creatorRoleId);
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at)"
				+ " VALUES ('LkCreator', '登録だけの人', 'lk-creator@example.com', ?, NOW(), NOW())", creatorRoleId);
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			int version = jdbc.queryForObject("SELECT version FROM roles WHERE id = ?", Integer.class, roleId);
			List<Result> results = runAtTheSameTime(List.of(
					() -> entry(csrf, SOUMU, PREFIX + "e" + r, "lk-e" + r + "@example.com", roleId),
					() -> updateRole(csrf, roleId, "Lk権限c", version),
					() -> entry(csrf, "lk-creator@example.com", PREFIX + "f" + r, "lk-f" + r + "@example.com", null),
					() -> entry(csrf, SOUMU, PREFIX + "g" + r, "lk-g" + r + "@example.com", roleId)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactly(201, 200, 201, 201);
		}
	}

	// ---------------------------------------------------------------- 道具

	@Getter
	@AllArgsConstructor
	private static class Result {

		private final int status;

		private final String body;
	}

	/** 全部の処理を、そろって動き出すように待たせてから、同時に動かし、結果を並べた順に返す。 */
	private List<Result> runAtTheSameTime(List<Callable<Result>> tasks) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
		CountDownLatch ready = new CountDownLatch(tasks.size());
		CountDownLatch go = new CountDownLatch(1);
		try {
			List<Future<Result>> futures = new ArrayList<>();
			for (Callable<Result> task : tasks) {
				futures.add(executor.submit(() -> {
					ready.countDown();
					go.await(10, TimeUnit.SECONDS);
					return task.call();
				}));
			}
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			go.countDown();
			List<Result> results = new ArrayList<>();
			for (Future<Result> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	/** 総務が、一般社員の権限で登録する。 */
	private Result entry(RequestPostProcessor csrf, String userCode, String email) throws Exception {
		return entry(csrf, SOUMU, userCode, email, 2L);
	}

	/** roleId が null なら、roleId を送らない。 */
	private Result entry(RequestPostProcessor csrf, String loginEmail, String userCode, String email, Long roleId)
			throws Exception {
		LoginUser loginUser = new LoginUser(userId(loginEmail), LocalDateTime.now());
		var response = mockMvc.perform(post("/api/users")
				.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of())))
				.with(csrf)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"userCode\":\"" + userCode + "\",\"name\":\"同時テスト\",\"email\":\"" + email + "\""
						+ (roleId == null ? "" : ",\"roleId\":" + roleId) + "}"))
				.andReturn().getResponse();
		return new Result(response.getStatus(), response.getContentAsString());
	}

	private Result resetRequest(RequestPostProcessor csrf, String email) throws Exception {
		var response = mockMvc.perform(post("/api/auth/password-reset-requests")
				.with(csrf)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\"}"))
				.andReturn().getResponse();
		return new Result(response.getStatus(), response.getContentAsString());
	}

	private Result updateRole(RequestPostProcessor csrf, long roleId, String name, int version) throws Exception {
		LoginUser loginUser = new LoginUser(userId(SOUMU), LocalDateTime.now());
		var response = mockMvc.perform(put("/api/roles/{id}", roleId)
				.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of())))
				.with(csrf)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"" + name + "\",\"permissionCodes\":[\"EQUIPMENT_VIEW\"],\"version\":" + version + "}"))
				.andReturn().getResponse();
		return new Result(response.getStatus(), response.getContentAsString());
	}

	private long insertRole(String name) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())", name);
		return jdbc.queryForObject("SELECT id FROM roles WHERE name = ? AND deleted_at IS NULL", Long.class, name);
	}

	private TransactionTemplate readCommitted() {
		TransactionTemplate template = new TransactionTemplate(transactionManager);
		template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
		return template;
	}

	/** 1秒待っても終わらないこと（行のロックを待っている）。 */
	private static void assertStillWaiting(Future<?> future) {
		assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}
}

package jp.co.highjunk.equipment.common.passwordlink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * パスワード設定用のリンクを作る部品（common.md 3.14。PasswordLinkIssuer）を、同時に動かしたときの守りのテスト
 * （障害 ZPOP-467。common.md 3.23 の12）。「前のリンクを無効にする」を、ロックをかけない読みで調べ、あるときだけ、
 * 主キーを指定して書き換える形に直したので、**前のリンクがあるとき**に、別のユーザの処理の INSERT と同時に動かしても、
 * デッドロック（503）にならないことを、実際のデータベースで確かめる（前のリンクがないときの G-03 の確かめは、G-03 の単体テスト（ZPOP-267）の UserEntryItemLockTest）。
 * リンクを作る処理は、G-03（ユーザを登録する）と A-04（リンクの依頼）を、HTTP で呼んで動かす。
 * 2つ以上の処理を別々に動かすので、このテストは @Transactional を付けず、最後に足したものを消して元に戻す。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("common.passwordlink パスワード設定用のリンクを作る：前のリンクがあるとき、同時に動いたとき")
class PasswordLinkIssuerLockTest {

	private static final String SOUMU = "soumu@example.com";

	private static final String IPPAN = "ippan@example.com";

	/** このテストで足すユーザの userCode の頭（あとで消すときの目印） */
	private static final String PREFIX = "Pl";

	private static final int ROUNDS = 15;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	FakeSlackSender slack;

	@Autowired
	Clock clock;

	private long maxTokenId;

	private long maxUserId;

	@BeforeEach
	void remember() {
		maxTokenId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM password_tokens", Long.class);
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
		slack.clear();
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
		jdbc.update("DELETE FROM users WHERE id > ?", maxUserId);
		slack.clear();
	}

	@Test
	@DisplayName("前のリンクがある人2人への A-04 と、G-03 が同時：どれも成功（202・201）。デッドロック（503）・500 にならない。前のリンクは無効になり、有効なリンクは1人に1つ")
	void withPreviousLinksAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long ippan = userId(IPPAN);
		long soumu = userId(SOUMU);
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
			// 5分より前に作った、まだ使っていないリンク（A-04 の「5分に1回」に当たらず、新しいリンクが作られる。前のリンクがある状態）
			long ippanOld = oldLink(ippan, "1");
			long soumuOld = oldLink(soumu, "2");

			List<Result> results = runAtTheSameTime(List.of(
					() -> resetRequest(csrf, IPPAN),
					() -> entry(csrf, PREFIX + "a" + r, "pl-a" + r + "@example.com"),
					() -> resetRequest(csrf, SOUMU),
					() -> entry(csrf, PREFIX + "b" + r, "pl-b" + r + "@example.com")));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactly(202, 201, 202, 201);
			assertThat(revokedAt(ippanOld)).as("%d 回目：ippan の前のリンク", round).isNotNull();
			assertThat(revokedAt(soumuOld)).as("%d 回目：soumu の前のリンク", round).isNotNull();
			assertThat(activeLinks(ippan)).as("%d 回目：ippan の有効なリンク", round).isEqualTo(1);
			assertThat(activeLinks(soumu)).as("%d 回目：soumu の有効なリンク", round).isEqualTo(1);
			// G-03 で足した2人：ユーザが作られ、有効な REGISTER のリンクを、ちょうど1つずつ持つ
			for (String code : List.of(PREFIX + "a" + r, PREFIX + "b" + r)) {
				long newUserId = jdbc.queryForObject("SELECT id FROM users WHERE user_code = ?", Long.class, code);
				assertThat(activeLinks(newUserId)).as("%d 回目：%s の有効なリンク", round, code).isEqualTo(1);
				assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND purpose = 'REGISTER'",
						Integer.class, newUserId)).as("%d 回目：%s の REGISTER のリンク", round, code).isEqualTo(1);
			}
		}
	}

	@Test
	@DisplayName("同じ人への A-04 が同時（前のリンクがある。5つ）：リンクが作られるのは1つだけ（5分に1回）。ほかは何も作らず 202。デッドロック（503）・500 にならない。有効なリンクは1つ")
	void sameUserAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long ippan = userId(IPPAN);
		for (int round = 0; round < ROUNDS; round++) {
			jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
			long old = oldLink(ippan, "1");

			List<Result> results = runAtTheSameTime(List.of(
					() -> resetRequest(csrf, IPPAN), () -> resetRequest(csrf, IPPAN), () -> resetRequest(csrf, IPPAN),
					() -> resetRequest(csrf, IPPAN), () -> resetRequest(csrf, IPPAN)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsOnly(202);
			assertThat(revokedAt(old)).as("%d 回目：前のリンク", round).isNotNull();
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND id > ? AND purpose = 'RESET'",
					Integer.class, ippan, maxTokenId)).as("%d 回目：RESET のリンク（前の1つと、新しい1つ）", round).isEqualTo(2);
			assertThat(activeLinks(ippan)).as("%d 回目：有効なリンク", round).isEqualTo(1);
			assertThat(slack.findAll()).as("%d 回目：DM", round).hasSize(1);
			slack.clear();
		}
	}

	// ---------------------------------------------------------------- 道具

	@Getter
	@AllArgsConstructor
	private static class Result {

		private final int status;

		private final String body;
	}

	/** 10分前に作った、まだ使っていない・無効にしていない RESET のリンクを足し、id を返す。 */
	private long oldLink(long userId, String suffix) {
		LocalDateTime tenMinutesAgo = LocalDateTime.now(clock).minusMinutes(10);
		jdbc.update("INSERT INTO password_tokens (user_id, token_hash, purpose, expires_at, created_at) VALUES (?, ?, 'RESET', ?, ?)",
				userId, (suffix + userId + "-" + System.nanoTime() + "x".repeat(64)).substring(0, 64), tenMinutesAgo.plusMinutes(30), tenMinutesAgo);
		return jdbc.queryForObject("SELECT MAX(id) FROM password_tokens WHERE user_id = ?", Long.class, userId);
	}

	private Object revokedAt(long tokenId) {
		return jdbc.queryForObject("SELECT revoked_at FROM password_tokens WHERE id = ?", Object.class, tokenId);
	}

	private int activeLinks(long userId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND used_at IS NULL AND revoked_at IS NULL",
				Integer.class, userId);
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

	private Result entry(RequestPostProcessor csrf, String userCode, String email) throws Exception {
		LoginUser loginUser = new LoginUser(userId(SOUMU), LocalDateTime.now());
		var response = mockMvc.perform(post("/api/users")
				.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of())))
				.with(csrf)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"userCode\":\"" + userCode + "\",\"name\":\"同時テスト\",\"email\":\"" + email + "\",\"roleId\":2}"))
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

	private long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}
}

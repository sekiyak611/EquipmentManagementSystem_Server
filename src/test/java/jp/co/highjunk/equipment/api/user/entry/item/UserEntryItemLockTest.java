package jp.co.highjunk.equipment.api.user.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
 * G-03 の、同時に動いたときの守り（詳細設計 user/G-03_ユーザを登録する.md の8章「実機で確かめること」の①②③。common.md 3.23）のテスト。
 * 実際のデータベースで、複数の処理を同時に動かし、デッドロック（503）や不具合（500）にならないことを確かめる。
 * 2つ以上の処理を別々に動かすので、このテストは @Transactional を付けず、最後に足したものを消して元に戻す。
 * ④（G-04 と同時）・⑤（H-05 と同時）は、G-04・H-05 の実装がそろってから確かめる（この MR では未実施）。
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

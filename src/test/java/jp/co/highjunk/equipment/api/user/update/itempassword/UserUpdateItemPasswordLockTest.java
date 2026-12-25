package jp.co.highjunk.equipment.api.user.update.itempassword;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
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
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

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
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.common.slack.SlackDirectMessage;
import jp.co.highjunk.equipment.dao.criteria.PasswordTokenCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * G-06 の、同時に動いたとき・確定してから DM を送ること・途中の失敗（詳細設計の4章・8章。ZPOP-279）。
 * 別々の処理を本当に確定させるので、このテストは @Transactional を付けず、最後に足したものを消して元に戻す。
 * 「同時に始める」テストは、どちらが先になるかは決まらない。順番が大事な所は、片方を途中で止める2件で確かめる。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("G-06 パスワード設定用のリンクを送り直す：同時に動いたとき・確定と巻き戻し")
class UserUpdateItemPasswordLockTest {

	private static final String SOUMU = "soumu@example.com";

	private static final String EMAIL = "g6lock@example.com";

	private static final int ROUNDS = 15;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Clock clock;

	@MockitoSpyBean
	FakeSlackSender slack;

	@MockitoSpyBean
	UserCriteria userCriteria;

	@MockitoSpyBean
	PasswordTokenCriteria passwordTokenCriteria;

	private long maxTokenId;

	private long maxUserId;

	private long soumuId;

	private long targetId;

	@BeforeEach
	void setUp() {
		maxTokenId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM password_tokens", Long.class);
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
		soumuId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, SOUMU);
		long roleId = jdbc.queryForObject("SELECT id FROM roles WHERE is_default = TRUE", Long.class);
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at)"
				+ " VALUES ('G6Lk0001', '同時 太郎', ?, 'x', ?, NOW(), NOW())", EMAIL, roleId);
		targetId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
		slack.clear();
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
		jdbc.update("DELETE FROM users WHERE id > ?", maxUserId);
		slack.clear();
	}

	@Test
	@DisplayName("同じ人への G-06 を2つ同時（前のリンクがある。15回）：どちらも 200。503 にならず、有効なリンクは1つ。DM は2通")
	void sameUserAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			long old = oldLink(round);

			List<MockHttpServletResponse> responses = runAtTheSameTime(List.of(() -> resend(csrf), () -> resend(csrf)));

			assertThat(responses).extracting(MockHttpServletResponse::getStatus).as("%d 回目", round).containsOnly(200);
			assertThat(revokedAt(old)).as("%d 回目：前のリンク", round).isNotNull();
			assertThat(newPurposes(old)).as("%d 回目：作ったリンク", round).containsExactly("RESEND", "RESEND");
			assertThat(activeLinks()).as("%d 回目：有効なリンク", round).isEqualTo(1);
			assertThat(slack.findAll()).as("%d 回目：DM", round).hasSize(2);
			slack.clear();
			jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
		}
	}

	@Test
	@DisplayName("同じ人への G-06 と A-04 を同時に始める（15回）：200 と 202。503 にならず、2つとも作られて、有効なリンクは1つ")
	void resendAndResetRequestAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			long old = oldLink(round);
			boolean resendFirstInList = round % 2 == 0;

			List<Callable<MockHttpServletResponse>> tasks = resendFirstInList
					? List.of(() -> resend(csrf), () -> resetRequest(csrf))
					: List.of(() -> resetRequest(csrf), () -> resend(csrf));
			List<MockHttpServletResponse> responses = runAtTheSameTime(tasks);

			assertThat(responses).extracting(MockHttpServletResponse::getStatus).as("%d 回目", round)
					.containsExactlyInAnyOrder(200, 202);
			assertThat(newPurposes(old)).as("%d 回目：作ったリンク", round).containsExactlyInAnyOrder("RESEND", "RESET");
			assertThat(revokedAt(old)).as("%d 回目：前のリンク", round).isNotNull();
			assertThat(activeLinks()).as("%d 回目：有効なリンク", round).isEqualTo(1);
			slack.clear();
			jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
		}
	}

	@Test
	@DisplayName("G-06 が先（リンクを足す直前で止める）：A-04 はユーザの行で待つ。あとに作った A-04 のリンクだけが有効")
	void resendFirst() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long old = oldLink(0);

		runInOrder(() -> resend(csrf), () -> resetRequest(csrf), 200, 202);

		assertThat(newPurposes(old)).containsExactly("RESEND", "RESET");
		assertThat(activePurposes()).containsExactly("RESET");
	}

	@Test
	@DisplayName("A-04 が先（リンクを足す直前で止める）：G-06 はユーザの行で待つ。あとに作った G-06 のリンクだけが有効")
	void resetRequestFirst() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long old = oldLink(0);

		runInOrder(() -> resetRequest(csrf), () -> resend(csrf), 202, 200);

		assertThat(newPurposes(old)).containsExactly("RESET", "RESEND");
		assertThat(activePurposes()).containsExactly("RESEND");
	}

	@Test
	@DisplayName("DM は、リンクが確定してから送る（送るとき、まとまりの外で、別の接続からリンクが見える）")
	void sendsAfterCommit() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		AtomicBoolean inTransaction = new AtomicBoolean(true);
		AtomicReference<List<String>> visible = new AtomicReference<>();
		doAnswer(invocation -> {
			inTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
			visible.set(activePurposes());
			return invocation.callRealMethod();
		}).when(slack).sendDirectMessage(anyString(), any(SlackDirectMessage.class));

		assertThat(resend(csrf).getStatus()).isEqualTo(200);

		assertThat(inTransaction).isFalse();
		assertThat(visible.get()).containsExactly("RESEND");
	}

	@Test
	@DisplayName("リンクを足すところで失敗したら、前のリンクの無効化も元に戻る。500。DM は送らない")
	void rollsBack() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long old = oldLink(0);
		doThrow(new IllegalStateException("テストの失敗")).when(passwordTokenCriteria).insert(any());

		MockHttpServletResponse response = resend(csrf);

		assertThat(response.getStatus()).isEqualTo(500);
		assertThat(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
				.contains("問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。");
		assertThat(revokedAt(old)).isNull();
		assertThat(newPurposes(old)).isEmpty();
		assertThat(slack.findAll()).isEmpty();
	}

	// ---------------------------------------------------------------- 道具

	private MockHttpServletResponse resend(RequestPostProcessor csrf) throws Exception {
		RequestPostProcessor login = authentication(new UsernamePasswordAuthenticationToken(
				new LoginUser(soumuId, LocalDateTime.now()), null, List.of()));
		return mockMvc.perform(post("/api/users/" + targetId + "/password-link").with(login).with(csrf))
				.andReturn().getResponse();
	}

	private MockHttpServletResponse resetRequest(RequestPostProcessor csrf) throws Exception {
		return mockMvc.perform(post("/api/auth/password-reset-requests").with(csrf)
				.contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + EMAIL + "\"}"))
				.andReturn().getResponse();
	}

	/**
	 * first をリンクを足す直前で止め、second がユーザの行を押さえる読みまで進んで待つことを確かめてから、first を先に進める。
	 */
	private void runInOrder(Callable<MockHttpServletResponse> first, Callable<MockHttpServletResponse> second,
			int firstStatus, int secondStatus) throws Exception {
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		AtomicBoolean stopped = new AtomicBoolean();
		doAnswer(invocation -> {
			if (stopped.compareAndSet(false, true)) {
				beforeInsert.countDown();
				go.await(10, TimeUnit.SECONDS);
			}
			return invocation.callRealMethod();
		}).when(passwordTokenCriteria).insert(any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<MockHttpServletResponse> firstResponse = executor.submit(first);
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();
			Future<MockHttpServletResponse> secondResponse = executor.submit(second);
			verify(userCriteria, timeout(5000).times(2)).findIdByIdForUpdateIncludingDeleted(targetId);
			assertThatThrownBy(() -> secondResponse.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			go.countDown();
			assertThat(firstResponse.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(firstStatus);
			assertThat(secondResponse.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(secondStatus);
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	/** 全部の処理を、そろって動き出すように待たせてから、同時に動かし、結果を並べた順に返す。 */
	private List<MockHttpServletResponse> runAtTheSameTime(List<Callable<MockHttpServletResponse>> tasks) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
		CountDownLatch ready = new CountDownLatch(tasks.size());
		CountDownLatch go = new CountDownLatch(1);
		try {
			List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
			for (Callable<MockHttpServletResponse> task : tasks) {
				futures.add(executor.submit(() -> {
					ready.countDown();
					go.await(10, TimeUnit.SECONDS);
					return task.call();
				}));
			}
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			go.countDown();
			List<MockHttpServletResponse> responses = new ArrayList<>();
			for (Future<MockHttpServletResponse> future : futures) {
				responses.add(future.get(30, TimeUnit.SECONDS));
			}
			return responses;
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	/** 10分前に作った、まだ使っていないリンクを足し、id を返す（A-04 の「5分に1回」に当たらない） */
	private long oldLink(int round) {
		LocalDateTime tenMinutesAgo = LocalDateTime.now(clock).minusMinutes(10);
		jdbc.update("INSERT INTO password_tokens (user_id, token_hash, purpose, expires_at, created_at) VALUES (?, ?, 'RESET', ?, ?)",
				targetId, (round + "-" + System.nanoTime() + "0".repeat(64)).substring(0, 64), tenMinutesAgo.plusMinutes(30),
				tenMinutesAgo);
		return jdbc.queryForObject("SELECT MAX(id) FROM password_tokens WHERE user_id = ?", Long.class, targetId);
	}

	private Object revokedAt(long tokenId) {
		return jdbc.queryForObject("SELECT revoked_at FROM password_tokens WHERE id = ?", Object.class, tokenId);
	}

	/** old より後に作られたリンクの用途（作った順） */
	private List<String> newPurposes(long old) {
		return jdbc.queryForList("SELECT purpose FROM password_tokens WHERE user_id = ? AND id > ? ORDER BY id",
				String.class, targetId, old);
	}

	private List<String> activePurposes() {
		return jdbc.queryForList(
				"SELECT purpose FROM password_tokens WHERE user_id = ? AND used_at IS NULL AND revoked_at IS NULL ORDER BY id",
				String.class, targetId);
	}

	private int activeLinks() {
		return activePurposes().size();
	}
}

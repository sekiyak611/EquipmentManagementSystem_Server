package jp.co.highjunk.equipment.api.auth.passwordtokens.use;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariDataSource;

import jp.co.highjunk.equipment.common.constant.PasswordLinkPurpose;
import jp.co.highjunk.equipment.common.passwordlink.PasswordLinkIssuer;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * A-06 の、行を押さえる順番（ユーザ → パスワード設定用のリンク。詳細設計 auth/A-06_合言葉でパスワードを決める.md の4章の 2-2・8章、
 * common.md 3.23 の1）のテスト。同じ人への A-04（依頼）が、ユーザの行を押さえてから、その人のリンクを取り消そうとしている間に、
 * A-06 が動いても、デッドロックにならず、A-06 が待たされ、リンクが取り消されたのを見て 400 になることを確かめる。
 * 2つのまとまりを別々に動かすので、このテストは @Transactional を付けず、最後に元に戻す。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("A-06 合言葉でパスワードを決める：同じ人への依頼（A-04）と同時に動いたとき")
class AuthPasswordTokensUseLockTest {

	private static final String IPPAN = "ippan@example.com";

	private static final String PREFIX = "http://localhost:8080/password-set?token=";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	DataSource dataSource;

	@Autowired
	FakeSlackSender slack;

	@Autowired
	PasswordLinkIssuer issuer;

	private Map<String, Object> original;

	private long userId;

	@BeforeEach
	void remember() {
		original = jdbc.queryForMap(
				"SELECT id, password_hash, failed_login_count, locked_at, session_valid_after, updated_at, updated_by FROM users WHERE email = ?",
				IPPAN);
		userId = ((Number) original.get("id")).longValue();
		jdbc.update("DELETE FROM password_tokens WHERE user_id = ?", userId);
		slack.clear();
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM password_tokens WHERE user_id = ?", userId);
		jdbc.update(
				"UPDATE users SET password_hash = ?, failed_login_count = ?, locked_at = ?, session_valid_after = ?, updated_at = ?, updated_by = ? WHERE id = ?",
				original.get("password_hash"), original.get("failed_login_count"), original.get("locked_at"),
				original.get("session_valid_after"), original.get("updated_at"), original.get("updated_by"), userId);
		slack.clear();
	}

	@Test
	@DisplayName("A-04 がユーザの行を押さえてリンクを取り消す間に A-06 が動いても、デッドロックにならず、A-06 は 400（パスワードは変わらない）")
	void noDeadlockWithLinkRequest() throws Exception {
		String token = issuer.issue(userId, PasswordLinkPurpose.RESET).getLinkUrl().substring(PREFIX.length());
		String hashBefore = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, userId);
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);

		CountDownLatch userLocked = new CountDownLatch(1);
		CountDownLatch revoke = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// A-04 の動き：ユーザの行を FOR UPDATE で押さえ、そのあとで、その人のリンクを取り消す
			Future<?> request = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE", Long.class, userId);
				userLocked.countDown();
				await(revoke);
				jdbc.update("UPDATE password_tokens SET revoked_at = NOW() WHERE user_id = ? AND used_at IS NULL"
						+ " AND revoked_at IS NULL", userId);
			}));
			assertThat(userLocked.await(10, TimeUnit.SECONDS)).isTrue();

			// A-06：ユーザの行を先に押さえようとして、待たされる（リンクの行には、まだ触れていない）
			Future<Integer> use = executor.submit(() -> mockMvc.perform(post("/api/auth/password-tokens/use")
					.with(csrf)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"token\":\"" + token + "\",\"password\":\"Lock-Test-Pass-1\","
							+ "\"passwordConfirm\":\"Lock-Test-Pass-1\"}"))
					.andReturn().getResponse().getStatus());
			// A-06 が、まとまりを始めて、ユーザの行を待つところまで進むのを待つ（遅い環境で、動き出す前に先へ進まないため）
			waitUntilUseIsWaiting();
			assertThat(use.isDone()).as("A-06 は、ユーザの行を待たされている").isFalse();

			// A-04 の動きが進む。A-06 がリンクの行を持っていないので、待たずに取り消せて、確定する
			revoke.countDown();
			request.get(10, TimeUnit.SECONDS);
			assertThat(use.get(10, TimeUnit.SECONDS)).as("取り消されたリンクなので 400（デッドロックの 500 ではない）")
					.isEqualTo(400);
		} finally {
			revoke.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}

		assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, userId))
				.isEqualTo(hashBefore);
		assertThat(slack.findAll()).isEmpty();
	}

	/**
	 * A-06 が、まとまりを始めて（DB の接続を取って）、ユーザの行を待つところまで進むのを待つ。テスト用のユーザは、ロックの待ちを調べる権限
	 * （PROCESS）を持たないので、接続の使用中の数（A-04 役の分と合わせて2以上）が増えるのを待ち、そのあと、普通の読み（合言葉の確かめ）が終わる
	 * ぶんの短い時間を置く。
	 */
	private void waitUntilUseIsWaiting() throws InterruptedException {
		long deadline = System.currentTimeMillis() + 10_000;
		while (System.currentTimeMillis() < deadline) {
			if (((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections() >= 2) {
				Thread.sleep(1000);
				return;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("A-06 が、まとまりを始めなかった");
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}

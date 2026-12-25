package jp.co.highjunk.equipment.api.user.update.itempassword;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.passwordlink.PasswordLinkTokens;
import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.common.slack.SentSlackMessage;
import jp.co.highjunk.equipment.common.slack.SlackDirectMessage;
import jp.co.highjunk.equipment.common.slack.SlackSendResult;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * G-06 パスワード設定用のリンクを送り直す（詳細設計 user/G-06_パスワード設定用のリンクを送り直す.md。ZPOP-279）のテスト。
 * 期待する文・状態コード・DM の文は、詳細設計の3章・9章・11章のとおりに、このテストに書く（コードの定数は使わない）。
 * 書き込みは、テストが終わるたびに元に戻す（@Transactional）。同時に動かしたとき・確定してから送ること・途中の失敗は
 * UserUpdateItemPasswordLockTest。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("G-06 パスワード設定用のリンクを送り直す")
class UserUpdateItemPasswordApiTest {

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String BAD_INPUT = "入力内容に誤りがあります。";

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_LOGGED_IN = "ログインしてください。";

	static final String TITLE = "【備品管理】パスワード設定のご案内";

	static final String LINK_PREFIX = "http://localhost:8080/password-set?token=";

	static final String TARGET_EMAIL = "yamada@example.com";

	static final String NEW_PASSWORD = "Xq7#kd9!Lm2";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	FakeSlackSender slack;

	@Autowired
	Clock clock;

	/** 送る側（USER_UPDATE だけを持つ）と、送られる側 */
	long operatorId;

	long targetId;

	long noneRole;

	@BeforeEach
	void setUp() {
		slack.clear();
		long updateRole = role("更新だけ", "USER_UPDATE");
		noneRole = role("ユーザの権限なし", "LOAN_SELF", "CONFIRM_SELF");
		operatorId = user("U-Operator", "操作 次郎", "operator@example.com", updateRole, "x");
		targetId = user("U-Target06", "山田 太郎", TARGET_EMAIL, noneRole, "x");
	}

	// ---------------------------------------------------------------- ① 成功

	@Test
	@DisplayName("成功：200。data は dmSent（true）だけ。リンク・合言葉は返さない。users と、相手のログインしたままの記録は変えない")
	void success() throws Exception {
		jdbc.update("INSERT INTO persistent_logins (username, series, token, last_used) VALUES (?, 'g06-series', 'g06-token', NOW())",
				TARGET_EMAIL);
		String before = users();

		String body = send(targetId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data.dmSent").value(true))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andReturn().getResponse().getContentAsString();

		assertThat(body).doesNotContain("token").doesNotContain("password-set");
		assertThat(users()).isEqualTo(before);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM persistent_logins WHERE username = ? AND series = 'g06-series'",
				Integer.class, TARGET_EMAIL)).isEqualTo(1);
	}

	@Test
	@DisplayName("作るリンク：用途 RESEND、有効期限は作った日時から30分。保存するのは合言葉のハッシュだけ")
	void createdLink() throws Exception {
		LocalDateTime before = LocalDateTime.now(clock).minusMinutes(1);
		send(targetId).andExpect(status().isOk());
		LocalDateTime after = LocalDateTime.now(clock).plusMinutes(1);

		List<Map<String, Object>> rows = links(targetId);
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(row.get("purpose")).isEqualTo("RESEND");
		assertThat((LocalDateTime) row.get("created_at")).isBetween(before, after);
		assertThat((LocalDateTime) row.get("expires_at")).isEqualTo(((LocalDateTime) row.get("created_at")).plusMinutes(30));
		assertThat(row.get("used_at")).isNull();
		assertThat(row.get("revoked_at")).isNull();
		String token = token(slack.findAll().get(0));
		assertThat(row.get("token_hash")).isEqualTo(PasswordLinkTokens.hash(token));
		assertThat(row.values().stream().map(String::valueOf)).noneMatch(value -> value.contains(token));
	}

	@Test
	@DisplayName("DM：本人のメールアドレスに、見出し・本文（画面設計 9章の⑧。有効期限30分・リンク）を1通")
	void directMessage() throws Exception {
		send(targetId).andExpect(status().isOk());

		assertThat(slack.findAll()).hasSize(1);
		SentSlackMessage sent = slack.findAll().get(0);
		assertThat(sent.getEmail()).isEqualTo(TARGET_EMAIL);
		assertThat(sent.getTitle()).isEqualTo(TITLE);
		assertThat(sent.getBody()).isEqualTo("総務が、パスワード設定用のリンクを送りました。\n"
				+ "次のリンクから、新しいパスワードを設定してください（有効期限：30分）。\n"
				+ LINK_PREFIX + token(sent) + "\n\n"
				+ "期限が切れたときは、ログイン画面の「パスワードを忘れた方はこちら」から設定できます。");
	}

	@Test
	@DisplayName("ロックされている人にも送れる。ロックは解かない")
	void lockedUser() throws Exception {
		jdbc.update("UPDATE users SET locked_at = '2026-11-08 09:00:00', failed_login_count = 5 WHERE id = ?", targetId);
		String before = users();

		send(targetId).andExpect(status().isOk()).andExpect(jsonPath("$.data.dmSent").value(true));

		assertThat(links(targetId)).hasSize(1);
		assertThat(users()).isEqualTo(before);
	}

	@Test
	@DisplayName("まだパスワードがない人にも送れる")
	void userWithoutPassword() throws Exception {
		long id = user("U-NoPass01", "新人 花子", "shinjin@example.com", noneRole, null);

		send(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.dmSent").value(true));

		assertThat(links(id)).hasSize(1);
		assertThat(slack.findAll().get(0).getEmail()).isEqualTo("shinjin@example.com");
	}

	@Test
	@DisplayName("自分自身にも送れる")
	void self() throws Exception {
		send(operatorId).andExpect(status().isOk()).andExpect(jsonPath("$.data.dmSent").value(true));

		assertThat(links(operatorId)).hasSize(1);
		assertThat(slack.findAll().get(0).getEmail()).isEqualTo("operator@example.com");
	}

	@Test
	@DisplayName("前のリンクは、用途が違っても無効になる。使い終わったリンクと、ほかの人のリンクは変えない")
	void revokesPreviousLinks() throws Exception {
		long reset = link(targetId, "RESET", "a", null);
		long register = link(targetId, "REGISTER", "b", null);
		long lock = link(targetId, "LOCK", "c", null);
		long resend = link(targetId, "RESEND", "d", null);
		long used = link(targetId, "RESET", "e", "2026-11-08 09:10:00");
		long others = link(operatorId, "RESET", "f", null);

		send(targetId).andExpect(status().isOk());

		for (long id : new long[] { reset, register, lock, resend }) {
			assertThat(revokedAt(id)).as("前のリンク %d", id).isNotNull();
		}
		assertThat(revokedAt(used)).isNull();
		assertThat(revokedAt(others)).isNull();
		assertThat(activeLinks(targetId)).isEqualTo(1);
	}

	@Test
	@DisplayName("続けて何回でも送れる（回数・間隔の制限はない）。有効なのは、あとのリンクだけ")
	void noLimit() throws Exception {
		send(targetId).andExpect(status().isOk());
		send(targetId).andExpect(status().isOk());
		send(targetId).andExpect(status().isOk());

		assertThat(slack.findAll()).hasSize(3);
		assertThat(links(targetId)).hasSize(3);
		assertThat(activeLinks(targetId)).isEqualTo(1);
		String last = PasswordLinkTokens.hash(token(slack.findAll().get(2)));
		assertThat(jdbc.queryForObject("SELECT token_hash FROM password_tokens WHERE user_id = ? AND revoked_at IS NULL",
				String.class, targetId)).isEqualTo(last);
	}

	@Test
	@DisplayName("ログ：INFO に、相手の内部ID・操作した人の内部ID・dmSent。氏名・メールアドレス・リンクは出さない")
	void log(CapturedOutput output) throws Exception {
		send(targetId).andExpect(status().isOk());

		List<String> lines = output.getAll().lines().filter(l -> l.contains("リンクを送り直しました")).toList();
		assertThat(lines).hasSize(1);
		assertThat(lines.get(0)).contains("INFO").contains("userId=" + targetId).contains("操作した人=" + operatorId)
				.contains("dmSent=true");
		assertThat(output.getAll()).doesNotContain(token(slack.findAll().get(0))).doesNotContain("password-set?token=");
		assertThat(lines.get(0)).doesNotContain(TARGET_EMAIL).doesNotContain("山田");
	}

	// ---------------------------------------------------------------- ほかの API との組み合わせ

	@Test
	@DisplayName("このリンクは、A-04 の「5分に1回」に数えない：送った直後でも、本人の依頼でリンクが作られ、DM が届く")
	void notCountedByResetRequest() throws Exception {
		send(targetId).andExpect(status().isOk());

		postJson("/api/auth/password-reset-requests", "{\"email\":\"" + TARGET_EMAIL + "\"}")
				.andExpect(status().isAccepted());

		assertThat(links(targetId)).extracting(row -> row.get("purpose")).containsExactly("RESEND", "RESET");
		assertThat(activeLinks(targetId)).isEqualTo(1);
		assertThat(slack.findAll()).hasSize(2);
	}

	@Test
	@DisplayName("DM のリンクは A-05 で使える（用途 RESEND・本人のメールアドレス）")
	void verifyLink() throws Exception {
		send(targetId).andExpect(status().isOk());

		postJson("/api/auth/password-tokens/verify", "{\"token\":\"" + token(slack.findAll().get(0)) + "\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.email").value(TARGET_EMAIL))
				.andExpect(jsonPath("$.data.purpose").value("RESEND"));
	}

	@Test
	@DisplayName("このリンクでパスワードを決めると（A-06）、ロックが解け、初めて決める人にも④「パスワードを変更しました」の DM が届く")
	void usingTheLink() throws Exception {
		long id = user("U-NoPass02", "新人 次郎", "shinjin2@example.com", noneRole, null);
		jdbc.update("UPDATE users SET locked_at = '2026-11-08 09:00:00', failed_login_count = 5 WHERE id = ?", id);
		send(id).andExpect(status().isOk());
		String token = token(slack.findAll().get(0));
		slack.clear();

		postJson("/api/auth/password-tokens/use", "{\"token\":\"" + token + "\",\"password\":\"" + NEW_PASSWORD
				+ "\",\"passwordConfirm\":\"" + NEW_PASSWORD + "\"}").andExpect(status().isOk());

		Map<String, Object> user = jdbc.queryForMap("SELECT password_hash, locked_at, failed_login_count FROM users WHERE id = ?", id);
		assertThat(user.get("password_hash")).isNotNull();
		assertThat(user.get("locked_at")).isNull();
		assertThat(user.get("failed_login_count")).isEqualTo(0);
		assertThat(slack.findAll()).extracting(SentSlackMessage::getTitle).containsExactly("【備品管理】パスワードを変更しました");
		assertThat(slack.findAll().get(0).getEmail()).isEqualTo("shinjin2@example.com");
	}

	// ---------------------------------------------------------------- 対象・ID の形

	@ParameterizedTest
	@ValueSource(strings = { "999999999", "0", "-1" })
	@DisplayName("いないユーザ：404。リンクも DM も作らない")
	void missing(String id) throws Exception {
		int before = count("password_tokens");

		expectError(send(id), 404, NOT_FOUND);

		assertThat(count("password_tokens")).isEqualTo(before);
		assertThat(slack.findAll()).isEmpty();
	}

	@Test
	@DisplayName("削除されたユーザ：404。前のリンクも変えない。DM は送らない")
	void deletedUser() throws Exception {
		long old = link(targetId, "RESET", "g", null);
		jdbc.update("UPDATE users SET deleted_at = '2026-11-08 10:00:00' WHERE id = ?", targetId);

		expectError(send(targetId), 404, NOT_FOUND);

		assertThat(links(targetId)).hasSize(1);
		assertThat(revokedAt(old)).isNull();
		assertThat(slack.findAll()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "99999999999999999999" })
	@DisplayName("ID が数でない：400。errors は null")
	void idNotNumber(String id) throws Exception {
		expectError(send(id), 400, BAD_INPUT);

		assertThat(slack.findAll()).isEmpty();
	}

	// ---------------------------------------------------------------- ログイン・権限

	@Test
	@DisplayName("ログインしていない：401。何も作らない")
	void notLoggedIn() throws Exception {
		expectError(mockMvc.perform(post(url(targetId)).with(CsrfTestHelper.csrfToken(mockMvc))), 401, NOT_LOGGED_IN);

		assertNothingSent();
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。何も作らない")
	void noCsrfToken() throws Exception {
		expectError(mockMvc.perform(post(url(targetId)).with(login(operatorId))), 403, DENIED);

		assertNothingSent();
	}

	@Test
	@DisplayName("USER_UPDATE がない（USER_VIEW と USER_CREATE はある）：403。何も作らない")
	void forbidden() throws Exception {
		long id = user("U-Viewer06", "閲覧 花子", "viewer@example.com", role("閲覧と登録", "USER_VIEW", "USER_CREATE"), "x");

		expectError(send(id, targetId), 403, DENIED);

		assertNothingSent();
	}

	@Test
	@DisplayName("USER_UPDATE 以外の権限項目を全部持っていても：403")
	void forbiddenWithAllOthers() throws Exception {
		String[] others = Arrays.stream(PermissionCode.values()).map(PermissionCode::name)
				.filter(code -> !code.equals("USER_UPDATE")).toArray(String[]::new);
		long id = user("U-Others06", "全部 三郎", "others@example.com", role("USER_UPDATE 以外", others), "x");

		expectError(send(id, targetId), 403, DENIED);

		assertNothingSent();
	}

	@Test
	@DisplayName("権限の確かめが先：権限のない人は、いないユーザを指しても 404 ではなく 403")
	void forbiddenBeforeDatabaseChecks() throws Exception {
		expectError(send(targetId, 999999999L), 403, DENIED);
	}

	// ---------------------------------------------------------------- DM が送れなかったとき

	@Nested
	@SpringBootTest
	@AutoConfigureMockMvc
	@Transactional
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("Slack のDMが送れなかったとき")
	class DirectMessageFailure {

		/** テストの設定では、送り手は FakeSlackSender（テスト用の偽物の Bean）。送れなかった結果を返す偽物に置き換える。 */
		@MockitoBean
		FakeSlackSender slackSender;

		private void expectLinkKeptWithoutDm(SlackSendResult result, CapturedOutput output) throws Exception {
			when(slackSender.sendDirectMessage(eq(TARGET_EMAIL), any(SlackDirectMessage.class))).thenReturn(result);
			long old = link(targetId, "RESET", "h", null);

			send(targetId)
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value(200))
					.andExpect(jsonPath("$.data.dmSent").value(false))
					.andExpect(jsonPath("$.errors").value(nullValue()));

			assertThat(revokedAt(old)).isNotNull();
			assertThat(activeLinks(targetId)).isEqualTo(1);
			String warn = output.getAll().lines().filter(l -> l.contains("送れませんでした")).findFirst().orElseThrow();
			assertThat(warn).contains("WARN").contains("userId=" + targetId).contains(result.name())
					.doesNotContain(TARGET_EMAIL).doesNotContain("token=").doesNotContain(TITLE);
			assertThat(output.getAll()).doesNotContain("password-set?token=");
			String info = output.getAll().lines().filter(l -> l.contains("リンクを送り直しました")).findFirst().orElseThrow();
			assertThat(info).contains("INFO").contains("userId=" + targetId).contains("操作した人=" + operatorId)
					.contains("dmSent=false");

			// 送れなかったあとも、本人の依頼（A-04）でリンクが作られる
			postJson("/api/auth/password-reset-requests", "{\"email\":\"" + TARGET_EMAIL + "\"}")
					.andExpect(status().isAccepted());
			assertThat(links(targetId)).extracting(row -> row.get("purpose")).containsExactly("RESET", "RESEND", "RESET");
		}

		@Test
		@DisplayName("Slack のユーザーが見つからない（USER_NOT_FOUND）：200・dmSent は false。作ったリンクは取り消さない。ログに WARN")
		void userNotFound(CapturedOutput output) throws Exception {
			expectLinkKeptWithoutDm(SlackSendResult.USER_NOT_FOUND, output);
		}

		@Test
		@DisplayName("そのほかの失敗（FAILED）：200・dmSent は false。作ったリンクは取り消さない。ログに WARN")
		void failed(CapturedOutput output) throws Exception {
			expectLinkKeptWithoutDm(SlackSendResult.FAILED, output);
		}
	}

	// ---------------------------------------------------------------- 有効期限の設定値

	@Nested
	@SpringBootTest(properties = "app.password-link.reset-validity=45m")
	@AutoConfigureMockMvc
	@Transactional
	@DisplayName("再設定の有効期限の設定（app.password-link.reset-validity）を45分にしたとき")
	class ValiditySetting {

		@Test
		@DisplayName("作るリンクの期限も、DM の文も45分になる（ロックや登録の期限は使わない）")
		void followsResetValidity() throws Exception {
			send(targetId).andExpect(status().isOk());

			Map<String, Object> row = links(targetId).get(0);
			assertThat((LocalDateTime) row.get("expires_at")).isEqualTo(((LocalDateTime) row.get("created_at")).plusMinutes(45));
			assertThat(slack.findAll().get(0).getBody()).contains("（有効期限：45分）");
		}
	}

	// ---------------------------------------------------------------- 道具

	static String url(Object id) {
		return "/api/users/" + id + "/password-link";
	}

	ResultActions send(Object targetUserId) throws Exception {
		return send(operatorId, targetUserId);
	}

	ResultActions send(long loginUserId, Object targetUserId) throws Exception {
		return mockMvc.perform(post(url(targetUserId)).with(login(loginUserId)).with(CsrfTestHelper.csrfToken(mockMvc)));
	}

	ResultActions postJson(String url, String json) throws Exception {
		return mockMvc.perform(post(url).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	RequestPostProcessor login(long userId) {
		return authentication(new UsernamePasswordAuthenticationToken(new LoginUser(userId, LocalDateTime.now()), null,
				List.of()));
	}

	void expectError(ResultActions actions, int code, String message) throws Exception {
		actions.andExpect(status().is(code))
				.andExpect(jsonPath("$.status").value(code))
				.andExpect(jsonPath("$.message").value(message))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	void assertNothingSent() {
		assertThat(links(targetId)).isEmpty();
		assertThat(slack.findAll()).isEmpty();
	}

	static String token(SentSlackMessage message) {
		String line = message.getBody().lines().filter(l -> l.startsWith(LINK_PREFIX)).findFirst().orElseThrow();
		return line.substring(LINK_PREFIX.length());
	}

	/** 権限を作り、権限項目を入れて、ID を返す */
	long role(String name, String... permissionCodes) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())", name);
		long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
		for (String code : permissionCodes) {
			jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", id, code);
		}
		return id;
	}

	long user(String userCode, String name, String email, long roleId, String passwordHash) {
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, ?, NOW(), NOW())", userCode, name, email, passwordHash, roleId);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** まだ無効にしていないリンクを1行入れる（usedAt が null なら、まだ使っていない） */
	long link(long userId, String purpose, String mark, String usedAt) {
		jdbc.update("INSERT INTO password_tokens (user_id, token_hash, purpose, expires_at, used_at, created_at)"
				+ " VALUES (?, ?, ?, '2030-01-01 00:00:00', ?, '2026-11-08 09:00:00')",
				userId, (mark + "-" + userId + "-" + "0".repeat(64)).substring(0, 64), purpose, usedAt);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	List<Map<String, Object>> links(long userId) {
		return jdbc.queryForList("SELECT * FROM password_tokens WHERE user_id = ? ORDER BY id", userId);
	}

	int activeLinks(long userId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND used_at IS NULL AND revoked_at IS NULL",
				Integer.class, userId);
	}

	Object revokedAt(long linkId) {
		return jdbc.queryForObject("SELECT revoked_at FROM password_tokens WHERE id = ?", Object.class, linkId);
	}

	/** ユーザの中身を1つの文字にまとめる（users を書き換えないかを確かめるため） */
	String users() {
		return jdbc.queryForList("SELECT * FROM users ORDER BY id").toString();
	}

	int count(String table) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
	}
}

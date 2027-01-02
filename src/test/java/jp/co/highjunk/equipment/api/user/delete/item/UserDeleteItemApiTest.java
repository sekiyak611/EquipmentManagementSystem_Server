package jp.co.highjunk.equipment.api.user.delete.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * G-05 ユーザを削除する（詳細設計 user/G-05_ユーザを削除する.md。ZPOP-275）のテスト。
 * 期待する文・状態コードは、詳細設計の3章・9章のとおりに、このテストに書く（コードの定数は使わない）。
 * 書き込みは、テストが終わるたびに元に戻す（@Transactional）。日時は UserDeleteItemClockTest、
 * 同時に動かしたときと途中の失敗は UserDeleteItemLockTest。
 * 最初のデータで「権限を管理する」を持つ人は、総務の権限の2人（最初の総務の担当者と soumu@example.com）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("G-05 ユーザを削除する")
class UserDeleteItemApiTest {

	static final String SUCCESS = "処理が正常に完了しました。";

	static final String SELF = "自分自身は削除できません";

	static final String HAS_LOAN = "借りている備品があるため削除できません。先に返却を登録してください";

	static final String NO_MANAGER = "権限を管理できる人がいなくなるため削除できません";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String BAD_INPUT = "入力内容に誤りがあります。";

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_LOGGED_IN = "ログインしてください。";

	static final String SERVER_ERROR = "問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。";

	static final String TARGET_EMAIL = "g05-target@example.com";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Clock clock;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	@MockitoSpyBean
	UserCriteria userCriteria;

	/** 操作する人（USER_DELETE だけを持つ）と、削除される人（一般社員） */
	long operatorId;

	long targetId;

	int equipmentNo;

	@BeforeEach
	void setUp() {
		equipmentNo = 0;
		operatorId = user("G05-Op", "operator@example.com", role("削除だけ", "USER_DELETE"));
		targetId = user("G05Target", TARGET_EMAIL, 2);
	}

	// ---------------------------------------------------------------- ① 成功

	@Test
	@DisplayName("成功：200「処理が正常に完了しました。」で、data と errors は null（3.1）。USER_DELETE だけを持つ人が削除できる")
	void success() throws Exception {
		send(targetId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value(SUCCESS))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("論理削除：行は残り、deleted_at と updated_at に同じ日時、updated_by に削除した人、version は1増える。ほかの列と、ほかのユーザは変わらない")
	void rows() throws Exception {
		jdbc.update("UPDATE users SET password_hash = 'hash', created_by = ?, version = 5, failed_login_count = 2 WHERE id = ?",
				targetId, targetId);
		Map<String, Object> before = userRow(targetId);
		List<Map<String, Object>> others = otherUsers(targetId);
		LocalDateTime start = LocalDateTime.now(clock).minusMinutes(1);

		send(targetId).andExpect(status().isOk());

		Map<String, Object> row = userRow(targetId);
		assertThat((LocalDateTime) row.get("deleted_at")).isBetween(start, LocalDateTime.now(clock).plusMinutes(1));
		assertThat(row.get("updated_at")).isEqualTo(row.get("deleted_at"));
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(operatorId);
		assertThat(row.get("version")).isEqualTo(6);
		for (String column : List.of("user_code", "name", "email", "password_hash", "role_id", "failed_login_count",
				"locked_at", "session_valid_after", "created_at", "created_by")) {
			assertThat(row.get(column)).as(column).isEqualTo(before.get(column));
		}
		assertThat(otherUsers(targetId)).isEqualTo(others);
	}

	@Test
	@DisplayName("「ログインしたまま」の行：その人の行はすべて消える。ほかの人の行は残る（4章の8）")
	void persistentLogins() throws Exception {
		remember(TARGET_EMAIL, "g05-a");
		remember(TARGET_EMAIL, "g05-b");
		remember("operator@example.com", "g05-c");

		send(targetId).andExpect(status().isOk());

		assertThat(series()).containsExactly("g05-c");
	}

	@Test
	@DisplayName("使っていないパスワード設定用のリンクは、書き換えない（12章の No.6）")
	void passwordTokensUnchanged() throws Exception {
		jdbc.update("INSERT INTO password_tokens (user_id, token_hash, purpose, expires_at, created_at) "
				+ "VALUES (?, REPEAT('a', 64), 'RESET', '2030-01-01 00:00:00', '2026-11-10 10:00:00')", targetId);
		Map<String, Object> before = jdbc.queryForMap("SELECT * FROM password_tokens WHERE user_id = ?", targetId);

		send(targetId).andExpect(status().isOk());

		assertThat(jdbc.queryForMap("SELECT * FROM password_tokens WHERE user_id = ?", targetId)).isEqualTo(before);
	}

	@Test
	@DisplayName("返した貸出と、取り消した貸出（返却日が空）だけの人は、削除できる。貸出履歴は変わらない（借りている備品＝返却日が空で、取り消されていない）")
	void returnedAndCancelledLoans() throws Exception {
		loan(targetId, "2026-11-02", null);
		loan(targetId, null, "2026-11-03 10:00:00");
		List<Map<String, Object>> before = loans(targetId);

		send(targetId).andExpect(status().isOk());

		assertDeleted(targetId);
		assertThat(loans(targetId)).isEqualTo(before);
	}

	@Test
	@DisplayName("ほかの人が借りている備品があっても、削除できる")
	void otherUsersLoan() throws Exception {
		loan(operatorId, null, null);

		send(targetId).andExpect(status().isOk());

		assertDeleted(targetId);
	}

	@Test
	@DisplayName("ロックされている人と、パスワードをまだ決めていない人も、削除できる")
	void lockedUser() throws Exception {
		jdbc.update("UPDATE users SET password_hash = NULL, locked_at = '2026-11-08 09:00:00', failed_login_count = 5 WHERE id = ?",
				targetId);

		send(targetId).andExpect(status().isOk());

		assertDeleted(targetId);
	}

	// ---------------------------------------------------------------- 決まり（5章・6章）

	@Nested
	@DisplayName("自分自身・借りている備品（400）")
	class SelfAndLoan {

		@Test
		@DisplayName("自分自身：400「自分自身は削除できません」（E00063）。errors は null で、何も変わらない")
		void self() throws Exception {
			remember("operator@example.com", "g05-self");

			assertRefused(operatorId, SELF);

			assertThat(series()).containsExactly("g05-self");
		}

		@Test
		@DisplayName("借りている備品がある：400（E00062）。ユーザも「ログインしたまま」の行も変わらない")
		void lent() throws Exception {
			loan(targetId, null, null);
			remember(TARGET_EMAIL, "g05-lent");

			assertRefused(targetId, HAS_LOAN);

			assertThat(series()).containsExactly("g05-lent");
		}

		@Test
		@DisplayName("返した貸出があっても、借りている備品が1つあれば、削除できない")
		void lentAndReturned() throws Exception {
			loan(targetId, "2026-11-02", null);
			loan(targetId, null, null);

			assertRefused(targetId, HAS_LOAN);
		}
	}

	@Nested
	@DisplayName("権限を管理できる人が残るか（機能一覧 8章の4）")
	class Managers {

		long managerRole;

		@BeforeEach
		void onlyTargetManages() {
			// 最初のデータの総務の2人を一般社員にして、「権限を管理する」を持つ人を、このテストで決める
			jdbc.update("UPDATE users SET role_id = 2 WHERE role_id = 1");
			managerRole = role("管理できる", "PERMISSION_MANAGE");
			jdbc.update("UPDATE users SET role_id = ? WHERE id = ?", managerRole, targetId);
		}

		@Test
		@DisplayName("最後の1人：400「権限を管理できる人がいなくなるため削除できません」（E00064）。何も変わらない")
		void last() throws Exception {
			assertRefused(targetId, NO_MANAGER);
		}

		@Test
		@DisplayName("もう1人いれば、削除できる")
		void another() throws Exception {
			user("G05-M2", "manager2@example.com", managerRole);

			send(targetId).andExpect(status().isOk());

			assertDeleted(targetId);
		}

		@Test
		@DisplayName("もう1人が別の権限（総務）でも、数える")
		void anotherRole() throws Exception {
			user("G05-M2", "manager2@example.com", 1);

			send(targetId).andExpect(status().isOk());
		}

		@Test
		@DisplayName("ロックされている人・パスワードをまだ決めていない人も、数える")
		void lockedManager() throws Exception {
			long id = user("G05-M2", "manager2@example.com", managerRole);
			jdbc.update("UPDATE users SET password_hash = NULL, locked_at = '2026-11-08 09:00:00' WHERE id = ?", id);

			send(targetId).andExpect(status().isOk());
		}

		@Test
		@DisplayName("削除済みの人は、数えない")
		void deletedManager() throws Exception {
			long id = user("G05-M2", "manager2@example.com", managerRole);
			jdbc.update("UPDATE users SET deleted_at = '2026-11-08 09:00:00' WHERE id = ?", id);

			assertRefused(targetId, NO_MANAGER);
		}

		@Test
		@DisplayName("「権限を管理する」を持つ権限でも、使っている人がいなければ、数えない")
		void emptyRole() throws Exception {
			role("人のいない管理", "PERMISSION_MANAGE");

			assertRefused(targetId, NO_MANAGER);
		}

		@Test
		@DisplayName("管理できる人が1人だけでも、管理できない人は削除できる")
		void nonManager() throws Exception {
			long id = user("G05-General", "general@example.com", 2);

			send(id).andExpect(status().isOk());

			assertDeleted(id);
		}

		@Test
		@DisplayName("2人のうち1人を削除したあと、残りの1人は削除できない")
		void oneByOne() throws Exception {
			long second = user("G05-M2", "manager2@example.com", managerRole);
			send(targetId).andExpect(status().isOk());

			assertRefused(second, NO_MANAGER);
		}

		@Test
		@DisplayName("理由が重なるとき：借りている備品 → 権限を管理できる人、の順で、最初の1つの文だけ（12章の No.2）")
		void loanBeforeManager() throws Exception {
			loan(targetId, null, null);

			assertRefused(targetId, HAS_LOAN);
		}

		@Test
		@DisplayName("理由が重なるとき：自分自身が、最初（借りている備品があり、最後の1人でも）")
		void selfFirst() throws Exception {
			jdbc.update("UPDATE users SET role_id = 2 WHERE id = ?", targetId);
			jdbc.update("UPDATE users SET role_id = ? WHERE id = ?", role("削除と管理", "USER_DELETE", "PERMISSION_MANAGE"),
					operatorId);
			loan(operatorId, null, null);

			assertRefused(operatorId, SELF);
		}
	}

	// ---------------------------------------------------------------- 404・400（パス）

	@ParameterizedTest
	@ValueSource(longs = { 999999999L, 0L, -1L })
	@DisplayName("ないユーザ：404「対象が見つかりません。」（9章の No.6）")
	void notFound(long id) throws Exception {
		send(id)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("削除済みのユーザ：借りている備品があっても 404（あるかを先に確かめる）。行は変わらない")
	void alreadyDeleted() throws Exception {
		jdbc.update("UPDATE users SET deleted_at = '2026-11-08 09:00:00', version = 3 WHERE id = ?", targetId);
		loan(targetId, null, null);
		remember(TARGET_EMAIL, "g05-gone");
		Map<String, Object> before = userRow(targetId);

		send(targetId)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertThat(userRow(targetId)).isEqualTo(before);
		assertThat(series()).containsExactly("g05-gone");
	}

	@Test
	@DisplayName("書き換えが0件なら 404（行を押さえているので起きないが、念のための扱い。7章の No.11）")
	void updatedNothing() throws Exception {
		doReturn(0).when(userCriteria).markDeleted(anyLong(), any(), anyInt(), any());

		send(targetId).andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value(NOT_FOUND));
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "99999999999999999999" })
	@DisplayName("パスの ID が数でない：400「入力内容に誤りがあります。」（9章の No.4）")
	void notNumber(String id) throws Exception {
		mockMvc.perform(delete("/api/users/{id}", id).with(login(operatorId)).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(BAD_INPUT))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------------------------------------------------------------- 401・403

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。何も変わらない")
	void notLoggedIn() throws Exception {
		mockMvc.perform(delete("/api/users/{id}", targetId).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value(NOT_LOGGED_IN))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertNotDeleted(targetId);
	}

	@Test
	@DisplayName("USER_DELETE がない（ほかのユーザの権限と PERMISSION_MANAGE を持っていても）：403。何も変わらない")
	void forbidden() throws Exception {
		jdbc.update("UPDATE users SET role_id = ? WHERE id = ?",
				role("削除以外", "USER_VIEW", "USER_CREATE", "USER_UPDATE", "PERMISSION_MANAGE"), operatorId);

		send(targetId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertNotDeleted(targetId);
	}

	@Test
	@DisplayName("USER_DELETE がなければ、ないユーザを指しても 403（あるかどうかを教えない）")
	void forbiddenBeforeNotFound() throws Exception {
		jdbc.update("UPDATE users SET role_id = 2 WHERE id = ?", operatorId);

		send(999999999L).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。何も変わらない")
	void noCsrf() throws Exception {
		mockMvc.perform(delete("/api/users/{id}", targetId).with(login(operatorId)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertNotDeleted(targetId);
	}

	// ---------------------------------------------------------------- 削除のあと（5章の No.5・7、4章の末尾）

	@Test
	@DisplayName("削除したユーザは、ログインできない。ログインしていた状態は、次の操作で切れる")
	void cannotUseAfterDelete() throws Exception {
		// 開発用のユーザと同じパスワード（devpass-1234）にする
		jdbc.update("UPDATE users u JOIN users s ON s.email = 'ippan@example.com' SET u.password_hash = s.password_hash "
				+ "WHERE u.id = ?", targetId);
		MockHttpSession session = (MockHttpSession) login(TARGET_EMAIL, "devpass-1234")
				.andExpect(status().isOk()).andReturn().getRequest().getSession(false);
		mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk());

		send(targetId).andExpect(status().isOk());

		mockMvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
		login(TARGET_EMAIL, "devpass-1234").andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("削除したユーザのユーザIDとメールアドレスは、G-03 でまた登録できる")
	void reuseUserCodeAndEmail() throws Exception {
		send(targetId).andExpect(status().isOk());
		long creatorId = user("G05Creator", "creator@example.com", role("登録できる", "USER_CREATE", "PERMISSION_MANAGE"));

		mockMvc.perform(post("/api/users").with(login(creatorId)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"userCode\":\"G05Target\",\"name\":\"山田 花子\",\"email\":\"" + TARGET_EMAIL
						+ "\",\"roleId\":2}"))
				.andExpect(status().isCreated());

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ? AND deleted_at IS NULL", Integer.class,
				TARGET_EMAIL)).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ログ・500

	@Test
	@DisplayName("ログ：「ユーザを削除しました（id）」を INFO で残す。氏名・メールアドレス・ユーザIDは出さない（4章の9）")
	void logged(CapturedOutput output) throws Exception {
		send(targetId).andExpect(status().isOk());

		assertThat(output.getOut().lines().filter(line -> line.contains("ユーザを削除しました")))
				.singleElement().asString()
				.contains("INFO", "ユーザを削除しました（id=" + targetId + "）")
				.doesNotContain("山田", TARGET_EMAIL, "G05Target");
	}

	@Test
	@DisplayName("ログ：削除できなかったときは残さない")
	void notLogged(CapturedOutput output) throws Exception {
		send(operatorId).andExpect(status().isBadRequest());

		assertThat(output.getOut()).doesNotContain("ユーザを削除しました");
	}

	@Test
	@DisplayName("一般社員の権限がない（最初のデータが壊れている）：500。何も変わらない（4章の4）")
	void noDefaultRole() throws Exception {
		doReturn(null).when(roleCriteria).findDefault();

		send(targetId)
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.message").value(SERVER_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertNotDeleted(targetId);
	}

	// ---------------------------------------------------------------- 道具

	private ResultActions send(long id) throws Exception {
		return mockMvc.perform(delete("/api/users/{id}", id).with(login(operatorId))
				.with(CsrfTestHelper.csrfToken(mockMvc)));
	}

	/** 400 で、その文だけを返し、指した人の行が変わらないこと。 */
	private void assertRefused(long id, String message) throws Exception {
		Map<String, Object> before = userRow(id);

		send(id)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(message))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertThat(userRow(id)).isEqualTo(before);
	}

	private ResultActions login(String email, String password) throws Exception {
		return mockMvc.perform(post("/api/auth/login").with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
	}

	private RequestPostProcessor login(long userId) {
		LoginUser loginUser = new LoginUser(userId, LocalDateTime.now());
		return authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
	}

	private long role(String name, String... codes) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) "
				+ "VALUES (?, FALSE, '2026-11-10 10:00:00', '2026-11-10 10:00:00')", name);
		long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
		for (String code : codes) {
			jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", id, code);
		}
		return id;
	}

	private long user(String userCode, String email, long roleId) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) "
				+ "VALUES (?, '山田 太郎', ?, ?, '2026-11-10 10:00:00', '2026-11-10 10:00:00')", userCode, email, roleId);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** 備品を1つ足して、貸出履歴を1件足す（貸出日は 2026-11-01）。 */
	private void loan(long userId, String returnedOn, String deletedAt) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at) "
				+ "VALUES (?, 1, 'MANAGED', '2026-11-10 10:00:00', '2026-11-10 10:00:00')", "G05-" + (++equipmentNo));
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, deleted_at, created_at, updated_at) "
				+ "VALUES (LAST_INSERT_ID(), ?, '2026-11-01', ?, ?, '2026-11-10 10:00:00', '2026-11-10 10:00:00')", userId,
				returnedOn, deletedAt);
	}

	private void remember(String email, String series) {
		jdbc.update("INSERT INTO persistent_logins (username, series, token, last_used) VALUES (?, ?, 'token', NOW())",
				email, series);
	}

	/** このテストで足した「ログインしたまま」の行の番号 */
	private List<String> series() {
		return jdbc.queryForList("SELECT series FROM persistent_logins WHERE series LIKE 'g05-%' ORDER BY series",
				String.class);
	}

	private Map<String, Object> userRow(long id) {
		return jdbc.queryForMap("SELECT * FROM users WHERE id = ?", id);
	}

	private List<Map<String, Object>> otherUsers(long id) {
		return jdbc.queryForList("SELECT * FROM users WHERE id <> ? ORDER BY id", id);
	}

	private List<Map<String, Object>> loans(long userId) {
		return jdbc.queryForList("SELECT * FROM loans WHERE user_id = ? ORDER BY id", userId);
	}

	private void assertDeleted(long id) {
		assertThat(userRow(id).get("deleted_at")).isNotNull();
	}

	private void assertNotDeleted(long id) {
		Map<String, Object> row = userRow(id);
		assertThat(row.get("deleted_at")).isNull();
		assertThat(row.get("version")).isEqualTo(0);
	}
}

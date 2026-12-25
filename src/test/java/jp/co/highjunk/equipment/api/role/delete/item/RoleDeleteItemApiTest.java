package jp.co.highjunk.equipment.api.role.delete.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.RoleApiTestBase;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

/**
 * H-05 権限を消す（API設計 3.8、詳細設計 role/H-05_権限を消す.md）のテスト。
 * 権限・ユーザは、テストごとに入れて、終わったら元に戻す（@Transactional。テスト方針 4章）。
 * 最初のデータに、権限が2つ（総務＝18項目すべて、一般社員＝LOAN_SELF・CONFIRM_SELF）ある。
 * ログインに使う開発用のユーザ：soumu@example.com（総務）・ippan@example.com（一般社員）。
 * 期待する値は、実装ではなく、設計書（H-05 の2〜10章・12章、データ設計 2章・5.1〜5.4）から決めた。
 * 日時は RoleDeleteItemClockTest、分離レベル・行の押さえ方は RoleDeleteItemLockTest で確かめる。
 */
@DisplayName("H-05 権限を消す")
class RoleDeleteItemApiTest extends RoleApiTestBase {

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String SUCCESS = "処理が正常に完了しました。";

	static final String INVALID = "入力内容に誤りがあります。";

	static final String FORBIDDEN = "この操作を行う権限がありません。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String DEFAULT_ROLE = "一般社員の権限は削除できません";

	static final String SERVER_ERROR = "問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。";

	@Autowired
	Clock clock;

	// ---- 成功 ----

	@Test
	@DisplayName("成功：200「処理が正常に完了しました。」で、data と errors は null（3.1）")
	void deleted() throws Exception {
		long id = keiri();

		send(SOUMU, id)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value(SUCCESS))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("論理削除：行は残り、deleted_at と updated_at に同じ日時、updated_by に消した人、version は1増える。名前・作った日時・作った人は変わらない。role_permissions の行は残る。ほかの権限は変わらない")
	void rows() throws Exception {
		long id = keiri();
		// 作った人が空のままだと、消されても気づけないので、消す人とは別の人を入れておく
		jdbc.update("UPDATE roles SET created_by = ?, version = 5 WHERE id = ?", userId(IPPAN), id);
		Map<String, Object> before = roleRow(id);
		Map<String, Object> soumuBefore = roleRow(SOUMU_ROLE_ID);
		Map<String, Object> ippanBefore = roleRow(IPPAN_ROLE_ID);
		LocalDateTime start = LocalDateTime.now(clock).minusMinutes(1);

		send(SOUMU, id).andExpect(status().isOk());

		Map<String, Object> row = roleRow(id);
		assertThat((LocalDateTime) row.get("deleted_at")).isBetween(start, LocalDateTime.now(clock).plusMinutes(1));
		assertThat(row.get("updated_at")).isEqualTo(row.get("deleted_at"));
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(userId(SOUMU));
		assertThat(row.get("version")).isEqualTo(6);
		assertThat(row.get("name")).isEqualTo("経理");
		assertThat(row.get("is_default")).isEqualTo(false);
		assertThat(row.get("created_at")).isEqualTo(before.get("created_at"));
		assertThat(row.get("created_by")).isEqualTo(before.get("created_by"));
		assertThat(codes(id)).containsExactlyInAnyOrder("EQUIPMENT_VIEW", "LOAN_SELF");
		assertThat(roleRow(SOUMU_ROLE_ID)).isEqualTo(soumuBefore);
		assertThat(roleRow(IPPAN_ROLE_ID)).isEqualTo(ippanBefore);
		assertThat(countRoles()).isEqualTo(3);
	}

	@Test
	@DisplayName("権限項目が1つもない権限も消せる")
	void withoutPermissions() throws Exception {
		long id = insertRole("空の権限", null);

		send(SOUMU, id).andExpect(status().isOk());

		assertDeleted(id);
	}

	@Test
	@DisplayName("「権限を管理する」を持つ権限も、使っている人がいなければ消せる（5章 No.6）")
	void managerRoleWithoutUsers() throws Exception {
		long id = insertRole("予備の管理者", null);
		insertRolePermission(id, "PERMISSION_MANAGE");

		send(SOUMU, id).andExpect(status().isOk());

		assertDeleted(id);
	}

	@Test
	@DisplayName("使っていたのが削除済みのユーザだけなら消せる。そのユーザの権限は書き換えない（5章 No.1）")
	void onlyDeletedUsers() throws Exception {
		long id = keiri();
		insertUser("N00001", "gone1@example.com", id);
		insertUser("N00002", "gone2@example.com", id);
		jdbc.update("UPDATE users SET deleted_at = " + NOW + " WHERE role_id = ?", id);

		send(SOUMU, id).andExpect(status().isOk());

		assertDeleted(id);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role_id = ?", Long.class, id)).isEqualTo(2);
	}

	@Test
	@DisplayName("消したあとは、一覧に出ず、1件の取得・変更・もう一度の削除は 404。同じ名前の権限をまた作れる（5章 No.4・5）")
	void afterDelete() throws Exception {
		long id = keiri();

		send(SOUMU, id).andExpect(status().isOk());

		mockMvc.perform(get("/api/roles").with(login(SOUMU)))
				.andExpect(jsonPath("$.data", hasSize(2)))
				.andExpect(jsonPath("$.data[0].id").value(SOUMU_ROLE_ID))
				.andExpect(jsonPath("$.data[1].id").value(IPPAN_ROLE_ID));
		expectPlainError(mockMvc.perform(get("/api/roles/{id}", id).with(login(SOUMU))), 404, NOT_FOUND);
		expectPlainError(mockMvc.perform(put("/api/roles/{id}", id)
				.with(login(SOUMU))
				.with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"経理\",\"permissionCodes\":[\"LOAN_SELF\"],\"version\":1}")), 404, NOT_FOUND);
		expectPlainError(send(SOUMU, id), 404, NOT_FOUND);
		mockMvc.perform(post("/api/roles")
				.with(login(SOUMU))
				.with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"経理\",\"permissionCodes\":[\"LOAN_SELF\"]}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.name").value("経理"));
	}

	@Test
	@DisplayName("画面を開いたあとで、ほかの人が権限を変えていても、そのまま消す（version を受け取らない。12章の No.5）")
	void changedAfterScreenOpened() throws Exception {
		long id = keiri();
		jdbc.update("UPDATE roles SET name = '経理（変更後）', version = 1 WHERE id = ?", id);

		send(SOUMU, id).andExpect(status().isOk());

		assertDeleted(id);
		assertThat(roleRow(id).get("version")).isEqualTo(2);
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("ログに「権限を削除しました」を INFO で残す（id・名前。4章の8）。消せなかったときは残さない")
	void log(CapturedOutput output) throws Exception {
		long id = insertRole("経理ログ", null);
		send(SOUMU, IPPAN_ROLE_ID).andExpect(status().isBadRequest());

		send(SOUMU, id).andExpect(status().isOk());

		assertThat(output.getAll().lines().filter(line -> line.contains("権限を削除しました")))
				.singleElement()
				.asString()
				.contains("INFO", "id=" + id, "経理ログ");
	}

	// ---- 決まりに合わない ----

	@Test
	@DisplayName("使っている人が1人：400「この権限を使っている人がいるため削除できません（1人）」。errors は null。消さない")
	void usedByOne() throws Exception {
		long id = keiri();
		insertUser("N00001", "one@example.com", id);
		Map<String, Object> before = roleRow(id);

		expectPlainError(send(SOUMU, id), 400, inUse("1"));

		assertThat(roleRow(id)).isEqualTo(before);
		assertThat(codes(id)).containsExactlyInAnyOrder("EQUIPMENT_VIEW", "LOAN_SELF");
	}

	@Test
	@DisplayName("人数は、ロック中・パスワード未設定の人も数え、削除済みの人は数えない（5章 No.1）")
	void countsLockedAndNoPasswordUsers() throws Exception {
		long id = keiri();
		insertUser("N00001", "locked@example.com", id);
		insertUser("N00002", "nopassword@example.com", id);
		insertUser("N00003", "gone@example.com", id);
		// insertUser はパスワードを入れないので、ロック中の人には入れて、「未設定」の人と分ける
		jdbc.update("UPDATE users SET locked_at = " + NOW + ", password_hash = 'x' WHERE email = 'locked@example.com'");
		jdbc.update("UPDATE users SET deleted_at = " + NOW + " WHERE email = 'gone@example.com'");

		expectPlainError(send(SOUMU, id), 400, inUse("2"));

		assertThat(roleRow(id).get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("使っている人が1000人以上：人数を「1,000人」と区切って返す（12章の No.4）")
	void thousandUsers() throws Exception {
		long id = keiri();
		List<Object[]> users = java.util.stream.IntStream.rangeClosed(1, 1000)
				.mapToObj(i -> new Object[] { "M%05d".formatted(i), "many" + i + "@example.com", id })
				.toList();
		jdbc.batchUpdate("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) "
				+ "VALUES (?, '山田 太郎', ?, ?, " + NOW + ", " + NOW + ")", users);

		expectPlainError(send(SOUMU, id), 400, inUse("1,000"));
	}

	@Test
	@DisplayName("自分が使っている権限は、「権限を管理する」を持っていても消せない（使っている人がいる）")
	void ownRole() throws Exception {
		long id = insertRole("担当", null);
		insertRolePermission(id, "PERMISSION_MANAGE");
		insertUser("N00001", "manager@example.com", id);

		expectPlainError(send("manager@example.com", id), 400, inUse("1"));
	}

	@ParameterizedTest(name = "使っている人がいる={0}")
	@ValueSource(booleans = { true, false })
	@DisplayName("一般社員の権限：使っている人がいてもいなくても、400「一般社員の権限は削除できません」。消さない（5章 No.2・12章の No.1）")
	void defaultRole(boolean used) throws Exception {
		if (!used) {
			jdbc.update("UPDATE users SET deleted_at = " + NOW + " WHERE role_id = ?", IPPAN_ROLE_ID);
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role_id = ? AND deleted_at IS NULL", Long.class,
				IPPAN_ROLE_ID) > 0).isEqualTo(used);
		Map<String, Object> before = roleRow(IPPAN_ROLE_ID);

		expectPlainError(send(SOUMU, IPPAN_ROLE_ID), 400, DEFAULT_ROLE);

		assertThat(roleRow(IPPAN_ROLE_ID)).isEqualTo(before);
	}

	@Test
	@DisplayName("一般社員の権限かどうかは、名前ではなく is_default で決める：名前を変えても消せない")
	void renamedDefaultRole() throws Exception {
		jdbc.update("UPDATE roles SET name = '社員' WHERE id = ?", IPPAN_ROLE_ID);

		expectPlainError(send(SOUMU, IPPAN_ROLE_ID), 400, DEFAULT_ROLE);
	}

	// ---- 対象がない・ID の形 ----

	@ParameterizedTest(name = "id={0}")
	@ValueSource(longs = { 999_999_999L, 0L, -1L })
	@DisplayName("ない権限のID：404「対象が見つかりません。」")
	void missing(long id) throws Exception {
		expectPlainError(send(SOUMU, id), 404, NOT_FOUND);
		assertThat(countRoles()).isEqualTo(2);
	}

	@Test
	@DisplayName("削除済みの権限：使っている人が残っていても 404。書き換えない（5章 No.4）")
	void alreadyDeleted() throws Exception {
		long id = insertRole("削除済み", NOW);
		insertUser("N00001", "left@example.com", id);
		Map<String, Object> before = roleRow(id);

		expectPlainError(send(SOUMU, id), 404, NOT_FOUND);

		assertThat(roleRow(id)).isEqualTo(before);
	}

	@ParameterizedTest(name = "id={0}")
	@ValueSource(strings = { "abc", "1.5", "99999999999999999999" })
	@DisplayName("パスの権限のIDが数でない：400「入力内容に誤りがあります。」（errors は null。9章の No.3）")
	void idNotNumber(String id) throws Exception {
		expectPlainError(mockMvc.perform(delete("/api/roles/" + id)
				.with(login(SOUMU))
				.with(CsrfTestHelper.csrfToken(mockMvc))), 400, INVALID);
	}

	// ---- 一般社員の権限がない ----

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "UPDATE roles SET deleted_at = '2026-11-10 10:00:00' WHERE id = 2",
			"UPDATE roles SET is_default = FALSE WHERE id = 2" })
	@DisplayName("一般社員の権限がない（最初のデータが壊れている）：500。消さない（4章の4）")
	void defaultRoleMissing(String breakData) throws Exception {
		long id = keiri();
		jdbc.update(breakData);

		expectPlainError(send(SOUMU, id), 500, SERVER_ERROR);

		assertThat(roleRow(id).get("deleted_at")).isNull();
	}

	// ---- ログイン・権限 ----

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。消さない")
	void notLoggedIn() throws Exception {
		long id = keiri();

		expectPlainError(mockMvc.perform(delete("/api/roles/{id}", id).with(CsrfTestHelper.csrfToken(mockMvc))), 401,
				"ログインしてください。");

		assertThat(roleRow(id).get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。消さない")
	void noCsrfToken() throws Exception {
		long id = keiri();

		expectPlainError(mockMvc.perform(delete("/api/roles/{id}", id).with(login(SOUMU))), 403, FORBIDDEN);

		assertThat(roleRow(id).get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("一般社員（PERMISSION_MANAGE がない）：403「この操作を行う権限がありません。」。消さない")
	void forbidden() throws Exception {
		long id = keiri();

		expectPlainError(send(IPPAN, id), 403, FORBIDDEN);

		assertThat(roleRow(id).get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("PERMISSION_MANAGE 以外の17個を全部持っていても 403")
	void forbiddenWithAllOthers() throws Exception {
		long id = keiri();
		long almost = insertRole("ほぼ全部", null);
		for (String code : Arrays.copyOf(ALL_CODES, ALL_CODES.length - 1)) {
			insertRolePermission(almost, code);
		}
		insertUser("N00001", "almost@example.com", almost);

		expectPlainError(send("almost@example.com", id), 403, FORBIDDEN);

		assertThat(roleRow(id).get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("権限項目がない人には、ない権限のID・一般社員の権限でも 403 だけを返す（権限の確かめが先。4章の2）")
	void forbiddenBeforeDatabaseChecks() throws Exception {
		expectPlainError(send(IPPAN, 999_999_999L), 403, FORBIDDEN);
		expectPlainError(send(IPPAN, IPPAN_ROLE_ID), 403, FORBIDDEN);
	}

	/** 返す値からは分からないこと。呼び出しを見るので、本物をそのまま使う偽物（spy）を置く。 */
	@Nested
	@DisplayName("呼び出しを見て確かめること")
	class Calls extends RoleApiTestBase {

		@MockitoSpyBean
		RoleCriteria roleCriteria;

		@MockitoSpyBean
		UserCriteria userCriteria;

		@Test
		@DisplayName("一般社員の権限なら、使っている人を数えない（2.5 の順番：前の段で守れなければ、後ろは確かめない）")
		void defaultRoleStopsBeforeCounting() throws Exception {
			expectPlainError(RoleDeleteItemApiTest.this.send(SOUMU, IPPAN_ROLE_ID), 400, DEFAULT_ROLE);

			verify(userCriteria, never()).countByRoleId(IPPAN_ROLE_ID);
		}

		@Test
		@DisplayName("消す書き換えが0件だったら、404「対象が見つかりません。」（起きないはずなので、偽物で0件にする。7章の No.8）")
		void notFound() throws Exception {
			long id = insertRole("経理", null);
			doReturn(0).when(roleCriteria).markDeleted(anyLong(), any(), anyInt(), any());

			expectPlainError(RoleDeleteItemApiTest.this.send(SOUMU, id), 404, NOT_FOUND);
		}
	}

	// ---- 道具 ----

	private ResultActions send(String email, long id) throws Exception {
		return mockMvc.perform(delete("/api/roles/{id}", id)
				.with(login(email))
				.with(CsrfTestHelper.csrfToken(mockMvc)));
	}

	/** 消す対象の権限「経理」（EQUIPMENT_VIEW・LOAN_SELF。version 0）を入れる。 */
	private long keiri() {
		long id = insertRole("経理", null);
		insertRolePermission(id, "EQUIPMENT_VIEW");
		insertRolePermission(id, "LOAN_SELF");
		return id;
	}

	/** 画面設計 20章の文（人数を入れる）。 */
	private static String inUse(String count) {
		return "この権限を使っている人がいるため削除できません（" + count + "人）";
	}

	private void assertDeleted(long id) {
		assertThat(roleRow(id).get("deleted_at")).isNotNull();
	}

	private Map<String, Object> roleRow(long id) {
		return jdbc.queryForMap("SELECT * FROM roles WHERE id = ?", id);
	}

	private List<String> codes(long roleId) {
		return jdbc.queryForList("SELECT permission_code FROM role_permissions WHERE role_id = ?", String.class, roleId);
	}

	private long countRoles() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM roles", Long.class);
	}

	/** 入力欄のエラーのない失敗：status と message だけで、data と errors は null。 */
	private static void expectPlainError(ResultActions result, int code, String message) throws Exception {
		result.andExpect(status().is(code))
				.andExpect(jsonPath("$.status").value(code))
				.andExpect(jsonPath("$.message").value(message))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}
}

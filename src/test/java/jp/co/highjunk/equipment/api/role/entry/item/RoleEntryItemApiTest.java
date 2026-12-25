package jp.co.highjunk.equipment.api.role.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.RoleApiTestBase;

/**
 * H-03 権限を作る（API設計 3.8、詳細設計 role/H-03_権限を作る.md）のテスト。
 * 権限・ユーザは、テストごとに入れて、終わったら元に戻す（@Transactional。テスト方針 4章）。
 * 最初のデータに、権限が2つ（総務＝18項目すべて、一般社員＝LOAN_SELF・CONFIRM_SELF）ある。
 * ログインに使う開発用のユーザ：soumu@example.com（総務）・ippan@example.com（一般社員）。
 * 期待する値は、実装ではなく、設計書（H-03 の2・3・4・5・6・9・10・12章、データ設計 2章・5.2〜5.4）から決めた。
 */
@DisplayName("H-03 権限を作る")
class RoleEntryItemApiTest extends RoleApiTestBase {

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String SUCCESS = "処理が正常に完了しました。";

	static final String INVALID = "入力内容に誤りがあります。";

	static final String FORBIDDEN = "この操作を行う権限がありません。";

	static final String NAME_REQUIRED = "権限の名前を入力してください";

	static final String NAME_TOO_LONG = "権限の名前は30文字以内で入力してください";

	static final String CODES_REQUIRED = "権限項目を1つ以上選んでください";

	static final String NAME_DUPLICATED = "この名前はすでに使われています";

	@Autowired
	Clock clock;

	// ---- 成功 ----

	@Test
	@DisplayName("成功：201。作った権限を、id・name・permissions・userCount（0）で返す。権限項目は並び順（sort_order）")
	void created() throws Exception {
		ResultActions result = send(SOUMU, body("経理", "LOAN_HISTORY_VIEW", "EQUIPMENT_VIEW"));

		result.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value(201))
				.andExpect(jsonPath("$.message").value(SUCCESS))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.length()").value(4))
				.andExpect(jsonPath("$.data.id").value(roleId("経理")))
				.andExpect(jsonPath("$.data.name").value("経理"))
				.andExpect(jsonPath("$.data.userCount").value(0))
				.andExpect(jsonPath("$.data.permissions[*].code").value(contains("EQUIPMENT_VIEW", "LOAN_HISTORY_VIEW")))
				.andExpect(jsonPath("$.data.permissions[*].name").value(contains("備品一覧を見る", "貸出履歴を見る")))
				.andExpect(jsonPath("$.data.permissions[0].length()").value(2));
	}

	@Test
	@DisplayName("成功：roles に1行（既定の権限でない・version 0・削除されていない・作った人と変えた人はログインしている人・日時は今）と、role_permissions が足される")
	void rows() throws Exception {
		LocalDateTime before = LocalDateTime.now(clock).minusMinutes(1);

		send(SOUMU, body("経理", "EQUIPMENT_VIEW", "LOAN_HISTORY_VIEW")).andExpect(status().isCreated());

		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM roles WHERE name = '経理'");
		assertThat(row.get("is_default")).isEqualTo(false);
		assertThat(row.get("version")).isEqualTo(0);
		assertThat(row.get("deleted_at")).isNull();
		assertThat(((Number) row.get("created_by")).longValue()).isEqualTo(userId(SOUMU));
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(userId(SOUMU));
		assertThat((LocalDateTime) row.get("created_at")).isBetween(before, LocalDateTime.now(clock).plusMinutes(1));
		assertThat(row.get("updated_at")).isEqualTo(row.get("created_at"));
		assertThat(codes("経理")).containsExactlyInAnyOrder("EQUIPMENT_VIEW", "LOAN_HISTORY_VIEW");
		assertThat(countRoles()).isEqualTo(3);
	}

	@Test
	@DisplayName("成功：18個すべてを逆の順で送っても、18個を並び順で返し、18行を足す")
	void allPermissions() throws Exception {
		List<String> reversed = new ArrayList<>(Arrays.asList(ALL_CODES));
		Collections.reverse(reversed);

		send(SOUMU, body("全部", reversed.toArray(String[]::new)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.permissions[*].code").value(contains(ALL_CODES)));

		assertThat(codes("全部")).containsExactlyInAnyOrder(ALL_CODES);
	}

	@Test
	@DisplayName("同じ権限項目が重なって送られたら、1つにまとめる")
	void duplicatedCodes() throws Exception {
		send(SOUMU, body("経理", "EQUIPMENT_VIEW", "EQUIPMENT_VIEW", "LOAN_SELF", "EQUIPMENT_VIEW"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.permissions[*].code").value(contains("EQUIPMENT_VIEW", "LOAN_SELF")));

		assertThat(codes("経理")).containsExactlyInAnyOrder("EQUIPMENT_VIEW", "LOAN_SELF");
	}

	@Test
	@DisplayName("名前は、前後の空白（半角・全角・改行）を取り除いて、保存して返す。途中の空白は残す")
	void nameStripped() throws Exception {
		send(SOUMU, body("　 経理　担当 \\n", "LOAN_SELF"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.name").value("経理　担当"));

		assertThat(roleId("経理　担当")).isPositive();
	}

	@Test
	@DisplayName("権限を管理できる人は、自分が持っていない権限項目を含む権限も作れる（12章の No.12）")
	void permissionsTheCreatorDoesNotHave() throws Exception {
		userWith("N00001", "manager@example.com", "PERMISSION_MANAGE");

		send("manager@example.com", body("削除係", "EQUIPMENT_DELETE"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.permissions[*].code").value(contains("EQUIPMENT_DELETE")));
	}

	@Test
	@DisplayName("isDefault・id を送っても使わない。画面から作った権限は、既定の権限にならない（5章 No.6）")
	void unknownFieldsIgnored() throws Exception {
		send(SOUMU, "{\"name\":\"経理\",\"permissionCodes\":[\"LOAN_SELF\"],\"isDefault\":true,\"id\":1}")
				.andExpect(status().isCreated());

		assertThat(roleId("経理")).isNotEqualTo(1L);
		assertThat(jdbc.queryForObject("SELECT is_default FROM roles WHERE name = '経理'", Boolean.class)).isFalse();
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("ログに「権限を追加しました」を INFO で残す（id・名前・権限項目のコード。4章の11）")
	void log(CapturedOutput output) throws Exception {
		send(SOUMU, body("経理ログ", "LOAN_SELF")).andExpect(status().isCreated());

		assertThat(output.getAll().lines().filter(line -> line.contains("権限を追加しました")))
				.singleElement()
				.asString()
				.contains("INFO", "id=" + roleId("経理ログ"), "経理ログ", "LOAN_SELF");
	}

	// ---- 名前の形式 ----

	@ParameterizedTest(name = "name が [{0}]")
	@ValueSource(strings = { "null", "\"\"", "\"   \"", "\"　　\"" })
	@DisplayName("名前がない（null・空・半角や全角の空白だけ）：400「権限の名前を入力してください」。足さない")
	void nameRequired(String json) throws Exception {
		expectFieldError(send(SOUMU, "{\"name\":" + json + ",\"permissionCodes\":[\"LOAN_SELF\"]}"), "name",
				NAME_REQUIRED);
	}

	@Test
	@DisplayName("name の項目がない：400「権限の名前を入力してください」")
	void nameMissing() throws Exception {
		expectFieldError(send(SOUMU, "{\"permissionCodes\":[\"LOAN_SELF\"]}"), "name", NAME_REQUIRED);
	}

	@Test
	@DisplayName("名前は1文字でも、ちょうど30文字でも作れる。前後の空白を除いて30文字なら作れる")
	void nameBoundaryOk() throws Exception {
		send(SOUMU, body("あ", "LOAN_SELF")).andExpect(status().isCreated());
		send(SOUMU, body("い".repeat(30), "LOAN_SELF")).andExpect(status().isCreated());
		send(SOUMU, body("　　" + "う".repeat(30) + "　　", "LOAN_SELF"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.name").value("う".repeat(30)));
	}

	@Test
	@DisplayName("名前が31文字：400「権限の名前は30文字以内で入力してください」。足さない")
	void nameTooLong() throws Exception {
		expectFieldError(send(SOUMU, body("あ".repeat(31), "LOAN_SELF")), "name", NAME_TOO_LONG);
	}

	@Test
	@DisplayName("2文字に数える文字（絵文字など）は、15個なら作れて、16個は400（12章の No.11）")
	void nameSurrogatePairs() throws Exception {
		send(SOUMU, body("\uD83D\uDE00".repeat(15), "LOAN_SELF")).andExpect(status().isCreated());

		send(SOUMU, body("\uD83D\uDE01".repeat(16), "LOAN_SELF"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[*].message").value(contains(NAME_TOO_LONG)));
		assertThat(countRoles()).isEqualTo(3);
	}

	// ---- 権限項目 ----

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "{\"name\":\"経理\"}", "{\"name\":\"経理\",\"permissionCodes\":null}",
			"{\"name\":\"経理\",\"permissionCodes\":[]}" })
	@DisplayName("権限項目がない（項目がない・null・空の配列）：400「権限項目を1つ以上選んでください」。足さない")
	void permissionCodesRequired(String json) throws Exception {
		expectFieldError(send(SOUMU, json), "permissionCodes", CODES_REQUIRED);
	}

	@Test
	@DisplayName("名前と権限項目の両方が誤り：2つの入力欄のエラーを返す")
	void bothInvalid() throws Exception {
		send(SOUMU, "{\"name\":\"\",\"permissionCodes\":[]}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[?(@.field == 'name')].message").value(contains(NAME_REQUIRED)))
				.andExpect(jsonPath("$.errors[?(@.field == 'permissionCodes')].message").value(contains(CODES_REQUIRED)));
	}

	@Test
	@DisplayName("形式の誤りがあるときは、名前の重なりは確かめない（6章）")
	void duplicateNotCheckedWhenFormInvalid() throws Exception {
		send(SOUMU, "{\"name\":\"総務\",\"permissionCodes\":[]}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[*].field").value(contains("permissionCodes")));
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "{\"name\":\"経理\",\"permissionCodes\":[\"NOPE\"]}",
			"{\"name\":\"経理\",\"permissionCodes\":[\"equipment_view\"]}",
			"{\"name\":\"経理\",\"permissionCodes\":[\"LOAN_SELF\",null]}",
			"{\"name\":\"経理\",\"permissionCodes\":[0]}",
			"{\"name\":\"経理\",\"permissionCodes\":\"LOAN_SELF\"}", "{\"name\":\"経理\",", "" })
	@DisplayName("決めていない権限項目・null の要素・数・配列でない値・壊れた JSON・本文なし：400（errors は null）。足さない")
	void unreadable(String json) throws Exception {
		send(SOUMU, json)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(countRoles()).isEqualTo(2);
	}

	// ---- 名前の重なり ----

	@ParameterizedTest(name = "name が [{0}]")
	@ValueSource(strings = { "総務", "一般社員", "　総務 " })
	@DisplayName("ほかの権限と同じ名前（前後の空白を除いて同じ）：400「この名前はすでに使われています」。足さない")
	void nameDuplicated(String name) throws Exception {
		expectFieldError(send(SOUMU, body(name, "LOAN_SELF")), "name", NAME_DUPLICATED);
	}

	@Test
	@DisplayName("大文字と小文字、ひらがなとカタカナは、別の名前として作れる")
	void caseAndKana() throws Exception {
		insertRole("Sales", null);
		insertRole("けいり", null);

		send(SOUMU, body("sales", "LOAN_SELF")).andExpect(status().isCreated());
		send(SOUMU, body("ケイリ", "LOAN_SELF")).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("削除済みの権限と同じ名前は使える（5章 No.3）")
	void deletedNameReused() throws Exception {
		long deleted = insertRole("経理", NOW);

		send(SOUMU, body("経理", "LOAN_SELF")).andExpect(status().isCreated());

		assertThat(jdbc.queryForObject("SELECT id FROM roles WHERE name = '経理' AND deleted_at IS NULL", Long.class))
				.isNotEqualTo(deleted);
	}

	// ---- ログイン・権限 ----

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。足さない")
	void notLoggedIn() throws Exception {
		mockMvc.perform(post("/api/roles").with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body("経理", "LOAN_SELF")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(countRoles()).isEqualTo(2);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。足さない")
	void noCsrfToken() throws Exception {
		mockMvc.perform(post("/api/roles").with(login(SOUMU))
				.contentType(MediaType.APPLICATION_JSON).content(body("経理", "LOAN_SELF")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(FORBIDDEN));
		assertThat(countRoles()).isEqualTo(2);
	}

	@Test
	@DisplayName("一般社員（PERMISSION_MANAGE がない）：403「この操作を行う権限がありません。」。足さない")
	void forbidden() throws Exception {
		expectForbidden(IPPAN);
	}

	@Test
	@DisplayName("PERMISSION_MANAGE 以外の17個を全部持っていても 403（見る権限だけでは作れない）")
	void forbiddenWithAllOthers() throws Exception {
		userWith("N00002", "almost@example.com", Arrays.copyOf(ALL_CODES, ALL_CODES.length - 1));

		expectForbidden("almost@example.com");
	}

	@Test
	@DisplayName("権限項目がない人が誤った値を送ると、403 より先に 400（12章の No.13）。足さない")
	void invalidValueWithoutPermission() throws Exception {
		send(IPPAN, "{\"name\":\"\",\"permissionCodes\":[\"LOAN_SELF\"]}").andExpect(status().isBadRequest());
		assertThat(countRoles()).isEqualTo(2);
	}

	@Test
	@DisplayName("権限項目がない人が、使われている名前を送っても 403（権限の確かめが、名前の重なりの確かめより先。4章）")
	void forbiddenBeforeDuplicateCheck() throws Exception {
		send(IPPAN, body("総務", "LOAN_SELF"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(FORBIDDEN))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(countRoles()).isEqualTo(2);
	}

	// ---- 道具 ----

	private ResultActions send(String email, String json) throws Exception {
		return mockMvc.perform(post("/api/roles")
				.with(login(email))
				.with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content(json));
	}

	/** 本文の JSON。name の中の「\\n」は、JSON の改行の書き方としてそのまま送る。 */
	private static String body(String name, String... codes) {
		String list = codes.length == 0 ? "" : "\"" + String.join("\",\"", codes) + "\"";
		return "{\"name\":\"" + name + "\",\"permissionCodes\":[" + list + "]}";
	}

	private void expectFieldError(ResultActions result, String field, String message) throws Exception {
		result.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value(field))
				.andExpect(jsonPath("$.errors[0].message").value(message));
		assertThat(countRoles()).isEqualTo(2);
	}

	private void expectForbidden(String email) throws Exception {
		send(email, body("経理", "LOAN_SELF"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(FORBIDDEN))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE name = '経理'", Long.class)).isZero();
	}

	/** 指定した権限項目だけを持つ権限と、その権限のユーザを入れる。 */
	private void userWith(String userCode, String email, String... codes) {
		long roleId = insertRole(email, null);
		for (String code : codes) {
			insertRolePermission(roleId, code);
		}
		insertUser(userCode, email, roleId);
	}

	private long roleId(String name) {
		return jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", Long.class, name);
	}

	private List<String> codes(String roleName) {
		return jdbc.queryForList("SELECT permission_code FROM role_permissions WHERE role_id = ?", String.class,
				roleId(roleName));
	}

	private long countRoles() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM roles", Long.class);
	}
}

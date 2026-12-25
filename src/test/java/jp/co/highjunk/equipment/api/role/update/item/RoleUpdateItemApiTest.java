package jp.co.highjunk.equipment.api.role.update.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.entity.RolePermission;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.RoleApiTestBase;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

/**
 * H-04 権限を変える（API設計 3.8、詳細設計 role/H-04_権限を変える.md）のテスト。
 * 権限・ユーザは、テストごとに入れて、終わったら元に戻す（@Transactional。テスト方針 4章）。
 * 最初のデータに、権限が2つ（総務＝18項目すべて、一般社員＝LOAN_SELF・CONFIRM_SELF）ある。
 * ログインに使う開発用のユーザ：soumu@example.com（総務）・ippan@example.com（一般社員）。
 * 期待する値は、実装ではなく、設計書（H-04 の2・3・4・5・6・9・10・12章、データ設計 2章・5.2〜5.4）から決めた。
 * 分離レベル（READ_COMMITTED）と順番の行は、ここでは確かめられないので、RoleUpdateItemLockTest で確かめる。
 */
@DisplayName("H-04 権限を変える")
class RoleUpdateItemApiTest extends RoleApiTestBase {

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String SUCCESS = "処理が正常に完了しました。";

	static final String INVALID = "入力内容に誤りがあります。";

	static final String FORBIDDEN = "この操作を行う権限がありません。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String CONFLICT = "ほかの人が先にこの権限を更新しました。画面を開き直して、最新の内容を確かめてください。";

	static final String LAST_MANAGER = "権限を管理できる人がいなくなるため保存できません";

	static final String SERVER_ERROR = "問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。";

	static final String NAME_REQUIRED = "権限の名前を入力してください";

	static final String NAME_TOO_LONG = "権限の名前は30文字以内で入力してください";

	static final String CODES_REQUIRED = "権限項目を1つ以上選んでください";

	static final String NAME_DUPLICATED = "この名前はすでに使われています";

	@Autowired
	Clock clock;

	// ---- 成功 ----

	@Test
	@DisplayName("成功：200。変えた権限を、id・name・permissionCodes（並び順）・version（送った値＋1）の4つで返す")
	void updated() throws Exception {
		long id = keiri();

		send(SOUMU, id, body("経理2", 0, "LOAN_HISTORY_VIEW", "LOAN_SELF"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value(SUCCESS))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.length()").value(4))
				.andExpect(jsonPath("$.data.id").value(id))
				.andExpect(jsonPath("$.data.name").value("経理2"))
				.andExpect(jsonPath("$.data.permissionCodes").value(contains("LOAN_SELF", "LOAN_HISTORY_VIEW")))
				.andExpect(jsonPath("$.data.version").value(1));
	}

	@Test
	@DisplayName("成功：名前・version・変えた日時・変えた人が変わる。作った日時・作った人・既定の権限かどうかは変わらない。権限項目は、外す分が消えて足す分が足される。ほかの権限は変わらない")
	void rows() throws Exception {
		long id = keiri();
		// 作った人が空のままだと、消されても気づけないので、変える人とは別の人を入れておく
		jdbc.update("UPDATE roles SET created_by = ? WHERE id = ?", userId(IPPAN), id);
		Map<String, Object> before = roleRow(id);
		Map<String, Object> soumuBefore = roleRow(SOUMU_ROLE_ID);
		LocalDateTime start = LocalDateTime.now(clock).minusMinutes(1);

		send(SOUMU, id, body("経理2", 0, "LOAN_SELF", "LOAN_HISTORY_VIEW")).andExpect(status().isOk());

		Map<String, Object> row = roleRow(id);
		assertThat(row.get("name")).isEqualTo("経理2");
		assertThat(row.get("version")).isEqualTo(1);
		assertThat((LocalDateTime) row.get("updated_at")).isBetween(start, LocalDateTime.now(clock).plusMinutes(1));
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(userId(SOUMU));
		assertThat(row.get("created_at")).isEqualTo(before.get("created_at"));
		assertThat(row.get("created_by")).isEqualTo(before.get("created_by"));
		assertThat(row.get("is_default")).isEqualTo(false);
		assertThat(row.get("deleted_at")).isNull();
		assertThat(codes(id)).containsExactlyInAnyOrder("LOAN_SELF", "LOAN_HISTORY_VIEW");
		assertThat(roleRow(SOUMU_ROLE_ID)).isEqualTo(soumuBefore);
		assertThat(codes(SOUMU_ROLE_ID)).hasSize(18);
		assertThat(codes(IPPAN_ROLE_ID)).containsExactlyInAnyOrder("LOAN_SELF", "CONFIRM_SELF");
		assertThat(countRoles()).isEqualTo(3);
	}

	@Test
	@DisplayName("何も変えずに保存しても 200 で、version は1増える。自分と同じ名前は重なりにしない（5章 No.6・2.5）")
	void sameContent() throws Exception {
		long id = keiri();

		send(SOUMU, id, body("経理", 0, "EQUIPMENT_VIEW", "LOAN_SELF"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.name").value("経理"))
				.andExpect(jsonPath("$.data.version").value(1));

		assertThat(roleRow(id).get("version")).isEqualTo(1);
		assertThat(codes(id)).containsExactlyInAnyOrder("EQUIPMENT_VIEW", "LOAN_SELF");
	}

	@Test
	@DisplayName("返された version を送れば、続けて保存できる（0 → 1 → 2）。前の version を送ると 409")
	void updatedTwice() throws Exception {
		long id = keiri();

		send(SOUMU, id, body("経理A", 0, "LOAN_SELF")).andExpect(status().isOk());
		send(SOUMU, id, body("経理B", 1, "LOAN_SELF"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(2));
		send(SOUMU, id, body("経理C", 1, "LOAN_SELF")).andExpect(status().isConflict());

		assertThat(roleRow(id).get("name")).isEqualTo("経理B");
	}

	@Test
	@DisplayName("18個すべてを逆の順で、同じコードを重ねて送っても、1つずつにまとめて、18個を並び順で返す")
	void allPermissions() throws Exception {
		long id = keiri();
		List<String> sent = new ArrayList<>(Arrays.asList(ALL_CODES));
		Collections.reverse(sent);
		sent.add("LOAN_SELF");
		sent.add("LOAN_SELF");

		send(SOUMU, id, body("経理", 0, sent.toArray(String[]::new)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.permissionCodes").value(contains(ALL_CODES)));

		assertThat(codes(id)).containsExactlyInAnyOrder(ALL_CODES);
	}

	@Test
	@DisplayName("名前は、前後の空白（半角・全角・改行）を取り除いて、保存して返す。途中の空白は残す")
	void nameStripped() throws Exception {
		long id = keiri();

		send(SOUMU, id, body("　 経理　担当 \\n", 0, "LOAN_SELF"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.name").value("経理　担当"));

		assertThat(roleRow(id).get("name")).isEqualTo("経理　担当");
	}

	@Test
	@DisplayName("削除済みの権限の名前、大文字と小文字・ひらがなとカタカナが違う名前には、変えられる")
	void reusableNames() throws Exception {
		long id = keiri();
		insertRole("昔の名前", NOW);
		insertRole("Sales", null);
		insertRole("けいり", null);

		send(SOUMU, id, body("昔の名前", 0, "LOAN_SELF")).andExpect(status().isOk());
		send(SOUMU, id, body("sales", 1, "LOAN_SELF")).andExpect(status().isOk());
		send(SOUMU, id, body("ケイリ", 2, "LOAN_SELF")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("一般社員の権限も、名前・権限項目（「権限を管理する」を含む）を変えられる。既定の権限のまま（12章の No.3）")
	void defaultRoleCanBeChanged() throws Exception {
		send(SOUMU, IPPAN_ROLE_ID, body("社員", 0, "LOAN_SELF", "PERMISSION_MANAGE"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.name").value("社員"));

		assertThat(roleRow(IPPAN_ROLE_ID).get("is_default")).isEqualTo(true);
		assertThat(codes(IPPAN_ROLE_ID)).containsExactlyInAnyOrder("LOAN_SELF", "PERMISSION_MANAGE");
	}

	@Test
	@DisplayName("権限を管理できる人は、自分が持っていない権限項目を付けられる。自分の権限にも足せる（12章の No.11）")
	void permissionsTheEditorDoesNotHave() throws Exception {
		long role = userWith("N00001", "manager@example.com", "PERMISSION_MANAGE");

		send("manager@example.com", role, body("権限係", 0, "PERMISSION_MANAGE", "EQUIPMENT_DELETE"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.permissionCodes")
						.value(contains("EQUIPMENT_DELETE", "PERMISSION_MANAGE")));
	}

	@Test
	@DisplayName("本文の id・isDefault は使わない。変わるのはパスの権限だけで、既定の権限にならない")
	void unknownFieldsIgnored() throws Exception {
		long id = keiri();

		send(SOUMU, id, "{\"id\":2,\"isDefault\":true,\"name\":\"経理2\",\"permissionCodes\":[\"LOAN_SELF\"],\"version\":0}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(id));

		assertThat(roleRow(id).get("is_default")).isEqualTo(false);
		assertThat(roleRow(IPPAN_ROLE_ID).get("name")).isEqualTo("一般社員");
	}

	@Test
	@DisplayName("権限項目を変えると、その権限を持つ人の次の操作から効く：足すと使えるようになり、外すと 403（5章 No.8）")
	void effectiveFromNextRequest() throws Exception {
		long role = userWith("N00001", "holder@example.com", "LOAN_SELF");
		long other = keiri();
		send("holder@example.com", other, body("経理", 0, "LOAN_SELF")).andExpect(status().isForbidden());

		send(SOUMU, role, body("担当", 0, "LOAN_SELF", "PERMISSION_MANAGE")).andExpect(status().isOk());
		send("holder@example.com", other, body("経理", 0, "LOAN_SELF")).andExpect(status().isOk());

		send(SOUMU, role, body("担当", 1, "LOAN_SELF")).andExpect(status().isOk());
		send("holder@example.com", other, body("経理", 1, "LOAN_SELF")).andExpect(status().isForbidden());
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("ログに「権限を変えました」を INFO で残す（id・名前・権限項目のコード。4章の11）")
	void log(CapturedOutput output) throws Exception {
		long id = keiri();

		send(SOUMU, id, body("経理ログ", 0, "LOAN_SELF")).andExpect(status().isOk());

		assertThat(output.getAll().lines().filter(line -> line.contains("権限を変えました")))
				.singleElement()
				.asString()
				.contains("INFO", "id=" + id, "経理ログ", "LOAN_SELF");
	}

	// ---- 名前の形式 ----

	@ParameterizedTest(name = "name が [{0}]")
	@ValueSource(strings = { "null", "\"\"", "\"   \"", "\"　　\"" })
	@DisplayName("名前がない（null・空・半角や全角の空白だけ）：400「権限の名前を入力してください」。変えない")
	void nameRequired(String json) throws Exception {
		long id = keiri();

		expectFieldError(send(SOUMU, id, "{\"name\":" + json + ",\"permissionCodes\":[\"LOAN_SELF\"],\"version\":0}"),
				"name", NAME_REQUIRED);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("name の項目がない：400「権限の名前を入力してください」")
	void nameMissing() throws Exception {
		long id = keiri();

		expectFieldError(send(SOUMU, id, "{\"permissionCodes\":[\"LOAN_SELF\"],\"version\":0}"), "name",
				NAME_REQUIRED);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("名前は、ちょうど30文字（前後の空白を除いて）なら変えられる。31文字は 400「権限の名前は30文字以内で入力してください」")
	void nameBoundary() throws Exception {
		long id = keiri();

		expectFieldError(send(SOUMU, id, body("あ".repeat(31), 0, "LOAN_SELF")), "name", NAME_TOO_LONG);
		expectKeiriUnchanged(id);

		send(SOUMU, id, body("　　" + "う".repeat(30) + "　　", 0, "LOAN_SELF"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.name").value("う".repeat(30)));
	}

	// ---- 権限項目の形式 ----

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "{\"name\":\"経理\",\"version\":0}",
			"{\"name\":\"経理\",\"permissionCodes\":null,\"version\":0}",
			"{\"name\":\"経理\",\"permissionCodes\":[],\"version\":0}" })
	@DisplayName("権限項目がない（項目がない・null・空の配列）：400「権限項目を1つ以上選んでください」。変えない")
	void permissionCodesRequired(String json) throws Exception {
		long id = keiri();

		expectFieldError(send(SOUMU, id, json), "permissionCodes", CODES_REQUIRED);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("名前と権限項目の両方が誤り：2つの入力欄のエラーを返す")
	void bothInvalid() throws Exception {
		long id = keiri();

		send(SOUMU, id, "{\"name\":\"\",\"permissionCodes\":[],\"version\":0}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[?(@.field == 'name')].message").value(contains(NAME_REQUIRED)))
				.andExpect(jsonPath("$.errors[?(@.field == 'permissionCodes')].message").value(contains(CODES_REQUIRED)));
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("形式の誤りがあるときは、DB と照らす確かめをしない：ない権限のID・古い version でも、入力欄のエラー（400）")
	void formBeforeDatabaseChecks() throws Exception {
		expectFieldError(send(SOUMU, 999_999_999L, "{\"name\":\"総務\",\"permissionCodes\":[],\"version\":9}"),
				"permissionCodes", CODES_REQUIRED);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "{\"name\":\"経理2\",\"permissionCodes\":[\"NOPE\"],\"version\":0}",
			"{\"name\":\"経理2\",\"permissionCodes\":[\"equipment_view\"],\"version\":0}",
			"{\"name\":\"経理2\",\"permissionCodes\":[\"LOAN_SELF\",null],\"version\":0}",
			"{\"name\":\"経理2\",\"permissionCodes\":[0],\"version\":0}",
			"{\"name\":\"経理2\",\"permissionCodes\":\"LOAN_SELF\",\"version\":0}",
			"{\"name\":\"経理2\",\"permissionCodes\":[\"LOAN_SELF\"]}",
			"{\"name\":\"経理2\",\"permissionCodes\":[\"LOAN_SELF\"],\"version\":null}",
			"{\"name\":\"経理2\",\"permissionCodes\":[\"LOAN_SELF\"],\"version\":\"abc\"}", "{\"name\":\"経理2\",", "" })
	@DisplayName("決めていない権限項目・null の要素・数や配列でない値・version がない・数でない・壊れた JSON・本文なし：400（errors は null）。変えない")
	void unreadable(String json) throws Exception {
		long id = keiri();

		expectPlainError(send(SOUMU, id, json), 400, INVALID);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("パスの権限のIDが数でない：400（errors は null）")
	void idNotNumber() throws Exception {
		expectPlainError(mockMvc.perform(put("/api/roles/abc")
				.with(login(SOUMU))
				.with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content(body("経理", 0, "LOAN_SELF"))), 400, INVALID);
	}

	// ---- 対象がない・version が違う ----

	@Test
	@DisplayName("ない権限のID：404「対象が見つかりません。」")
	void missing() throws Exception {
		expectPlainError(send(SOUMU, 999_999_999L, body("経理", 0, "LOAN_SELF")), 404, NOT_FOUND);
		assertThat(countRoles()).isEqualTo(2);
	}

	@Test
	@DisplayName("削除済みの権限：404。version が違っても、名前が重なっていても 404。変えない（5章 No.4）")
	void deleted() throws Exception {
		long id = insertRole("削除済み", NOW);
		Map<String, Object> before = roleRow(id);

		expectPlainError(send(SOUMU, id, body("経理", 0, "LOAN_SELF")), 404, NOT_FOUND);
		expectPlainError(send(SOUMU, id, body("総務", 9, "LOAN_SELF")), 404, NOT_FOUND);

		assertThat(roleRow(id)).isEqualTo(before);
		assertThat(codes(id)).isEmpty();
	}

	@ParameterizedTest(name = "送る version が {0}（今は 0）")
	@ValueSource(ints = { -1, 1, 99 })
	@DisplayName("version が今と違う：409（E00075 の文）。名前も権限項目も変えない")
	void versionMismatch(int version) throws Exception {
		long id = keiri();

		expectPlainError(send(SOUMU, id, body("経理2", version, "LOAN_HISTORY_VIEW")), 409, CONFLICT);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("version が違うときは、名前の重なり・「0人になる」より先に 409 を返す（2.5 の順番）")
	void versionBeforeOtherChecks() throws Exception {
		expectPlainError(send(SOUMU, SOUMU_ROLE_ID, body("一般社員", 9, "LOAN_SELF")), 409, CONFLICT);
		expectSoumuUnchanged();
	}

	// ---- 名前の重なり ----

	@ParameterizedTest(name = "name が [{0}]")
	@ValueSource(strings = { "総務", "一般社員", "　総務 " })
	@DisplayName("ほかの権限と同じ名前（前後の空白を除いて同じ）：400。errors の name に「この名前はすでに使われています」。変えない")
	void nameDuplicated(String name) throws Exception {
		long id = keiri();

		expectFieldError(send(SOUMU, id, body(name, 0, "LOAN_HISTORY_VIEW")), "name", NAME_DUPLICATED);
		expectKeiriUnchanged(id);
	}

	// ---- 権限を管理できる人が残る ----

	@Test
	@DisplayName("「権限を管理する」を持つのが総務だけのとき、総務から外す：400「権限を管理できる人がいなくなるため保存できません」。変えない")
	void lastManagerRole() throws Exception {
		expectPlainError(send(SOUMU, SOUMU_ROLE_ID, body("総務", 0, "LOAN_SELF")), 400, LAST_MANAGER);
		expectSoumuUnchanged();
	}

	@Test
	@DisplayName("「権限を管理する」を持つのが総務だけでも、その権限項目を残せば保存できる（5章 No.7 の1）")
	void lastManagerRoleKeepsManage() throws Exception {
		send(SOUMU, SOUMU_ROLE_ID, body("総務部", 0, ALL_CODES))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.name").value("総務部"));
	}

	@Test
	@DisplayName("ほかに「権限を管理する」の権限があっても、割り当てられた人がいなければ 400")
	void otherManagerRoleWithoutUser() throws Exception {
		long other = insertRole("予備", null);
		insertRolePermission(other, "PERMISSION_MANAGE");

		expectPlainError(send(SOUMU, SOUMU_ROLE_ID, body("総務", 0, "LOAN_SELF")), 400, LAST_MANAGER);
		expectSoumuUnchanged();
	}

	@Test
	@DisplayName("ほかの「権限を管理する」の権限の人が、削除済みのユーザだけなら 400")
	void otherManagerRoleWithDeletedUserOnly() throws Exception {
		userWith("N00001", "gone@example.com", "PERMISSION_MANAGE");
		jdbc.update("UPDATE users SET deleted_at = " + NOW + " WHERE email = 'gone@example.com'");

		expectPlainError(send(SOUMU, SOUMU_ROLE_ID, body("総務", 0, "LOAN_SELF")), 400, LAST_MANAGER);
		expectSoumuUnchanged();
	}

	@Test
	@DisplayName("ほかの「権限を管理する」の権限の人が、ロック中・パスワード未設定でも、人数に数えるので外せる（12章の No.2）")
	void lockedUserCounts() throws Exception {
		userWith("N00001", "locked@example.com", "PERMISSION_MANAGE");
		jdbc.update("UPDATE users SET locked_at = " + NOW + ", password_hash = NULL WHERE email = 'locked@example.com'");

		send(SOUMU, SOUMU_ROLE_ID, body("総務", 0, "LOAN_SELF")).andExpect(status().isOk());

		assertThat(codes(SOUMU_ROLE_ID)).containsExactly("LOAN_SELF");
	}

	@Test
	@DisplayName("自分の権限から「権限を管理する」を外す保存も、ほかに持つ人がいればできる。次の操作からは 403（12章の No.4）")
	void removeFromOwnRole() throws Exception {
		userWith("N00001", "another@example.com", "PERMISSION_MANAGE");

		send(SOUMU, SOUMU_ROLE_ID, body("総務", 0, "LOAN_SELF")).andExpect(status().isOk());

		send(SOUMU, SOUMU_ROLE_ID, body("総務", 1, "LOAN_SELF")).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("「権限を管理する」を持たない権限は、管理できる人が何人でも、自由に変えられる")
	void roleWithoutManageIsFree() throws Exception {
		long id = keiri();

		send(SOUMU, id, body("経理", 0, "LOAN_SELF")).andExpect(status().isOk());

		assertThat(codes(id)).containsExactly("LOAN_SELF");
	}

	@Test
	@DisplayName("名前の重なりと「0人になる」の両方を守れないときは、「0人になる」の文だけを返す（12章の No.6）")
	void lastManagerAndDuplicatedName() throws Exception {
		expectPlainError(send(SOUMU, SOUMU_ROLE_ID, body("一般社員", 0, "LOAN_SELF")), 400, LAST_MANAGER);
		expectSoumuUnchanged();
	}

	// ---- 一般社員の権限がない ----

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "UPDATE roles SET deleted_at = '2026-11-10 10:00:00' WHERE id = 2",
			"UPDATE roles SET is_default = FALSE WHERE id = 2" })
	@DisplayName("一般社員の権限がない（最初のデータが壊れている）：500。変えない（4章の6）")
	void defaultRoleMissing(String breakData) throws Exception {
		long id = keiri();
		jdbc.update(breakData);

		expectPlainError(send(SOUMU, id, body("経理2", 0, "LOAN_SELF")), 500, SERVER_ERROR);
		expectKeiriUnchanged(id);
	}

	// ---- ログイン・権限 ----

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。変えない")
	void notLoggedIn() throws Exception {
		long id = keiri();

		expectPlainError(mockMvc.perform(put("/api/roles/{id}", id).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body("経理2", 0, "LOAN_SELF"))), 401, "ログインしてください。");
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。変えない")
	void noCsrfToken() throws Exception {
		long id = keiri();

		expectPlainError(mockMvc.perform(put("/api/roles/{id}", id).with(login(SOUMU))
				.contentType(MediaType.APPLICATION_JSON).content(body("経理2", 0, "LOAN_SELF"))), 403, FORBIDDEN);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("一般社員（PERMISSION_MANAGE がない）：403「この操作を行う権限がありません。」。変えない")
	void forbidden() throws Exception {
		long id = keiri();

		expectPlainError(send(IPPAN, id, body("経理2", 0, "LOAN_SELF")), 403, FORBIDDEN);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("PERMISSION_MANAGE 以外の17個を全部持っていても 403")
	void forbiddenWithAllOthers() throws Exception {
		long id = keiri();
		userWith("N00002", "almost@example.com", Arrays.copyOf(ALL_CODES, ALL_CODES.length - 1));

		expectPlainError(send("almost@example.com", id, body("経理2", 0, "LOAN_SELF")), 403, FORBIDDEN);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("権限項目がない人には、ない権限のID・古い version・使われている名前でも 403 だけを返す（権限の確かめが先。4章）")
	void forbiddenBeforeDatabaseChecks() throws Exception {
		long id = keiri();

		expectPlainError(send(IPPAN, 999_999_999L, body("経理", 0, "LOAN_SELF")), 403, FORBIDDEN);
		expectPlainError(send(IPPAN, id, body("総務", 9, "LOAN_SELF")), 403, FORBIDDEN);
		expectKeiriUnchanged(id);
	}

	@Test
	@DisplayName("権限項目がない人が形式の誤った値を送ると、403 より先に 400（12章の No.12）。変えない")
	void invalidValueWithoutPermission() throws Exception {
		long id = keiri();

		expectFieldError(send(IPPAN, id, "{\"name\":\"\",\"permissionCodes\":[\"LOAN_SELF\"],\"version\":0}"), "name",
				NAME_REQUIRED);
		expectKeiriUnchanged(id);
	}

	/** 権限項目の書き換え方（詳細設計 4章の9・7章の No.12・13）。呼び出しを見るので、本物をそのまま使う偽物（spy）を置く。 */
	@Nested
	@DisplayName("権限項目の書き換え方")
	class PermissionRows extends RoleApiTestBase {

		@MockitoSpyBean
		RolePermissionCriteria rolePermissionCriteria;

		@Test
		@DisplayName("外す分だけを消し、足す分だけを足す。残す権限項目の行は、消して足し直さない")
		void onlyDifference() throws Exception {
			long id = keiri();

			RoleUpdateItemApiTest.this.send(SOUMU, id, body("経理", 0, "LOAN_SELF", "LOAN_HISTORY_VIEW"))
					.andExpect(status().isOk());

			verify(rolePermissionCriteria).deleteByRoleIdAndCodes(id, List.of("EQUIPMENT_VIEW"));
			ArgumentCaptor<List<RolePermission>> inserted = ArgumentCaptor.captor();
			verify(rolePermissionCriteria).insertAll(inserted.capture());
			assertThat(inserted.getValue())
					.extracting(RolePermission::getRoleId, RolePermission::getPermissionCode)
					.containsExactly(tuple(id, "LOAN_HISTORY_VIEW"));
		}
	}

	/**
	 * 確かめ（ServiceInDtoChecker）のあとで、ほかの人がデータを変えていた場合（詳細設計 4章の8）：
	 * 権限が削除された、先に保存された、同じ名前の権限が足された。
	 * 確かめを偽物にして素通りさせ、UPDATE の条件と、データベースの重複禁止に当てる。
	 */
	@Nested
	@DisplayName("確かめのあとに、ほかの人がデータを変えていたとき")
	class Race extends RoleApiTestBase {

		@MockitoBean
		ServiceInDtoChecker serviceInDtoChecker;

		@Test
		@DisplayName("確かめのあとに権限が削除されていた：409（E00075 の文）。変えない")
		void deletedAfterCheck() throws Exception {
			long id = insertRole("経理", NOW);
			Map<String, Object> before = jdbc.queryForMap("SELECT * FROM roles WHERE id = ?", id);

			expectPlainError(send(id, body("経理2", 0, "LOAN_SELF")), 409, CONFLICT);

			verify(serviceInDtoChecker).check(any());
			assertThat(jdbc.queryForMap("SELECT * FROM roles WHERE id = ?", id)).isEqualTo(before);
		}

		@Test
		@DisplayName("確かめのあとに先に保存されていた（UPDATE が0件）：409。権限項目も変えない")
		void savedAfterCheck() throws Exception {
			long id = insertRole("経理", null);
			insertRolePermission(id, "EQUIPMENT_VIEW");
			jdbc.update("UPDATE roles SET version = 1 WHERE id = ?", id);

			expectPlainError(send(id, body("経理2", 0, "LOAN_SELF")), 409, CONFLICT);

			assertThat(jdbc.queryForObject("SELECT name FROM roles WHERE id = ?", String.class, id)).isEqualTo("経理");
			assertThat(jdbc.queryForList("SELECT permission_code FROM role_permissions WHERE role_id = ?",
					String.class, id)).containsExactly("EQUIPMENT_VIEW");
		}

		@Test
		@DisplayName("確かめのあとに同じ名前の権限が足されていた（重複禁止に当たる）：400。errors の name に「この名前はすでに使われています」")
		void duplicatedAfterCheck() throws Exception {
			long id = insertRole("経理", null);

			send(id, body("総務", 0, "LOAN_SELF"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(INVALID))
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("name"))
					.andExpect(jsonPath("$.errors[0].message").value(NAME_DUPLICATED));

			assertThat(jdbc.queryForObject("SELECT name FROM roles WHERE id = ?", String.class, id)).isEqualTo("経理");
		}

		private ResultActions send(long id, String json) throws Exception {
			return mockMvc.perform(put("/api/roles/{id}", id)
					.with(login(SOUMU))
					.with(CsrfTestHelper.csrfToken(mockMvc))
					.contentType(MediaType.APPLICATION_JSON)
					.content(json));
		}
	}

	// ---- 道具 ----

	private ResultActions send(String email, long id, String json) throws Exception {
		return mockMvc.perform(put("/api/roles/{id}", id)
				.with(login(email))
				.with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content(json));
	}

	/** 本文の JSON。name の中の「\\n」は、JSON の改行の書き方としてそのまま送る。 */
	private static String body(String name, int version, String... codes) {
		return "{\"name\":\"" + name + "\",\"permissionCodes\":[\"" + String.join("\",\"", codes) + "\"],\"version\":"
				+ version + "}";
	}

	/** 変える対象の権限「経理」（EQUIPMENT_VIEW・LOAN_SELF。version 0）を入れる。 */
	private long keiri() {
		long id = insertRole("経理", null);
		insertRolePermission(id, "EQUIPMENT_VIEW");
		insertRolePermission(id, "LOAN_SELF");
		return id;
	}

	private void expectKeiriUnchanged(long id) {
		assertThat(roleRow(id)).containsEntry("name", "経理").containsEntry("version", 0).containsEntry("updated_by", null);
		assertThat(codes(id)).containsExactlyInAnyOrder("EQUIPMENT_VIEW", "LOAN_SELF");
	}

	private void expectSoumuUnchanged() {
		assertThat(roleRow(SOUMU_ROLE_ID)).containsEntry("name", "総務").containsEntry("version", 0);
		assertThat(codes(SOUMU_ROLE_ID)).containsExactlyInAnyOrder(ALL_CODES);
	}

	/** 権限項目を持つ権限と、その権限のユーザを1人入れて、権限の ID を返す。 */
	private long userWith(String userCode, String email, String... codes) {
		long role = insertRole("担当" + userCode, null);
		for (String code : codes) {
			insertRolePermission(role, code);
		}
		insertUser(userCode, email, role);
		return role;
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

	private void expectFieldError(ResultActions result, String field, String message) throws Exception {
		result.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value(field))
				.andExpect(jsonPath("$.errors[0].message").value(message));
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

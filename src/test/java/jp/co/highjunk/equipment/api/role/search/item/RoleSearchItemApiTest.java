package jp.co.highjunk.equipment.api.role.search.item;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;

import jp.co.highjunk.equipment.testsupport.RoleApiTestBase;

/**
 * H-01 権限の一覧（API設計 3.8、詳細設計 role/H-01_権限一覧.md）のテスト。
 * 権限・権限項目・ユーザは、テストごとに入れて、終わったら元に戻す（@Transactional。テスト方針 4章）。
 * 最初のデータ（V2。データ設計 7章）に、権限が2つ（1：総務＝18項目すべて、2：一般社員＝LOAN_SELF・CONFIRM_SELF）と、
 * 総務の担当者が1人ある。テスト用の設定では、開発用のユーザ（db/devdata。詳細設計 common.md 4章）が2人加わるので、
 * 最初の人数は、総務が2人、一般社員が1人。
 * 期待する値は、実装ではなく、設計書（H-01 の3・5・9・10・12章、データ設計 2章・5.1〜5.4）から決めた。
 */
@DisplayName("H-01 権限の一覧")
class RoleSearchItemApiTest extends RoleApiTestBase {

	/** 権限項目の名前（データ設計 5.3 の表の上から。ALL_CODES と同じ順） */
	static final String[] ALL_NAMES = { "備品一覧を見る", "備品を登録する", "備品を編集する", "備品を削除する", "種別を管理する",
			"備品を借りる・返す（自分）", "貸出・返却を管理する", "貸出履歴を見る", "最終確認日を更新する（自分）", "最終確認日を更新する（すべて）",
			"最終確認日をCSVで一括更新する", "催促履歴を見る", "ユーザを見る", "ユーザを登録する", "ユーザを編集する", "ユーザを削除する", "権限を見る",
			"権限を管理する" };

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("成功：最初のデータは、総務（18項目・2人）と一般社員（2項目・1人）の2件。権限項目はコードと名前を、並び順で返す")
	void initialData() throws Exception {
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data", hasSize(2)))
				.andExpect(jsonPath("$.data[0].id").value(SOUMU_ROLE_ID))
				.andExpect(jsonPath("$.data[0].name").value("総務"))
				.andExpect(jsonPath("$.data[0].permissions[*].code").value(contains(ALL_CODES)))
				.andExpect(jsonPath("$.data[0].permissions[*].name").value(contains(ALL_NAMES)))
				.andExpect(jsonPath("$.data[0].userCount").value(2))
				.andExpect(jsonPath("$.data[1].id").value(IPPAN_ROLE_ID))
				.andExpect(jsonPath("$.data[1].name").value("一般社員"))
				.andExpect(jsonPath("$.data[1].permissions[*].code").value(contains("LOAN_SELF", "CONFIRM_SELF")))
				.andExpect(jsonPath("$.data[1].permissions[*].name")
						.value(contains("備品を借りる・返す（自分）", "最終確認日を更新する（自分）")))
				.andExpect(jsonPath("$.data[1].userCount").value(1));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("返す項目は id・name・permissions・userCount の4つ（permissions は code・name の2つ）。version などは返さない")
	void fields() throws Exception {
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].length()").value(4))
				.andExpect(jsonPath("$.data[0].permissions[0].length()").value(2));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("data は配列そのまま。page・size を付けても、ページ分けをせず全部の権限を返す")
	void noPaging() throws Exception {
		for (int i = 1; i <= 30; i++) {
			insertRole("追加" + i, null);
		}
		mockMvc.perform(get("/api/roles").param("page", "2").param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(32)))
				.andExpect(jsonPath("$.data[0].id").value(SOUMU_ROLE_ID));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("権限は ID の小さい順（入れた順でも、名前の順でもない）")
	void orderById() throws Exception {
		insertRoleWithId(200, "あ");
		insertRoleWithId(100, "ん");
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[*].id").value(contains(SOUMU_ROLE_ID, IPPAN_ROLE_ID, 100, 200)))
				.andExpect(jsonPath("$.data[*].name").value(contains("総務", "一般社員", "ん", "あ")));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("権限項目は、入れた順やコードの順ではなく並び順（sort_order）で返し、ほかの権限の項目は混ざらない")
	void permissionsOrderedPerRole() throws Exception {
		long first = insertRole("並びの確認", null);
		for (String code : new String[] { "PERMISSION_MANAGE", "CONFIRM_SELF", "LOAN_SELF", "EQUIPMENT_VIEW" }) {
			insertRolePermission(first, code);
		}
		long second = insertRole("別の権限", null);
		insertRolePermission(second, "CATEGORY_MANAGE");
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[2].permissions[*].code")
						.value(contains("EQUIPMENT_VIEW", "LOAN_SELF", "CONFIRM_SELF", "PERMISSION_MANAGE")))
				.andExpect(jsonPath("$.data[3].permissions[*].code").value(contains("CATEGORY_MANAGE")));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("権限項目も人もない権限：permissions は null ではなく空の配列。userCount は 0")
	void noPermissionsNoUsers() throws Exception {
		insertRole("項目なし", null);
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[2].name").value("項目なし"))
				.andExpect(jsonPath("$.data[2].permissions", empty()))
				.andExpect(jsonPath("$.data[2].userCount").value(0));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("削除済みの権限は出さない（権限項目が残っていても）。同じ名前で作り直した権限は1件だけ出る")
	void deletedRole() throws Exception {
		long deleted = insertRole("作り直し", NOW);
		insertRolePermission(deleted, "LOAN_SELF");
		long recreated = insertRole("作り直し", null);
		insertRolePermission(recreated, "CONFIRM_SELF");
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[*].name").value(contains("総務", "一般社員", "作り直し")))
				.andExpect(jsonPath("$.data[2].id").value((int) recreated))
				.andExpect(jsonPath("$.data[2].permissions[*].code").value(contains("CONFIRM_SELF")));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("削除されていない権限が1件もないとき：200。data は空の配列")
	void noRoles() throws Exception {
		jdbc.update("UPDATE roles SET deleted_at = " + NOW);
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", empty()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("人数は権限ごとに、削除されていないユーザを数える：ロック中の人は数え、削除済みの人は数えない")
	void userCount() throws Exception {
		long onlyDeleted = insertRole("削除した人だけ", null);
		insertUser("U001", IPPAN_ROLE_ID, null, null);
		insertUser("U002", IPPAN_ROLE_ID, null, null);
		insertUser("U003", IPPAN_ROLE_ID, NOW, null);
		insertUser("U004", IPPAN_ROLE_ID, null, NOW);
		insertUser("U005", SOUMU_ROLE_ID, null, null);
		insertUser("U006", onlyDeleted, null, NOW);
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isOk())
				// 総務は最初の2人と U005。一般社員は最初の1人と U001・U002・U003（ロック中）
				.andExpect(jsonPath("$.data[*].userCount").value(contains(3, 4, 0)));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("権限項目 PERMISSION_VIEW だけを持つ人：200")
	void permissionViewOnly() throws Exception {
		mockMvc.perform(get("/api/roles")).andExpect(status().isOk());
	}

	@Test
	@WithMockUser(authorities = "USER_VIEW")
	@DisplayName("権限項目 USER_VIEW だけを持つ人：200（S-14 の絞り込みで使う）")
	void userViewOnly() throws Exception {
		mockMvc.perform(get("/api/roles")).andExpect(status().isOk());
	}

	@Test
	@WithMockUser(authorities = "USER_CREATE")
	@DisplayName("権限項目 USER_CREATE だけを持つ人：200（S-15 の選択で使う）")
	void userCreateOnly() throws Exception {
		mockMvc.perform(get("/api/roles")).andExpect(status().isOk());
	}

	@Test
	@WithMockUser(authorities = "USER_UPDATE")
	@DisplayName("権限項目 USER_UPDATE だけを持つ人：200（S-15 の選択で使う）")
	void userUpdateOnly() throws Exception {
		mockMvc.perform(get("/api/roles")).andExpect(status().isOk());
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_MANAGE")
	@DisplayName("PERMISSION_MANAGE だけを持つ人：403（API設計 3.8 の4つに入っていない）")
	void permissionManageOnly() throws Exception {
		mockMvc.perform(get("/api/roles")).andExpect(status().isForbidden());
	}

	@Test
	@WithMockUser(authorities = { "EQUIPMENT_VIEW", "EQUIPMENT_CREATE", "EQUIPMENT_UPDATE", "EQUIPMENT_DELETE",
			"CATEGORY_MANAGE", "LOAN_SELF", "LOAN_MANAGE", "LOAN_HISTORY_VIEW", "CONFIRM_SELF", "CONFIRM_ALL",
			"CONFIRM_CSV", "REMINDER_LOG_VIEW", "USER_DELETE", "PERMISSION_MANAGE" })
	@DisplayName("4つ以外の14個の権限項目を全部持っていても 403（この操作を行う権限がありません。）。data・errors は null")
	void forbidden() throws Exception {
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@WithMockUser(authorities = { "ROLE_PERMISSION_VIEW", "ROLE_USER_VIEW", "ROLE_USER_CREATE", "ROLE_USER_UPDATE" })
	@DisplayName("ROLE_ を付けた名前は、権限項目とは別のもの：403（データ設計 5.3 の注）")
	void rolePrefixedAuthorities() throws Exception {
		mockMvc.perform(get("/api/roles")).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("ログインしていなければ 401（ログインしてください。）。data・errors は null")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get("/api/roles"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("読むだけ：呼んでも、権限・権限項目の対応・ユーザの中身は変わらない")
	void readOnly() throws Exception {
		List<Map<String, Object>> roles = rows("SELECT * FROM roles ORDER BY id");
		List<Map<String, Object>> rolePermissions = rows(
				"SELECT * FROM role_permissions ORDER BY role_id, permission_code");
		List<Map<String, Object>> users = rows("SELECT * FROM users ORDER BY id");
		mockMvc.perform(get("/api/roles")).andExpect(status().isOk());
		assertEquals(roles, rows("SELECT * FROM roles ORDER BY id"));
		assertEquals(rolePermissions, rows("SELECT * FROM role_permissions ORDER BY role_id, permission_code"));
		assertEquals(users, rows("SELECT * FROM users ORDER BY id"));
	}

	private List<Map<String, Object>> rows(String sql) {
		return jdbc.queryForList(sql);
	}

	/** ID を決めて、権限を1つ入れる（並び順の確認用）。 */
	private void insertRoleWithId(long id, String name) {
		jdbc.update("INSERT INTO roles (id, name, is_default, created_at, updated_at) VALUES (?, ?, FALSE, " + NOW + ", "
				+ NOW + ")", id, name);
	}

	/** ユーザを1人入れる。lockedAt・deletedAt は SQL の値（null なら空）。 */
	private void insertUser(String userCode, long roleId, String lockedAt, String deletedAt) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, locked_at, deleted_at, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, " + (lockedAt == null ? "NULL" : lockedAt) + ", "
				+ (deletedAt == null ? "NULL" : deletedAt) + ", " + NOW + ", " + NOW + ")", userCode, userCode,
				userCode.toLowerCase() + "@example.com", roleId);
	}
}

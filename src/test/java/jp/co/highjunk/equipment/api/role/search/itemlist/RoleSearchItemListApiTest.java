package jp.co.highjunk.equipment.api.role.search.itemlist;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * H-06 権限項目の一覧（API設計 3.8、詳細設計 role/H-06_権限項目の一覧.md）のテスト。
 * 権限項目は、最初のデータ（V2。データ設計 5.3 の表の18行）を使う。並び順を確かめるテストだけ、並び順（sort_order）を一時的に書き換え、
 * 終わったら元に戻す（@Transactional。テスト方針 4章）。
 * 期待する値は、実装ではなく、設計書（H-06 の3・5・9・10・12章、データ設計 5.3）から決めた。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("H-06 権限項目の一覧")
class RoleSearchItemListApiTest {

	/** データ設計 5.3 の表の、上から順（sort_order 1〜18）の「コード・名前・区分」 */
	static final List<String[]> EXPECTED = List.of(
			new String[] { "EQUIPMENT_VIEW", "備品一覧を見る", "備品" },
			new String[] { "EQUIPMENT_CREATE", "備品を登録する", "備品" },
			new String[] { "EQUIPMENT_UPDATE", "備品を編集する", "備品" },
			new String[] { "EQUIPMENT_DELETE", "備品を削除する", "備品" },
			new String[] { "CATEGORY_MANAGE", "種別を管理する", "備品" },
			new String[] { "LOAN_SELF", "備品を借りる・返す（自分）", "貸出" },
			new String[] { "LOAN_MANAGE", "貸出・返却を管理する", "貸出" },
			new String[] { "LOAN_HISTORY_VIEW", "貸出履歴を見る", "貸出" },
			new String[] { "CONFIRM_SELF", "最終確認日を更新する（自分）", "確認" },
			new String[] { "CONFIRM_ALL", "最終確認日を更新する（すべて）", "確認" },
			new String[] { "CONFIRM_CSV", "最終確認日をCSVで一括更新する", "確認" },
			new String[] { "REMINDER_LOG_VIEW", "催促履歴を見る", "確認" },
			new String[] { "USER_VIEW", "ユーザを見る", "ユーザ・権限" },
			new String[] { "USER_CREATE", "ユーザを登録する", "ユーザ・権限" },
			new String[] { "USER_UPDATE", "ユーザを編集する", "ユーザ・権限" },
			new String[] { "USER_DELETE", "ユーザを削除する", "ユーザ・権限" },
			new String[] { "PERMISSION_VIEW", "権限を見る", "ユーザ・権限" },
			new String[] { "PERMISSION_MANAGE", "権限を管理する", "ユーザ・権限" });

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	/** 18件の「コード・名前・区分」が、期待する並び順どおりかを確かめる */
	private static ResultActions expectAllInOrder(ResultActions result, List<String[]> expected) throws Exception {
		for (int i = 0; i < expected.size(); i++) {
			result.andExpect(jsonPath("$.data[" + i + "].code").value(expected.get(i)[0]))
					.andExpect(jsonPath("$.data[" + i + "].name").value(expected.get(i)[1]))
					.andExpect(jsonPath("$.data[" + i + "].group").value(expected.get(i)[2]));
		}
		return result;
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("成功：200。data は権限項目の配列で18件。コード・名前・区分が、データ設計 5.3 の表の上から順どおり")
	void success() throws Exception {
		ResultActions result = mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data").isArray())
				.andExpect(jsonPath("$.data", hasSize(18)))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		expectAllInOrder(result, EXPECTED);
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("1件の項目は code・name・group の3つだけ（sortOrder など、決めていない項目を返さない）")
	void threeFieldsOnly() throws Exception {
		ResultActions result = mockMvc.perform(get("/api/permissions")).andExpect(status().isOk());
		for (int i = 0; i < EXPECTED.size(); i++) {
			result.andExpect(jsonPath("$.data[" + i + "].length()").value(3));
		}
		result.andExpect(jsonPath("$.data[0].sortOrder").doesNotExist())
				.andExpect(jsonPath("$.data[0].groupName").doesNotExist());
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("data は配列そのまま。page・size を付けても、ページ分けをせず18件すべてを返す")
	void notPaged() throws Exception {
		mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").isArray())
				.andExpect(jsonPath("$.data", hasSize(18)));
		// page・size を付けても、18件すべてを返す（ページ分けしない。H-06 の2.2・12章 No.2）
		mockMvc.perform(get("/api/permissions").param("page", "2").param("size", "5"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(18)));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("並びは、コードの順や入れた順ではなく、並び順（sort_order）：sort_order を入れ替えると、返す順も変わる")
	void orderBySortOrder() throws Exception {
		// 先頭（EQUIPMENT_VIEW）を最後に、末尾（PERMISSION_MANAGE）を先頭に動かす。コードの名前順・表の入れた順とは、どちらとも違う並びになる。
		// 書き換えは、最初の呼び出しの前に行う（同じまとまりの中で先に一覧を読むと、MyBatis の一次キャッシュで書き換えが見えなくなるため）
		jdbc.update("UPDATE permissions SET sort_order = 100 WHERE code = 'EQUIPMENT_VIEW'");
		jdbc.update("UPDATE permissions SET sort_order = 0 WHERE code = 'PERMISSION_MANAGE'");
		List<String[]> changed = new ArrayList<>();
		changed.add(EXPECTED.get(17));
		changed.addAll(EXPECTED.subList(1, 17));
		changed.add(EXPECTED.get(0));

		expectAllInOrder(mockMvc.perform(get("/api/permissions")).andExpect(status().isOk()), changed);
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("返す件数は、データベースの権限項目の件数（18件）と同じ")
	void sameCountAsDatabase() throws Exception {
		int count = jdbc.queryForObject("SELECT COUNT(*) FROM permissions", Integer.class);
		assertEquals(18, count);
		mockMvc.perform(get("/api/permissions")).andExpect(jsonPath("$.data", hasSize(count)));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("PERMISSION_VIEW だけを持つ人：200")
	void permissionViewOnly() throws Exception {
		mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(18)));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_MANAGE")
	@DisplayName("PERMISSION_MANAGE だけを持つ人：200（どちらか1つあれば呼べる）")
	void permissionManageOnly() throws Exception {
		mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(18)));
	}

	@Test
	@WithMockUser(authorities = { "PERMISSION_VIEW", "PERMISSION_MANAGE" })
	@DisplayName("両方を持つ人：200")
	void both() throws Exception {
		mockMvc.perform(get("/api/permissions")).andExpect(status().isOk());
	}

	@Test
	@WithMockUser(authorities = { "LOAN_SELF", "CONFIRM_SELF", "USER_VIEW", "USER_UPDATE", "EQUIPMENT_VIEW" })
	@DisplayName("PERMISSION_VIEW・PERMISSION_MANAGE のどちらもない人：403（この操作を行う権限がありません。）。data・errors は null")
	void forbidden() throws Exception {
		mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@WithMockUser(authorities = {})
	@DisplayName("権限項目を1つも持たない人（ROLE_USER だけ）：403（ログインはしているので 401 ではない）")
	void noAuthorities() throws Exception {
		mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	@Test
	@DisplayName("ログインしていなければ 401（ログインしてください。）。data・errors は null")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@WithMockUser(authorities = "PERMISSION_VIEW")
	@DisplayName("読むだけ：呼んでも、権限項目・権限・権限と項目の対応の中身は変わらない")
	void readOnly() throws Exception {
		List<Map<String, Object>> permissions = jdbc.queryForList("SELECT * FROM permissions ORDER BY code");
		List<Map<String, Object>> roles = jdbc.queryForList("SELECT * FROM roles ORDER BY id");
		List<Map<String, Object>> rolePermissions = jdbc
				.queryForList("SELECT * FROM role_permissions ORDER BY role_id, permission_code");

		mockMvc.perform(get("/api/permissions")).andExpect(status().isOk());

		assertEquals(permissions, jdbc.queryForList("SELECT * FROM permissions ORDER BY code"));
		assertEquals(roles, jdbc.queryForList("SELECT * FROM roles ORDER BY id"));
		assertEquals(rolePermissions,
				jdbc.queryForList("SELECT * FROM role_permissions ORDER BY role_id, permission_code"));
	}

	@Test
	@WithMockUser(roles = "PERMISSION_VIEW")
	@DisplayName("ROLE_ を付けた名前（ROLE_PERMISSION_VIEW）は、権限項目 PERMISSION_VIEW とは別のもの：403（データ設計 5.3 の注）")
	void roleNameIsNotAuthority() throws Exception {
		mockMvc.perform(get("/api/permissions"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}
}

package jp.co.highjunk.equipment.api.user.search.itemdetails;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;

/**
 * G-02 ユーザ1人を返す（API設計 3.7、詳細設計 user/G-02_ユーザ1人を返す.md）のテスト。
 * ユーザ・権限は、テストごとに入れて、終わったら元に戻す（@Transactional。テスト方針 4章）。
 * ログインは、そのテストで作った権限（権限項目を指定して作る）を持つユーザの LoginUser を入れて行う。権限項目は、
 * API を呼ぶたびにデータベースから読み直される（common.md 4章）。
 * 期待する値は、実装ではなく、設計書（G-02 の3・5・6・9・10章、API設計 2.4・3.7、データ設計 5.1）から決めた。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("G-02 ユーザ1人を返す")
class UserSearchItemDetailsApiTest {

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String BAD_INPUT = "入力内容に誤りがあります。";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	/** USER_VIEW だけを持つ権限・USER_UPDATE だけを持つ権限・どちらも持たない権限（テストごとに作る） */
	long viewRole;

	long updateRole;

	long noneRole;

	/** 見られる側のユーザ（権限は、どれでもよい。noneRole）と、呼ぶ側のユーザ */
	long targetId;

	long viewerId;

	long updaterId;

	long noneId;

	@BeforeEach
	void setUp() {
		viewRole = role("閲覧だけ", "USER_VIEW");
		updateRole = role("更新だけ", "USER_UPDATE");
		noneRole = role("ユーザの権限なし", "LOAN_SELF", "CONFIRM_SELF");
		targetId = user("U-Target01", "山田 太郎", "yamada@example.com", noneRole, null, null);
		viewerId = user("U-Viewer01", "閲覧 花子", "viewer@example.com", viewRole, null, null);
		updaterId = user("U-Updater1", "更新 次郎", "updater@example.com", updateRole, null, null);
		noneId = user("U-None0001", "権限なし 三郎", "none@example.com", noneRole, null, null);
	}

	// ---------------------------------------------------------------- ① 成功

	@Test
	@DisplayName("成功：200。data は id・userCode・name・email・roleId・version の6項目だけ。値は保存してあるとおり")
	void success() throws Exception {
		call(viewerId, targetId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data.length()").value(6))
				.andExpect(jsonPath("$.data.id").value(targetId))
				.andExpect(jsonPath("$.data.userCode").value("U-Target01"))
				.andExpect(jsonPath("$.data.name").value("山田 太郎"))
				.andExpect(jsonPath("$.data.email").value("yamada@example.com"))
				.andExpect(jsonPath("$.data.roleId").value(noneRole))
				.andExpect(jsonPath("$.data.version").value(0))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("返さない列：パスワードの値・ロックの状態・削除や作成・更新の記録は、data に出ない（data は6項目だけ）")
	void noSecretColumns() throws Exception {
		String json = call(viewerId, targetId).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(6)).andReturn().getResponse()
				.getContentAsString();
		for (String name : new String[] { "password", "passwordHash", "password_hash", "sessionValidAfter",
				"failedLoginCount", "lockedAt", "locked", "deletedAt", "createdAt", "updatedAt", "createdBy",
				"updatedBy", "roleName", "userCodeActive" }) {
			assertThat(json).as("返してはいけない項目：" + name).doesNotContain("\"" + name + "\"");
		}
	}

	@Test
	@DisplayName("userCode は、保存してある文字のまま返す（大文字・小文字を変えない）。email は保存してある値（小文字）")
	void userCodeAsStored() throws Exception {
		long id = user("aB-12xY", "大小文字", "case@example.com", noneRole, null, null);
		call(viewerId, id)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userCode").value("aB-12xY"))
				.andExpect(jsonPath("$.data.email").value("case@example.com"));
	}

	@Test
	@DisplayName("version は、ユーザの今の version（G-04 で送り返す番号）")
	void version() throws Exception {
		jdbc.update("UPDATE users SET version = 7 WHERE id = ?", targetId);
		call(viewerId, targetId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(7));
	}

	@Test
	@DisplayName("roleId は、そのユーザの権限の ID（権限の名前は返さない）")
	void roleId() throws Exception {
		call(viewerId, viewerId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.roleId").value(viewRole));
	}

	@Test
	@DisplayName("ロック中のユーザも返す（200。ロックの状態は返さない）")
	void lockedUserIsReturned() throws Exception {
		long id = user("U-Locked01", "ロック 四郎", "locked@example.com", noneRole,
				LocalDateTime.of(2026, 11, 1, 9, 0), null);
		jdbc.update("UPDATE users SET failed_login_count = 5 WHERE id = ?", id);
		call(viewerId, id)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(id))
				.andExpect(jsonPath("$.data.name").value("ロック 四郎"))
				.andExpect(jsonPath("$.data.length()").value(6));
	}

	@Test
	@DisplayName("自分自身も返せる（ログインしている人の ID は、処理に使わない）。ほかの人のユーザも、権限があれば見られる（持ち主がない）")
	void anyUserCanBeSeen() throws Exception {
		call(viewerId, viewerId).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(viewerId));
		call(viewerId, updaterId).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(updaterId));
		call(updaterId, viewerId).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(viewerId));
	}

	// ---------------------------------------------------------------- ③ ログイン・④ 権限

	@Test
	@DisplayName("USER_VIEW だけを持つ人：200")
	void userViewOnly() throws Exception {
		call(viewerId, targetId).andExpect(status().isOk());
	}

	@Test
	@DisplayName("USER_UPDATE だけを持つ人：200（どちらか1つあれば呼べる。S-15 の編集を開ける人が 403 にならない）")
	void userUpdateOnly() throws Exception {
		call(updaterId, targetId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.name").value("山田 太郎"));
	}

	@Test
	@DisplayName("USER_VIEW・USER_UPDATE のどちらもない人（ほかの権限項目は持つ）：403「この操作を行う権限がありません。」。data・errors は null")
	void forbidden() throws Exception {
		call(noneId, targetId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("USER_CREATE・USER_DELETE だけを持つ人も 403（USER_VIEW か USER_UPDATE が要る）")
	void createDeleteOnly() throws Exception {
		long role = role("登録と削除だけ", "USER_CREATE", "USER_DELETE");
		long id = user("U-CreDel01", "登録削除", "credel@example.com", role, null, null);
		call(id, targetId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	@Test
	@DisplayName("権限項目が1つもない権限の人も 403")
	void noPermissionItems() throws Exception {
		long role = role("項目なし");
		long id = user("U-Empty001", "項目なし", "empty@example.com", role, null, null);
		call(id, targetId).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。data・errors は null")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get("/api/users/" + targetId))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------------------------------------------------------------- 404・削除済み

	@Test
	@DisplayName("いないユーザ：404「対象が見つかりません。」。data・errors は null")
	void notFound() throws Exception {
		call(viewerId, 99999999L)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("id が 0・負の数・Long の最大値：400 ではなく 404（数としては通り、いないと分かる。6章）")
	void zeroAndNegative() throws Exception {
		call(viewerId, 0).andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value(NOT_FOUND));
		call(viewerId, -1).andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value(NOT_FOUND));
		call(viewerId, Long.MAX_VALUE).andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value(NOT_FOUND));
	}

	@Test
	@DisplayName("削除済みのユーザ：404。同じユーザIDで作り直したユーザは、別のものとして返せる（user_code は削除されたら再び使える）")
	void deletedUser() throws Exception {
		long deletedId = user("U-Reuse001", "削除済み", "deleted@example.com", noneRole, null,
				LocalDateTime.of(2026, 11, 2, 9, 0));
		call(viewerId, deletedId)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		long newId = user("U-Reuse001", "作り直し", "recreated@example.com", noneRole, null, null);
		call(viewerId, newId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(newId))
				.andExpect(jsonPath("$.data.userCode").value("U-Reuse001"))
				.andExpect(jsonPath("$.data.name").value("作り直し"));
	}

	// ---------------------------------------------------------------- 400・順番

	@ParameterizedTest(name = "id が数でない（{0}）：400")
	@ValueSource(strings = { "abc", "1.5", "9223372036854775808", "99999999999999999999", "1a" })
	@DisplayName("パスの id が数でない（Long に入らない大きな数（最大値の次の 9223372036854775808 を含む）を含む）：400「入力内容に誤りがあります。」。errors は null")
	void idNotNumber(String id) throws Exception {
		call(viewerId, id)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(BAD_INPUT))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("権限がない人が id に文字を入れた：403 ではなく 400（引数の変換が、権限の確認より先に起きる。9章の順番）")
	void idNotNumberWithoutPermission() throws Exception {
		call(noneId, "abc")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(BAD_INPUT));
	}

	@Test
	@DisplayName("ログインしていない人が id に文字を入れた：400 ではなく 401（ログインの確認が先。9章の順番）")
	void idNotNumberNotLoggedIn() throws Exception {
		mockMvc.perform(get("/api/users/abc"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"));
	}

	@Test
	@DisplayName("権限がない人が、いないユーザを呼んだ：404 ではなく 403（権限の確認が、ユーザがいるかの確認より先）")
	void forbiddenBeforeNotFound() throws Exception {
		call(noneId, 99999999L)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	// ---------------------------------------------------------------- 読むだけ

	@Test
	@DisplayName("読むだけ：呼んでも、ユーザの中身（更新日時・version を含む）は変わらない")
	void readOnly() throws Exception {
		String before = snapshot();
		call(viewerId, targetId).andExpect(status().isOk());
		call(viewerId, 99999999L).andExpect(status().isNotFound());
		assertThat(snapshot()).isEqualTo(before);
	}

	// ---------------------------------------------------------------- テストのデータを入れる道具

	ResultActions call(long loginUserId, Object id) throws Exception {
		return mockMvc.perform(get("/api/users/" + id).with(authentication(
				new UsernamePasswordAuthenticationToken(new LoginUser(loginUserId, LocalDateTime.now()), null,
						List.of()))));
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

	/** ユーザを1人入れ、ID を返す（lockedAt・deletedAt が null なら、ロックされていない・削除されていない） */
	long user(String userCode, String name, String email, long roleId, LocalDateTime lockedAt,
			LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, locked_at, deleted_at, created_at, updated_at)"
				+ " VALUES (?, ?, ?, 'x', ?, ?, ?, NOW(), NOW())", userCode, name, email, roleId, lockedAt, deletedAt);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** ユーザの中身を1つの文字にまとめる（読むだけかを確かめるため） */
	String snapshot() {
		return jdbc.queryForList("SELECT * FROM users ORDER BY id").toString();
	}
}

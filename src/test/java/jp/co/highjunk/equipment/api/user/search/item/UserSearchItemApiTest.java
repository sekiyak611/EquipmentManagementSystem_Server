package jp.co.highjunk.equipment.api.user.search.item;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;

/**
 * G-01 ユーザを探す（API設計 3.7、詳細設計 user/G-01_ユーザを探す.md）のテスト。
 * ユーザ・権限・備品・貸出履歴は、テストごとに入れて、終わったら元に戻す（@Transactional。テスト方針 4章）。
 * 最初のデータ（V2）の権限は 1 総務（USER_VIEW を持つ）・2 一般社員（持たない）。開発用のユーザ（common.md 4章）の
 * 総務 soumu@example.com・一般社員 ippan@example.com と、最初の総務が、もともとデータベースにいる。
 * もともといるユーザに影響されないよう、一覧の中身を確かめるテストは、そのテストで作った権限（{@link #roleId}）で絞って確かめる。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("G-01 ユーザを探す")
class UserSearchItemApiTest {

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	/** テストごとに作る、権限項目を持たない権限の ID（ユーザを入れて、これで絞る） */
	long roleId;

	@BeforeEach
	void setUp() {
		roleId = role("検索テスト権限");
	}

	// ---------------------------------------------------------------- ③ ログイン・④ 権限

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。data・errors は null")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get("/api/users"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("USER_VIEW がない（一般社員）：403「この操作を行う権限がありません。」。data・errors は null")
	void withoutUserView() throws Exception {
		user("山田 太郎", "yamada@example.com", roleId, null, null);
		search(IPPAN, get("/api/users"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("権限項目が1つもない権限の人も 403（USER_VIEW がないため）")
	void roleWithoutAnyPermission() throws Exception {
		user("権限なし太郎", "no-permission@example.com", roleId, null, null);
		search("no-permission@example.com", get("/api/users"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	@Test
	@DisplayName("USER_VIEW を持つ権限（総務）なら 200（USER_VIEW だけを持つ権限でも 200）")
	void withUserView() throws Exception {
		long viewerRole = role("見るだけ");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'USER_VIEW')", viewerRole);
		user("見る人", "viewer@example.com", viewerRole, null, null);
		search(SOUMU, get("/api/users")).andExpect(status().isOk());
		search("viewer@example.com", get("/api/users")).andExpect(status().isOk());
	}

	// ---------------------------------------------------------------- ① 成功

	@Test
	@DisplayName("条件なし：200「処理が正常に完了しました。」。data は items・page・size・totalCount・totalPages の5項目、page は 1、size は 50")
	void shape() throws Exception {
		search(SOUMU, get("/api/users"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.length()").value(5))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(count("SELECT COUNT(*) FROM users WHERE deleted_at IS NULL")))
				.andExpect(jsonPath("$.data.items").isArray());
	}

	@Test
	@DisplayName("items の1件は id・name・email・roleName・loanCount・locked の6項目だけ（パスワードのハッシュ・失敗の回数・version などは返さない）")
	void itemFields() throws Exception {
		long id = user("山田 太郎", "yamada@example.com", roleId, null, null);
		jdbc.update("UPDATE users SET failed_login_count = 3, version = 4 WHERE id = ?", id);
		searchRole(get("/api/users"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].length()").value(6))
				.andExpect(jsonPath("$.data.items[0].id").value(id))
				.andExpect(jsonPath("$.data.items[0].name").value("山田 太郎"))
				.andExpect(jsonPath("$.data.items[0].email").value("yamada@example.com"))
				.andExpect(jsonPath("$.data.items[0].roleName").value("検索テスト権限"))
				.andExpect(jsonPath("$.data.items[0].loanCount").value(0))
				.andExpect(jsonPath("$.data.items[0].locked").value(false))
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.totalPages").value(1));
	}

	@Test
	@DisplayName("権限の名前（roleName）は、そのユーザの権限の名前。権限が違う人が同じページに出ても、混ざらない")
	void roleName() throws Exception {
		long other = role("別の権限");
		user("総務の人", "mix-a@example.com", 1, null, null);
		user("一般社員の人", "mix-b@example.com", 2, null, null);
		user("テスト権限の人", "mix-c@example.com", roleId, null, null);
		user("別の権限の人", "mix-d@example.com", other, null, null);
		search(SOUMU, get("/api/users").param("keyword", "mix-"))
				.andExpect(jsonPath("$.data.items", hasSize(4)))
				.andExpect(jsonPath("$.data.items[?(@.email=='mix-a@example.com')].roleName").value("総務"))
				.andExpect(jsonPath("$.data.items[?(@.email=='mix-b@example.com')].roleName").value("一般社員"))
				.andExpect(jsonPath("$.data.items[?(@.email=='mix-c@example.com')].roleName").value("検索テスト権限"))
				.andExpect(jsonPath("$.data.items[?(@.email=='mix-d@example.com')].roleName").value("別の権限"));
	}

	@Test
	@DisplayName("ユーザが指す権限が削除済みでも、権限の名前を返す（詳細設計 12章 No.7）")
	void deletedRoleName() throws Exception {
		user("山田 太郎", "yamada@example.com", roleId, null, null);
		jdbc.update("UPDATE roles SET deleted_at = NOW() WHERE id = ?", roleId);
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items[0].roleName").value("検索テスト権限"));
	}

	@Test
	@DisplayName("ユーザは、権限の種類・ロック・パスワード未設定・自分自身を問わず対象にする。自分（総務）も出る")
	void everyoneIsTarget() throws Exception {
		user("パスワード未設定", "no-password@example.com", roleId, null, null);
		jdbc.update("UPDATE users SET password_hash = NULL WHERE email = 'no-password@example.com'");
		user("ロック中", "locked@example.com", roleId, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder("パスワード未設定", "ロック中")));
		// 自分（ログインしている総務）も、一覧に出る
		search(SOUMU, get("/api/users").param("roleId", "1"))
				.andExpect(jsonPath("$.data.items[?(@.email=='" + SOUMU + "')]", hasSize(1)));
	}

	@Test
	@DisplayName("0件：200。items は空の配列、totalCount・totalPages は 0")
	void noHit() throws Exception {
		searchRole(get("/api/users"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(0))
				.andExpect(jsonPath("$.data.totalPages").value(0));
	}

	@Test
	@DisplayName("削除されたユーザは出さず、totalCount にも数えない")
	void deletedUser() throws Exception {
		user("残る人", "stay@example.com", roleId, null, null);
		user("削除済みの人", "gone@example.com", roleId, null, LocalDateTime.of(2026, 11, 1, 9, 0));
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items[*].name", contains("残る人")))
				.andExpect(jsonPath("$.data.totalCount").value(1));
		searchRole(get("/api/users").param("keyword", "gone"))
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.totalCount").value(0));
	}

	// ---------------------------------------------------------------- 並び順・ページ

	@Test
	@DisplayName("氏名の昇順。同じ氏名のときは ID の昇順")
	void order() throws Exception {
		// ID の順（入れた順）と、並び順が違うように入れる
		user("うえだ", "c@example.com", roleId, null, null);
		long same2 = user("いとう", "b2@example.com", roleId, null, null);
		user("あおい", "a@example.com", roleId, null, null);
		long same1 = user("いとう", "b1@example.com", roleId, null, null);
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items[*].name", contains("あおい", "いとう", "いとう", "うえだ")))
				// 同じ氏名の2人は、ID の小さいほう（先に作った same2）が先。メールアドレスの順（b1 が先）ではない
				.andExpect(jsonPath("$.data.items[1].id").value(same2))
				.andExpect(jsonPath("$.data.items[2].id").value(same1));
	}

	@Test
	@DisplayName("50件ずつ：51人なら2ページ。1ページ目は50件、2ページ目は1件、最後のページより後ろは空（誤りにしない）")
	void paging() throws Exception {
		for (int i = 1; i <= 51; i++) {
			user(String.format("P%03d", i), String.format("p%03d@example.com", i), roleId, null, null);
		}
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items", hasSize(50)))
				.andExpect(jsonPath("$.data.items[0].name").value("P001"))
				.andExpect(jsonPath("$.data.items[49].name").value("P050"))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.totalCount").value(51))
				.andExpect(jsonPath("$.data.totalPages").value(2));
		searchRole(get("/api/users").param("page", "2"))
				.andExpect(jsonPath("$.data.items[*].name", contains("P051")))
				.andExpect(jsonPath("$.data.page").value(2))
				.andExpect(jsonPath("$.data.totalCount").value(51))
				.andExpect(jsonPath("$.data.totalPages").value(2));
		searchRole(get("/api/users").param("page", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.page").value(3))
				.andExpect(jsonPath("$.data.totalCount").value(51))
				.andExpect(jsonPath("$.data.totalPages").value(2));
	}

	@Test
	@DisplayName("ちょうど50人なら1ページだけ（totalPages は 1）。page=2 は空")
	void exactlyOnePage() throws Exception {
		for (int i = 1; i <= 50; i++) {
			user(String.format("P%03d", i), String.format("p%03d@example.com", i), roleId, null, null);
		}
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items", hasSize(50)))
				.andExpect(jsonPath("$.data.totalPages").value(1));
		searchRole(get("/api/users").param("page", "2"))
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.totalCount").value(50));
	}

	@Test
	@DisplayName("page が int の最大値（2147483647）でも、桁あふれせず 200 で空（詳細設計 12章 No.10）")
	void hugePage() throws Exception {
		user("山田 太郎", "yamada@example.com", roleId, null, null);
		searchRole(get("/api/users").param("page", "2147483647"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.page").value(2147483647))
				.andExpect(jsonPath("$.data.totalCount").value(1));
	}

	// ---------------------------------------------------------------- 絞り込み

	@Test
	@DisplayName("roleId：その権限のユーザだけ。ない権限・削除された権限の ID でも誤りにせず 0件")
	void roleFilter() throws Exception {
		long other = role("別の権限");
		user("検索対象", "target@example.com", roleId, null, null);
		user("別の人", "other@example.com", other, null, null);
		search(SOUMU, get("/api/users").param("roleId", String.valueOf(roleId)))
				.andExpect(jsonPath("$.data.items[*].name", contains("検索対象")));
		search(SOUMU, get("/api/users").param("roleId", String.valueOf(other)))
				.andExpect(jsonPath("$.data.items[*].name", contains("別の人")));
		search(SOUMU, get("/api/users").param("roleId", "999999999"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.totalCount").value(0))
				.andExpect(jsonPath("$.data.totalPages").value(0));
		jdbc.update("UPDATE roles SET deleted_at = NOW() WHERE id = ?", other);
		search(SOUMU, get("/api/users").param("roleId", String.valueOf(other)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].name", contains("別の人")));
	}

	@Test
	@DisplayName("locked=true：ロック中（locked_at が空でない）のユーザだけ。locked=false・指定なしは、ロックの状態で絞らない")
	void lockedFilter() throws Exception {
		user("ロックなし", "free@example.com", roleId, null, null);
		user("ロック中", "locked@example.com", roleId, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		searchRole(get("/api/users").param("locked", "true"))
				.andExpect(jsonPath("$.data.items[*].name", contains("ロック中")))
				.andExpect(jsonPath("$.data.items[0].locked").value(true))
				.andExpect(jsonPath("$.data.totalCount").value(1));
		searchRole(get("/api/users").param("locked", "false"))
				.andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder("ロックなし", "ロック中")))
				.andExpect(jsonPath("$.data.totalCount").value(2));
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder("ロックなし", "ロック中")))
				.andExpect(jsonPath("$.data.totalCount").value(2));
	}

	@Test
	@DisplayName("locked は、Spring が真偽として読める値（True・1 など）も受ける")
	void lockedAsBooleanWords() throws Exception {
		user("ロックなし", "free@example.com", roleId, null, null);
		user("ロック中", "locked@example.com", roleId, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		for (String value : new String[] { "TRUE", "1", "on", "yes" }) {
			searchRole(get("/api/users").param("locked", value))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.items[*].name", contains("ロック中")));
		}
	}

	@Test
	@DisplayName("locked は、false になる読み方（0・off・no・False）も受ける。ロックの状態で絞らない")
	void lockedAsFalseWords() throws Exception {
		user("ロックなし", "free@example.com", roleId, null, null);
		user("ロック中", "locked@example.com", roleId, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		for (String value : new String[] { "0", "off", "no", "False" }) {
			searchRole(get("/api/users").param("locked", value))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder("ロックなし", "ロック中")));
		}
	}

	@Test
	@DisplayName("roleId・locked・keyword を組み合わせると、すべてに合う人だけ（かつ）")
	void combined() throws Exception {
		long other = role("別の権限");
		user("山田 太郎", "yamada1@example.com", roleId, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		user("山田 花子", "yamada2@example.com", roleId, null, null);
		user("山田 次郎", "yamada3@example.com", other, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		user("佐藤 三郎", "sato@example.com", roleId, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		search(SOUMU, get("/api/users").param("roleId", String.valueOf(roleId)).param("locked", "true")
				.param("keyword", "山田"))
				.andExpect(jsonPath("$.data.items[*].name", contains("山田 太郎")))
				.andExpect(jsonPath("$.data.totalCount").value(1));
	}

	// ---------------------------------------------------------------- keyword

	@Nested
	@DisplayName("keyword")
	class Keyword {

		@BeforeEach
		void data() {
			user("山田 太郎", "taro@example.com", roleId, null, null);
			user("鈴木 花子", "yamada-hanako@example.com", roleId, null, null);
			user("Sato Jiro", "JIRO@Example.com", roleId, null, null);
			jdbc.update("UPDATE users SET email = LOWER(email) WHERE role_id = ?", roleId);
		}

		@Test
		@DisplayName("氏名に含まれていれば出る（部分一致）。メールアドレスに含まれていても出る（どちらか）")
		void nameOrEmail() throws Exception {
			// 「山田」は、1人目は氏名、2人目はメールアドレスに含まれる
			searchRole(get("/api/users").param("keyword", "山田"))
					.andExpect(jsonPath("$.data.items[*].name", contains("山田 太郎")));
			searchRole(get("/api/users").param("keyword", "yamada"))
					.andExpect(jsonPath("$.data.items[*].name", contains("鈴木 花子")));
			// 「ro」は、1人目はメールアドレス（taro）、3人目は氏名とメールアドレス（Jiro）に含まれる。2人目は含まない
			searchRole(get("/api/users").param("keyword", "ro"))
					.andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder("山田 太郎", "Sato Jiro")))
					.andExpect(jsonPath("$.data.totalCount").value(2));
			searchRole(get("/api/users").param("keyword", "example.com"))
					.andExpect(jsonPath("$.data.totalCount").value(3));
		}

		@Test
		@DisplayName("大文字・小文字を区別しない（氏名もメールアドレスも）")
		void caseInsensitive() throws Exception {
			searchRole(get("/api/users").param("keyword", "SATO"))
					.andExpect(jsonPath("$.data.items[*].name", contains("Sato Jiro")));
			searchRole(get("/api/users").param("keyword", "sato jiro"))
					.andExpect(jsonPath("$.data.items[*].name", contains("Sato Jiro")));
			searchRole(get("/api/users").param("keyword", "Jiro@EXAMPLE"))
					.andExpect(jsonPath("$.data.items[*].name", contains("Sato Jiro")));
		}

		@Test
		@DisplayName("前後の空白（全角も）を取り除いて探す。空白だけ・空は、条件にしない（誤りにしない）")
		void trimmed() throws Exception {
			searchRole(get("/api/users").param("keyword", "  sato  "))
					.andExpect(jsonPath("$.data.items[*].name", contains("Sato Jiro")));
			searchRole(get("/api/users").param("keyword", "　sato　"))
					.andExpect(jsonPath("$.data.items[*].name", contains("Sato Jiro")));
			searchRole(get("/api/users").param("keyword", "   "))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.totalCount").value(3));
			searchRole(get("/api/users").param("keyword", "　　"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.totalCount").value(3));
			searchRole(get("/api/users").param("keyword", ""))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.totalCount").value(3));
		}

		@Test
		@DisplayName("合う人がいなければ 200 で 0件")
		void noMatch() throws Exception {
			searchRole(get("/api/users").param("keyword", "zzz"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.items", hasSize(0)))
					.andExpect(jsonPath("$.data.totalCount").value(0))
					.andExpect(jsonPath("$.data.totalPages").value(0));
		}

		@Test
		@DisplayName("100文字ちょうどは 200、前後の空白を取り除いた後が100文字でも 200、101文字は 400")
		void length() throws Exception {
			searchRole(get("/api/users").param("keyword", "a".repeat(100))).andExpect(status().isOk());
			searchRole(get("/api/users").param("keyword", "　" + "a".repeat(100) + " ")).andExpect(status().isOk());
			searchRole(get("/api/users").param("keyword", "a".repeat(101)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value("入力内容に誤りがあります。"))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
	}

	@Nested
	@DisplayName("keyword の特別な文字（% _ !）は、ふつうの文字として探す")
	class SpecialCharacters {

		@BeforeEach
		void data() {
			user("50%OFF", "off@example.com", roleId, null, null);
			user("5000円", "yen@example.com", roleId, null, null);
			user("a_b", "under@example.com", roleId, null, null);
			user("axb", "plain@example.com", roleId, null, null);
			user("Wow!", "bang@example.com", roleId, null, null);
			user("Wowx", "wowx@example.com", roleId, null, null);
		}

		@Test
		@DisplayName("%：「50%」は「50%OFF」だけ（「5000円」は出ない）。「%」だけでも全員は出ない")
		void percent() throws Exception {
			searchRole(get("/api/users").param("keyword", "50%"))
					.andExpect(jsonPath("$.data.items[*].name", contains("50%OFF")));
			searchRole(get("/api/users").param("keyword", "%"))
					.andExpect(jsonPath("$.data.items[*].name", contains("50%OFF")));
		}

		@Test
		@DisplayName("_：「a_b」は「a_b」だけ（「axb」は出ない）。「_」だけでも全員は出ない")
		void underscore() throws Exception {
			searchRole(get("/api/users").param("keyword", "a_b"))
					.andExpect(jsonPath("$.data.items[*].name", contains("a_b")));
			searchRole(get("/api/users").param("keyword", "_"))
					.andExpect(jsonPath("$.data.items[*].name", contains("a_b")));
		}

		@Test
		@DisplayName("!：「w!」は「Wow!」だけ（打ち消しの印にしている ! も、ふつうの文字）")
		void bang() throws Exception {
			searchRole(get("/api/users").param("keyword", "w!"))
					.andExpect(jsonPath("$.data.items[*].name", contains("Wow!")));
			searchRole(get("/api/users").param("keyword", "!"))
					.andExpect(jsonPath("$.data.items[*].name", contains("Wow!")));
		}

		@Test
		@DisplayName("メールアドレスの _ も、ふつうの文字（「under」の人のメールアドレスで探す）")
		void emailUnderscore() throws Exception {
			user("名前なし", "first_last@example.com", roleId, null, null);
			user("名前なし2", "firstXlast@example.com", roleId, null, null);
			searchRole(get("/api/users").param("keyword", "first_last"))
					.andExpect(jsonPath("$.data.items[*].name", contains("名前なし")));
		}
	}

	// ---------------------------------------------------------------- loanCount

	@Test
	@DisplayName("借りている備品の数：返却日が空で取り消されていない貸出だけ数える。返却済み・取り消し・ほかの人の貸出は数えない。借りていなければ 0")
	void loanCount() throws Exception {
		long two = user("2つ借りている", "two@example.com", roleId, null, null);
		long one = user("1つ借りている", "one@example.com", roleId, null, null);
		long none = user("借りていない", "none@example.com", roleId, null, null);
		long past = user("返した人", "past@example.com", roleId, null, null);
		loan(two, null, null);
		loan(two, null, null);
		loan(one, null, null);
		loan(two, java.time.LocalDate.of(2026, 11, 20), null); // 返却済み（数えない）
		loan(past, java.time.LocalDate.of(2026, 11, 20), null); // 返却済みだけ
		loan(past, null, LocalDateTime.of(2026, 11, 21, 9, 0)); // 取り消し（数えない）
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items", hasSize(4)))
				.andExpect(jsonPath("$.data.items[?(@.id==" + two + ")].loanCount").value(2))
				.andExpect(jsonPath("$.data.items[?(@.id==" + one + ")].loanCount").value(1))
				.andExpect(jsonPath("$.data.items[?(@.id==" + none + ")].loanCount").value(0))
				.andExpect(jsonPath("$.data.items[?(@.id==" + past + ")].loanCount").value(0));
	}

	@Test
	@DisplayName("借りている備品の数は、ページに出る人だけでなく、その人の貸出を数える（ほかのページの人の貸出が混ざらない）")
	void loanCountPerPage() throws Exception {
		for (int i = 1; i <= 51; i++) {
			user(String.format("P%03d", i), String.format("p%03d@example.com", i), roleId, null, null);
		}
		long last = jdbc.queryForObject("SELECT id FROM users WHERE email = 'p051@example.com'", Long.class);
		long first = jdbc.queryForObject("SELECT id FROM users WHERE email = 'p001@example.com'", Long.class);
		loan(last, null, null);
		loan(last, null, null);
		loan(first, null, null);
		searchRole(get("/api/users"))
				.andExpect(jsonPath("$.data.items[0].loanCount").value(1))
				.andExpect(jsonPath("$.data.items[1].loanCount").value(0));
		searchRole(get("/api/users").param("page", "2"))
				.andExpect(jsonPath("$.data.items[0].name").value("P051"))
				.andExpect(jsonPath("$.data.items[0].loanCount").value(2));
	}

	// ---------------------------------------------------------------- ② 入力の誤り（400）

	@ParameterizedTest
	@ValueSource(strings = { "roleId=abc", "roleId=1.5", "roleId=99999999999999999999", "locked=abc", "locked=2",
			"page=abc", "page=1.5", "page=2147483648", "page=0", "page=-1" })
	@DisplayName("決まった形でない条件：400「入力内容に誤りがあります。」。errors は null")
	void invalid(String query) throws Exception {
		String[] pair = query.split("=", 2);
		search(SOUMU, get("/api/users").param(pair[0], pair[1]))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value("入力内容に誤りがあります。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("エラーの順番：ログインしていなければ、型に直せない条件・page が 0 でも 401（ログインの確認が先。4章の手順1）")
	void notLoggedInBeforeEverything() throws Exception {
		for (String query : new String[] { "roleId=abc", "locked=abc", "page=abc", "page=0" }) {
			String[] pair = query.split("=", 2);
			mockMvc.perform(get("/api/users").param(pair[0], pair[1]))
					.andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.message").value("ログインしてください。"));
		}
	}

	@Test
	@DisplayName("エラーの順番：roleId・locked・page が型に直せないときは、USER_VIEW がない人にも 400（型の変換が権限の確認より先）")
	void typeErrorBeforeAuthorization() throws Exception {
		search(IPPAN, get("/api/users").param("roleId", "abc")).andExpect(status().isBadRequest());
		search(IPPAN, get("/api/users").param("locked", "abc")).andExpect(status().isBadRequest());
		search(IPPAN, get("/api/users").param("page", "abc")).andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("エラーの順番：keyword が101文字・page が 0 のときは、USER_VIEW がない人には 403（権限の確認が of の確認より先）")
	void authorizationBeforeRestInDto() throws Exception {
		search(IPPAN, get("/api/users").param("keyword", "a".repeat(101))).andExpect(status().isForbidden());
		search(IPPAN, get("/api/users").param("page", "0")).andExpect(status().isForbidden());
	}

	// ---------------------------------------------------------------- 読むだけ

	@Test
	@DisplayName("読むだけ：呼んでも、ユーザ・貸出履歴は変わらない")
	void readOnly() throws Exception {
		long id = user("山田 太郎", "yamada@example.com", roleId, null, null);
		loan(id, null, null);
		String before = snapshot();
		searchRole(get("/api/users")).andExpect(status().isOk());
		searchRole(get("/api/users").param("keyword", "yamada").param("locked", "true")).andExpect(status().isOk());
		org.assertj.core.api.Assertions.assertThat(snapshot()).isEqualTo(before);
	}

	// ---------------------------------------------------------------- テストのデータを入れる道具

	/** 総務で呼ぶ。その権限（{@link #roleId}）のユーザだけに絞る */
	ResultActions searchRole(MockHttpServletRequestBuilder request) throws Exception {
		return search(SOUMU, request.param("roleId", String.valueOf(roleId)));
	}

	ResultActions search(String email, MockHttpServletRequestBuilder request) throws Exception {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
		return mockMvc.perform(request.with(authentication(new UsernamePasswordAuthenticationToken(
				new LoginUser(userId, LocalDateTime.now()), null, List.of()))));
	}

	/** 権限項目を持たない権限を作り、ID を返す */
	long role(String name) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())", name);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** ユーザを1人入れ、ID を返す（lockedAt・deletedAt が null なら、ロックされていない・削除されていない） */
	long user(String name, String email, long roleId, LocalDateTime lockedAt, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, locked_at, deleted_at, created_at, updated_at)"
				+ " VALUES (?, ?, ?, 'x', ?, ?, ?, NOW(), NOW())", "U" + Integer.toHexString(email.hashCode()), name, email,
				roleId, lockedAt, deletedAt);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** 貸出履歴を1つ入れる（備品も1つ入れる）。returnedOn・deletedAt が null なら、借りている */
	void loan(long userId, java.time.LocalDate returnedOn, LocalDateTime deletedAt) {
		String managementNo = "UT" + System.nanoTime();
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at)"
				+ " VALUES (?, 1, 'MANAGED', NOW(), NOW())", managementNo);
		long equipmentId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, deleted_at, created_at, updated_at)"
				+ " VALUES (?, ?, '2026-11-01', ?, ?, NOW(), NOW())", equipmentId, userId, returnedOn, deletedAt);
	}

	long count(String sql) {
		return jdbc.queryForObject(sql, Long.class);
	}

	/** ユーザと貸出履歴の中身を、1つの文字にまとめる（読むだけかを確かめるため） */
	String snapshot() {
		return jdbc.queryForList("SELECT * FROM users ORDER BY id").toString()
				+ jdbc.queryForList("SELECT * FROM loans ORDER BY id");
	}
}

package jp.co.highjunk.equipment.api.user.search.itemlist;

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

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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
 * G-07 借用者の候補を探す（API設計 3.7、詳細設計 user/G-07_借用者の候補を探す.md）のテスト。
 * ユーザ・権限は、テストごとに入れて、終わったら元に戻す（@Transactional。テスト方針 4章）。
 * 最初のデータ（V2）の権限は 1 総務（LOAN_MANAGE を持つ）・2 一般社員（持たない）。開発用のユーザ（common.md 4章）の
 * 総務 soumu@example.com・一般社員 ippan@example.com と、最初の総務が、もともとデータベースにいる。
 * G-07 は権限で絞れないので、もともといるユーザに影響されないよう、中身を確かめるテストは、そのテストで入れたユーザだけに
 * 当たる keyword（{@link #TAG} など、ほかに無い文字）で絞って確かめる。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("G-07 借用者の候補を探す")
class UserSearchItemListApiTest {

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	/** このテストで入れるユーザの氏名・メールアドレスに入れる、ほかに無い文字（これで絞る） */
	static final String TAG = "zq7candidate";

	static final String URL = "/api/users/options";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	// ---------------------------------------------------------------- ③ ログイン・④ 権限

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。data・errors は null")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get(URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("LOAN_MANAGE がない（一般社員）：403「この操作を行う権限がありません。」。data・errors は null")
	void withoutLoanManage() throws Exception {
		search(IPPAN, get(URL).param("keyword", TAG))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("権限項目が1つもない権限の人も 403。LOAN_MANAGE 以外（ユーザを見る・自分の貸出・貸出履歴を見るなど）だけの人も 403")
	void withoutLoanManageInOtherRoles() throws Exception {
		long none = role("権限なし");
		user("権限なし太郎", "no-permission@example.com", none, null, null);
		search("no-permission@example.com", get(URL))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));

		long others = role("ほかの権限だけ");
		for (String code : new String[] { "USER_VIEW", "LOAN_SELF", "LOAN_HISTORY_VIEW", "EQUIPMENT_VIEW" }) {
			jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", others, code);
		}
		user("ほかの権限太郎", "others@example.com", others, null, null);
		search("others@example.com", get(URL))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	@Test
	@DisplayName("LOAN_MANAGE を持つ権限（総務）なら 200。LOAN_MANAGE だけを持つ権限でも 200")
	void withLoanManage() throws Exception {
		long only = role("貸出だけ");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'LOAN_MANAGE')", only);
		user("貸出の人", "loan-only@example.com", only, null, null);
		search(SOUMU, get(URL)).andExpect(status().isOk());
		search("loan-only@example.com", get(URL)).andExpect(status().isOk());
	}

	// ---------------------------------------------------------------- ① 成功

	@Test
	@DisplayName("200「処理が正常に完了しました。」。data は配列（オブジェクトではない）。errors は null")
	void shape() throws Exception {
		user("山田 " + TAG, TAG + "-a@example.com", 2, null, null);
		search(SOUMU, get(URL).param("keyword", TAG))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data").isArray())
				.andExpect(jsonPath("$.data", hasSize(1)))
				.andExpect(jsonPath("$.data[0].email").value(TAG + "-a@example.com"));
	}

	@Test
	@DisplayName("1件は id・name・email の3項目だけ（権限・ロックの状態・version・パスワード関係は返さない）。値は users のとおり")
	void itemFields() throws Exception {
		long id = user("山田 " + TAG, TAG + "-a@example.com", 2, null, null);
		jdbc.update("UPDATE users SET failed_login_count = 3, version = 4 WHERE id = ?", id);
		search(SOUMU, get(URL).param("keyword", TAG))
				.andExpect(jsonPath("$.data[0].length()").value(3))
				.andExpect(jsonPath("$.data[0].id").value(id))
				.andExpect(jsonPath("$.data[0].name").value("山田 " + TAG))
				.andExpect(jsonPath("$.data[0].email").value(TAG + "-a@example.com"));
	}

	@Test
	@DisplayName("0件：200。data は空の配列（[]）")
	void noHit() throws Exception {
		search(SOUMU, get(URL).param("keyword", TAG + "-nobody"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").isArray())
				.andExpect(jsonPath("$.data", hasSize(0)));
	}

	@Test
	@DisplayName("/api/users/options は、G-02（/api/users/{id}）ではなく G-07 に届く（候補の配列が返る）")
	void routedToG07() throws Exception {
		user("山田 " + TAG, TAG + "-a@example.com", 2, null, null);
		search(SOUMU, get(URL).param("keyword", TAG))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].email").value(TAG + "-a@example.com"));
	}

	@Test
	@DisplayName("削除されたユーザは出さない（氏名だけに当たる keyword でも、メールアドレスだけに当たる keyword でも）。生きている人は出る")
	void deletedUser() throws Exception {
		LocalDateTime deleted = LocalDateTime.of(2026, 11, 1, 9, 0);
		// 氏名だけに当たる keyword（メールアドレスには入っていない）
		user("残る人 " + TAG + "名前だけの目印", TAG + "-stay1@example.com", 2, null, null);
		user("削除済みの人 " + TAG + "名前だけの目印", TAG + "-gone1@example.com", 2, null, deleted);
		search(SOUMU, get(URL).param("keyword", "名前だけの目印"))
				.andExpect(jsonPath("$.data[*].email", contains(TAG + "-stay1@example.com")));
		// メールアドレスだけに当たる keyword（氏名には入っていない）
		user("残る人2", "mailonly-" + TAG + "-stay2@example.com", 2, null, null);
		user("削除済みの人2", "mailonly-" + TAG + "-gone2@example.com", 2, null, deleted);
		search(SOUMU, get(URL).param("keyword", "mailonly-" + TAG))
				.andExpect(jsonPath("$.data[*].email", contains("mailonly-" + TAG + "-stay2@example.com")));
	}

	@Test
	@DisplayName("権限の種類・ロック・パスワード未設定を問わず、削除されていない人は全員が候補。自分（ログインしている総務）も出る")
	void everyoneIsTarget() throws Exception {
		user("総務の人 " + TAG, TAG + "-soumu@example.com", 1, null, null);
		user("一般の人 " + TAG, TAG + "-ippan@example.com", 2, null, null);
		user("ロック中 " + TAG, TAG + "-locked@example.com", 2, LocalDateTime.of(2026, 11, 1, 9, 0), null);
		user("未設定 " + TAG, TAG + "-nopass@example.com", 2, null, null);
		jdbc.update("UPDATE users SET password_hash = NULL WHERE email = ?", TAG + "-nopass@example.com");
		search(SOUMU, get(URL).param("keyword", TAG))
				.andExpect(jsonPath("$.data[*].email", containsInAnyOrder(TAG + "-soumu@example.com",
						TAG + "-ippan@example.com", TAG + "-locked@example.com", TAG + "-nopass@example.com")));
		// 自分（ログインしている総務）も出る
		search(SOUMU, get(URL).param("keyword", "soumu@example.com"))
				.andExpect(jsonPath("$.data[?(@.email=='" + SOUMU + "')]", hasSize(1)));
	}

	// ---------------------------------------------------------------- keyword

	@Nested
	@DisplayName("keyword")
	class Keyword {

		@Test
		@DisplayName("氏名に含まれていれば出る（部分一致）")
		void byName() throws Exception {
			user("田中 一郎 " + TAG, "aaa-" + TAG + "@example.com", 2, null, null);
			user("鈴木 二郎 " + TAG, "bbb-" + TAG + "@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "一郎 " + TAG))
					.andExpect(jsonPath("$.data[*].name", contains("田中 一郎 " + TAG)));
			search(SOUMU, get(URL).param("keyword", "郎 " + TAG))
					.andExpect(jsonPath("$.data[*].name", containsInAnyOrder("田中 一郎 " + TAG, "鈴木 二郎 " + TAG)));
		}

		@Test
		@DisplayName("メールアドレスに含まれていても出る（氏名かメールアドレスの、どちらか）")
		void byEmail() throws Exception {
			user("名前に目印なし", TAG + "-only-email@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "only-email@exam"))
					.andExpect(jsonPath("$.data[*].name", contains("名前に目印なし")));
		}

		@Test
		@DisplayName("大文字・小文字を区別しない：氏名が大文字まじりでも、keyword が大文字でも探せる（メールアドレスは小文字で保存）")
		void caseInsensitive() throws Exception {
			user("ABCdef " + TAG, TAG + "-case@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "abcDEF " + TAG))
					.andExpect(jsonPath("$.data[*].name", contains("ABCdef " + TAG)));
			search(SOUMU, get(URL).param("keyword", TAG.toUpperCase() + "-CASE@EXAMPLE.COM"))
					.andExpect(jsonPath("$.data[*].email", contains(TAG + "-case@example.com")));
		}

		@Test
		@DisplayName("前後の空白（全角も）を取り除いて探す")
		void stripped() throws Exception {
			user("山田 " + TAG, TAG + "-a@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "  " + TAG + "　"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data[*].email", contains(TAG + "-a@example.com")));
			// 前後の空白は取るが、中の空白は残す（「山田 TAG」の間の空白が、そのまま使われて当たる）
			search(SOUMU, get(URL).param("keyword", " 山田 " + TAG + " "))
					.andExpect(jsonPath("$.data[*].email", contains(TAG + "-a@example.com")));
			// 中の空白が違えば（空白なし）、当たらない
			search(SOUMU, get(URL).param("keyword", "山田" + TAG))
					.andExpect(jsonPath("$.data", hasSize(0)));
		}

		@Test
		@DisplayName("空・空白だけ・指定なしは、条件にしない（誤りにしない）。先頭から20件を、氏名の順で返す")
		void emptyIsNoCondition() throws Exception {
			// もともといる人と合わせて、20件を超えるようにする
			for (int i = 1; i <= 25; i++) {
				user(String.format("N%02d %s", i, TAG), String.format("%s-n%02d@example.com", TAG, i), 2, null, null);
			}
			// 氏名の順で先頭に来る名前の、削除されたユーザを入れる（keyword なしでも、削除済みは出ない）
			user("0000削除済み " + TAG, TAG + "-gone0@example.com", 2, null, LocalDateTime.of(2026, 11, 1, 9, 0));
			List<Long> expected = jdbc.queryForList(
					"SELECT id FROM users WHERE deleted_at IS NULL ORDER BY name, id LIMIT 20", Long.class);
			for (MockHttpServletRequestBuilder request : List.of(get(URL), get(URL).param("keyword", ""),
					get(URL).param("keyword", "   "), get(URL).param("keyword", "　 　"))) {
				search(SOUMU, request)
						.andExpect(status().isOk())
						.andExpect(jsonPath("$.data", hasSize(20)))
						.andExpect(jsonPath("$.data[?(@.email=='" + TAG + "-gone0@example.com')]", hasSize(0)))
						.andExpect(jsonPath("$.data[*].id", contains(
								expected.stream().map(Long::intValue).toArray(Integer[]::new))));
			}
			Assertions.assertThat(expected).hasSize(20);
		}

		@Test
		@DisplayName("100文字ちょうどは 200。前後の空白を取り除いた後が100文字でも 200")
		void maxLength() throws Exception {
			// 100文字のメールアドレスの人を入れて、100文字の keyword で当たることまで確かめる（氏名の列は100文字に足りない）
			String email100 = TAG + "-max-" + "x".repeat(100 - (TAG + "-max-").length() - "@e.com".length()) + "@e.com";
			Assertions.assertThat(email100).hasSize(100);
			user("百文字の人", email100, 2, null, null);
			search(SOUMU, get(URL).param("keyword", email100))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data[*].email", contains(email100)));
			search(SOUMU, get(URL).param("keyword", " " + email100 + "　"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data[*].email", contains(email100)));
		}

		@Test
		@DisplayName("101文字は 400「入力内容に誤りがあります。」。errors・data は null")
		void tooLong() throws Exception {
			search(SOUMU, get(URL).param("keyword", "a".repeat(101)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value("入力内容に誤りがあります。"))
					.andExpect(jsonPath("$.data").value(nullValue()))
					.andExpect(jsonPath("$.errors").value(nullValue()));
			search(SOUMU, get(URL).param("keyword", "あ".repeat(101))).andExpect(status().isBadRequest());
		}
	}

	@Nested
	@DisplayName("keyword の % _ ! は、ふつうの文字として探す")
	class SpecialCharacters {

		@Test
		@DisplayName("%：「50%」は「50%OFF」だけ（「5000円」は出ない）。「%」だけでも全員は出ない")
		void percent() throws Exception {
			user("50%OFF " + TAG, TAG + "-p1@example.com", 2, null, null);
			user("5000円 " + TAG, TAG + "-p2@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "50%"))
					.andExpect(jsonPath("$.data[?(@.email=='" + TAG + "-p1@example.com')]", hasSize(1)))
					.andExpect(jsonPath("$.data[?(@.email=='" + TAG + "-p2@example.com')]", hasSize(0)));
			search(SOUMU, get(URL).param("keyword", "%"))
					.andExpect(jsonPath("$.data[?(@.email=='" + TAG + "-p1@example.com')]", hasSize(1)))
					.andExpect(jsonPath("$.data[?(@.email=='" + TAG + "-p2@example.com')]", hasSize(0)));
		}

		@Test
		@DisplayName("_：「a_b」は「a_b」だけ（「axb」は出ない）。「_」だけでも全員は出ない")
		void underscore() throws Exception {
			user("a_b " + TAG, TAG + "-u1@example.com", 2, null, null);
			user("axb " + TAG, TAG + "-u2@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "a_b " + TAG))
					.andExpect(jsonPath("$.data[*].email", contains(TAG + "-u1@example.com")));
			search(SOUMU, get(URL).param("keyword", "_"))
					.andExpect(jsonPath("$.data[?(@.email=='" + TAG + "-u1@example.com')]", hasSize(1)))
					.andExpect(jsonPath("$.data[?(@.email=='" + TAG + "-u2@example.com')]", hasSize(0)));
		}

		@Test
		@DisplayName("!：「a!b」は「a!b」だけ（打ち消しの印にしている文字も、ふつうの文字として探せる）")
		void exclamation() throws Exception {
			user("a!b " + TAG, TAG + "-e1@example.com", 2, null, null);
			user("ab " + TAG, TAG + "-e2@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "a!b " + TAG))
					.andExpect(jsonPath("$.data[*].email", contains(TAG + "-e1@example.com")));
		}

		@Test
		@DisplayName("メールアドレスの _ も、ふつうの文字として探す（「a_b@」は「a_b@」だけ）")
		void underscoreInEmail() throws Exception {
			user("メール1 " + TAG, "a_b-" + TAG + "@example.com", 2, null, null);
			user("メール2 " + TAG, "axb-" + TAG + "@example.com", 2, null, null);
			search(SOUMU, get(URL).param("keyword", "a_b-" + TAG))
					.andExpect(jsonPath("$.data[*].name", contains("メール1 " + TAG)));
		}
	}

	// ---------------------------------------------------------------- 並び順・件数

	@Test
	@DisplayName("氏名の昇順。同じ氏名のときは ID の昇順（メールアドレスの順ではない）")
	void order() throws Exception {
		// ID の順（入れた順）と、並び順が違うように入れる
		user("うえだ", "c-" + TAG + "@example.com", 2, null, null);
		long same2 = user("いとう", "b2-" + TAG + "@example.com", 2, null, null);
		user("あおい", "a-" + TAG + "@example.com", 2, null, null);
		long same1 = user("いとう", "b1-" + TAG + "@example.com", 2, null, null);
		search(SOUMU, get(URL).param("keyword", TAG))
				.andExpect(jsonPath("$.data[*].name", contains("あおい", "いとう", "いとう", "うえだ")))
				// 同じ氏名の2人は、ID の小さいほう（先に作った same2）が先。メールアドレスの順（b1 が先）ではない
				.andExpect(jsonPath("$.data[1].id").value(same2))
				.andExpect(jsonPath("$.data[2].id").value(same1));
	}

	@Test
	@DisplayName("最大20件：21人に当たるときは、氏名の順の先頭20件（21人目は出ない）。ちょうど20人なら20件、19人なら19件")
	void limit() throws Exception {
		for (int i = 1; i <= 21; i++) {
			user(String.format("L%02d", i), String.format("%s-l%02d@example.com", TAG, i), 2, null, null);
		}
		search(SOUMU, get(URL).param("keyword", TAG))
				.andExpect(jsonPath("$.data", hasSize(20)))
				.andExpect(jsonPath("$.data[0].name").value("L01"))
				.andExpect(jsonPath("$.data[19].name").value("L20"))
				.andExpect(jsonPath("$.data[?(@.name=='L21')]", hasSize(0)));
		// テストの中で、同じ SQL を同じ値で2回呼ぶと、MyBatis が1回目の結果を覚えていて返す（同じトランザクションの中だけ）。
		// データを変えたあとは、同じ人に当たる別の keyword にして、読み直させる
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE email = ?", TAG + "-l21@example.com");
		search(SOUMU, get(URL).param("keyword", TAG + "-l"))
				.andExpect(jsonPath("$.data", hasSize(20)))
				.andExpect(jsonPath("$.data[19].name").value("L20"));
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE email = ?", TAG + "-l20@example.com");
		search(SOUMU, get(URL).param("keyword", TAG + "-"))
				.andExpect(jsonPath("$.data", hasSize(19)))
				.andExpect(jsonPath("$.data[18].name").value("L19"));
	}

	@Test
	@DisplayName("ページ分けはしない：page を付けても使わない（200。先頭20件のまま）")
	void noPaging() throws Exception {
		for (int i = 1; i <= 21; i++) {
			user(String.format("G%02d", i), String.format("%s-g%02d@example.com", TAG, i), 2, null, null);
		}
		search(SOUMU, get(URL).param("keyword", TAG).param("page", "2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(20)))
				.andExpect(jsonPath("$.data[0].name").value("G01"));
	}

	// ---------------------------------------------------------------- エラーの順番

	@Test
	@DisplayName("エラーの順番：ログインしていなければ、keyword が101文字でも 401（ログインの確認が先）")
	void notLoggedInBeforeRestInDto() throws Exception {
		mockMvc.perform(get(URL).param("keyword", "a".repeat(101)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"));
	}

	@Test
	@DisplayName("エラーの順番：keyword が101文字でも、LOAN_MANAGE がない人には 403（権限の確認が先。9章）")
	void authorizationBeforeRestInDto() throws Exception {
		search(IPPAN, get(URL).param("keyword", "a".repeat(101)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	// ---------------------------------------------------------------- 読むだけ

	@Test
	@DisplayName("読むだけ：呼んでも、ユーザは変わらない")
	void readOnly() throws Exception {
		user("山田 " + TAG, TAG + "-a@example.com", 2, null, null);
		String before = snapshot();
		search(SOUMU, get(URL)).andExpect(status().isOk());
		search(SOUMU, get(URL).param("keyword", TAG)).andExpect(status().isOk());
		Assertions.assertThat(snapshot()).isEqualTo(before);
	}

	// ---------------------------------------------------------------- テストのデータを入れる道具

	ResultActions search(String email, MockHttpServletRequestBuilder request) throws Exception {
		List<Long> ids = jdbc.queryForList("SELECT id FROM users WHERE email = ?", Long.class, email);
		Assertions.assertThat(ids).as("ログインに使うユーザ（%s）がデータベースにいない", email).hasSize(1);
		long userId = ids.get(0);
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

	/** ユーザの中身を、1つの文字にまとめる（読むだけかを確かめるため） */
	String snapshot() {
		return jdbc.queryForList("SELECT * FROM users ORDER BY id").toString();
	}
}

package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;

/**
 * B-05 借りられる備品を探す（詳細設計 equipment/mine/B-05_借りられる備品を探す.md）のテスト。
 * 期待する結果は、実装ではなく、設計書（2〜10・12章）から決めた。書き込みは、テストが終わるたびに元に戻す（@Transactional）。
 * 備品の数が決まった値になるよう、多くのテストは、そのテストだけの種別を作って、その種別で絞る。
 * 一般社員 ippan@example.com・総務 soumu@example.com は、どちらも LOAN_SELF を持つ。
 */
@DisplayName("B-05 借りられる備品を探す")
class EquipmentMineSearchAvailableItemApiTest extends EquipmentMineApiTestBase {

	static final String URL = "/api/me/available-equipment";

	/** テストは1つのまとまり（トランザクション）の中で動くので、MyBatis が前に読んだ結果を覚えている。同じ条件で読み直すときは、間に捨てる */
	@Autowired
	SqlSessionTemplate sqlSession;

	// ---------- 認証・認可（10章） ----------

	@Test
	@DisplayName("ログインしていない：401")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get(URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("LOAN_SELF がない：403")
	void noPermission() throws Exception {
		long userId = insertUser("nopermission@example.com", insertRoleWithoutPermission());
		mockMvc.perform(get(URL).with(loginAs(userId)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("一般社員も総務も呼べて、だれが呼んでも同じ結果（ログインしている人の ID は使わない）")
	void sameForEveryone() throws Exception {
		long category = category("同じ結果", "Q");
		equipment("ZB001", "MANAGED", category, "A社", "m1", null);
		long lent = equipment("ZB002", "MANAGED", category, "A社", "m2", null);
		loan(lent, userId(IPPAN), LocalDate.now(clock), null, null);

		String ippan = body(search(IPPAN, "?categoryId=" + category));
		sqlSession.clearCache();
		String soumu = body(search(SOUMU, "?categoryId=" + category));
		assertThat(soumu).isEqualTo(ippan);
		search(SOUMU, "?categoryId=" + category).andExpect(status().isOk()).andExpect(jsonPath("$.data.items", hasSize(1)));
	}

	// ---------- 成功（3.1） ----------

	@Test
	@DisplayName("成功：200。items の1件は 9つの項目だけ（備品のID・管理番号・種別・メーカー・モデル・サイズ・解像度・昇降・ピボット）。ページ分けの形は page・size・totalCount・totalPages")
	void success() throws Exception {
		long category = category("Q専用モニター", "Q");
		long id = equipment("ZB010", "MANAGED", category, "EIZO", "FlexScan EV2485", null);
		jdbc.update("UPDATE equipment SET size = '24.1インチ', resolution = '1920×1200', height_adjustable = TRUE, pivot = FALSE"
				+ " WHERE id = ?", id);

		search(IPPAN, "?categoryId=" + category)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data", aMapWithSize(5)))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(20))
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.totalPages").value(1))
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0]", aMapWithSize(9)))
				.andExpect(jsonPath("$.data.items[0].equipmentId").value(id))
				.andExpect(jsonPath("$.data.items[0].managementNo").value("ZB010"))
				.andExpect(jsonPath("$.data.items[0].categoryName").value("Q専用モニター"))
				.andExpect(jsonPath("$.data.items[0].maker").value("EIZO"))
				.andExpect(jsonPath("$.data.items[0].model").value("FlexScan EV2485"))
				.andExpect(jsonPath("$.data.items[0].size").value("24.1インチ"))
				.andExpect(jsonPath("$.data.items[0].resolution").value("1920×1200"))
				.andExpect(jsonPath("$.data.items[0].heightAdjustable").value(true))
				.andExpect(jsonPath("$.data.items[0].pivot").value(false));
	}

	@Test
	@DisplayName("入っていない項目は null で返る（メーカー・モデル・サイズ・解像度、昇降・ピボットの未設定）。項目そのものはなくならない")
	void nullFields() throws Exception {
		long category = category("未設定", "Q");
		equipment("ZB020", "MANAGED", category, null, null, null);

		search(IPPAN, "?categoryId=" + category)
				.andExpect(jsonPath("$.data.items[0]", aMapWithSize(9)))
				.andExpect(jsonPath("$.data.items[0].maker").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].model").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].size").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].resolution").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].heightAdjustable").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].pivot").value(nullValue()));
	}

	@Test
	@DisplayName("昇降・ピボットは、true（あり）・false（なし）・null（未設定）を、そのまま返す")
	void booleanSpecs() throws Exception {
		long category = category("昇降", "Q");
		long a = equipment("ZB021", "MANAGED", category, null, null, null);
		long b = equipment("ZB022", "MANAGED", category, null, null, null);
		jdbc.update("UPDATE equipment SET height_adjustable = TRUE, pivot = TRUE WHERE id = ?", a);
		jdbc.update("UPDATE equipment SET height_adjustable = FALSE, pivot = FALSE WHERE id = ?", b);

		search(IPPAN, "?categoryId=" + category)
				.andExpect(jsonPath("$.data.items[0].heightAdjustable").value(true))
				.andExpect(jsonPath("$.data.items[0].pivot").value(true))
				.andExpect(jsonPath("$.data.items[1].heightAdjustable").value(false))
				.andExpect(jsonPath("$.data.items[1].pivot").value(false));
	}

	@Test
	@DisplayName("借りられる備品がない：200。items は空の配列、totalCount・totalPages は 0")
	void noBorrowable() throws Exception {
		long category = category("空", "Q");

		search(IPPAN, "?categoryId=" + category)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(20))
				.andExpect(jsonPath("$.data.totalCount").value(0))
				.andExpect(jsonPath("$.data.totalPages").value(0));
	}

	// ---------- 出す備品・出さない備品（5章 No.1〜3） ----------

	@Test
	@DisplayName("出すのは、管理中で、削除されておらず、貸出中でない備品だけ。廃棄・不明・削除済み・貸出中（自分・ほかの人）は出ない")
	void onlyBorrowable() throws Exception {
		long category = category("借りられる", "Q");
		equipment("ZB030", "MANAGED", category, null, null, null);
		equipment("ZB031", "DISPOSED", category, null, null, null);
		equipment("ZB032", "MISSING", category, null, null, null);
		long deleted = equipment("ZB033", "MANAGED", category, null, null, null);
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", deleted);
		long lentToOther = equipment("ZB034", "MANAGED", category, null, null, null);
		loan(lentToOther, userId(SOUMU), LocalDate.now(clock), null, null);
		long lentToMe = equipment("ZB035", "MANAGED", category, null, null, null);
		loan(lentToMe, userId(IPPAN), LocalDate.now(clock), null, null);

		search(IPPAN, "?categoryId=" + category)
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB030")))
				.andExpect(jsonPath("$.data.totalCount").value(1));
	}

	@Test
	@DisplayName("返却済み・取り消された貸出履歴だけの備品は、貸出中ではないので出る。返却済みの行と貸出中の行が両方ある備品は、貸出中なので出ない")
	void returnedAndCancelledLoans() throws Exception {
		long category = category("返却済み", "Q");
		long returned = equipment("ZB040", "MANAGED", category, null, null, null);
		loan(returned, userId(SOUMU), LocalDate.now(clock).minusDays(5), null, LocalDate.now(clock).minusDays(1));
		long cancelled = equipment("ZB041", "MANAGED", category, null, null, null);
		long cancelledLoan = loan(cancelled, userId(SOUMU), LocalDate.now(clock).minusDays(5), null, null);
		jdbc.update("UPDATE loans SET deleted_at = NOW() WHERE id = ?", cancelledLoan);
		long lentAgain = equipment("ZB042", "MANAGED", category, null, null, null);
		loan(lentAgain, userId(SOUMU), LocalDate.now(clock).minusDays(9), null, LocalDate.now(clock).minusDays(5));
		loan(lentAgain, userId(IPPAN), LocalDate.now(clock).minusDays(2), null, null);

		search(IPPAN, "?categoryId=" + category)
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB040", "ZB041")))
				.andExpect(jsonPath("$.data.totalCount").value(2));
	}

	@Test
	@DisplayName("管理中でない備品は、貸出中の履歴が残っていても出ない（廃棄のまま貸出履歴が残っている場合）")
	void notManagedWithLoan() throws Exception {
		long category = category("廃棄と貸出", "Q");
		long id = equipment("ZB050", "DISPOSED", category, null, null, null);
		loan(id, userId(SOUMU), LocalDate.now(clock).minusDays(3), null, null);

		search(IPPAN, "?categoryId=" + category).andExpect(jsonPath("$.data.items", empty()));
	}

	@Test
	@DisplayName("並びは管理番号の順（入れた順・ID の順ではない）")
	void orderByManagementNo() throws Exception {
		long category = category("並び", "Q");
		equipment("ZB063", "MANAGED", category, null, null, null);
		equipment("ZB061", "MANAGED", category, null, null, null);
		equipment("ZB062", "MANAGED", category, null, null, null);

		search(IPPAN, "?categoryId=" + category)
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB061", "ZB062", "ZB063")));
	}

	@Test
	@DisplayName("条件を付けないとき、返す件数は、データベースの借りられる備品の数と同じ")
	void totalCountWithoutCondition() throws Exception {
		long category = category("条件なし", "Q");
		equipment("ZB070", "MANAGED", category, null, null, null);
		long lent = equipment("ZB071", "MANAGED", category, null, null, null);
		loan(lent, userId(SOUMU), LocalDate.now(clock), null, null);
		equipment("ZB072", "DISPOSED", category, null, null, null);
		long expected = jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE status = 'MANAGED' AND deleted_at IS NULL"
				+ " AND id NOT IN (SELECT equipment_id FROM loans WHERE returned_on IS NULL AND deleted_at IS NULL)",
				Long.class);

		search(IPPAN, "").andExpect(jsonPath("$.data.totalCount").value(expected));
		assertThat(expected).isGreaterThanOrEqualTo(1);
	}

	// ---------- 種別（5章 No.5） ----------

	@Test
	@DisplayName("種別で絞れる。種別の名前を、備品ごとに出す")
	void filterByCategory() throws Exception {
		long pc = category("種別A", "Q");
		long headset = category("種別B", "R");
		equipment("ZB080", "MANAGED", pc, null, null, null);
		equipment("ZB081", "MANAGED", headset, null, null, null);

		search(IPPAN, "?categoryId=" + headset)
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB081")))
				.andExpect(jsonPath("$.data.items[0].categoryName").value("種別B"));
	}

	@Test
	@DisplayName("種別をまたぐ結果でも、種別の名前は備品ごとに正しい（種別の名前をまとめて読んで、備品の種別と突き合わせる）")
	void categoryNamePerEquipment() throws Exception {
		long a = category("名前を突き合わせるA", "Q");
		long b = category("名前を突き合わせるB", "R");
		equipment("ZB601", "MANAGED", b, null, null, null);
		equipment("ZB602", "MANAGED", a, null, null, null);
		equipment("ZB603", "MANAGED", b, null, null, null);
		equipment("ZB604", "MANAGED", a, null, null, null);

		// 種別を指さず、管理番号の言葉で絞る（種別をまたいだ結果にするため）
		mockMvc.perform(get(URL).param("keyword", "ZB60").with(login(IPPAN)))
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB601", "ZB602", "ZB603", "ZB604")))
				.andExpect(jsonPath("$.data.items[0].categoryName").value("名前を突き合わせるB"))
				.andExpect(jsonPath("$.data.items[1].categoryName").value("名前を突き合わせるA"))
				.andExpect(jsonPath("$.data.items[2].categoryName").value("名前を突き合わせるB"))
				.andExpect(jsonPath("$.data.items[3].categoryName").value("名前を突き合わせるA"));
	}

	@Test
	@DisplayName("ない種別・削除された種別を指しても、誤りにせず、備品の数で返す（ない種別は0件）")
	void unknownAndDeletedCategory() throws Exception {
		long category = category("消す種別", "Q");
		equipment("ZB090", "MANAGED", category, null, null, null);
		jdbc.update("UPDATE categories SET deleted_at = NOW() WHERE id = ?", category);

		search(IPPAN, "?categoryId=999999999")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalCount").value(0));
		// 削除済みの種別を指している備品も、名前つきで出る
		search(IPPAN, "?categoryId=" + category)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].categoryName").value("消す種別"));
	}

	// ---------- キーワード（5章 No.4・6章） ----------

	@Test
	@DisplayName("キーワードは、管理番号・メーカー・モデルのどれかに含まれていれば出る。部分一致")
	void keywordMatchesThreeColumns() throws Exception {
		long category = category("キーワード", "Q");
		equipment("ZB100", "MANAGED", category, "Lenovo", "ThinkPad", null);
		equipment("ZB101", "MANAGED", category, "Dell", "Latitude", null);
		equipment("ZB102", "MANAGED", category, "HP", "ProBook", null);

		searchKeyword(category, "ZB101")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB101")));
		searchKeyword(category, "leno")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB100")));
		searchKeyword(category, "book")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB102")));
		searchKeyword(category, "zzzz")
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalCount").value(0))
				.andExpect(jsonPath("$.data.totalPages").value(0));
	}

	@Test
	@DisplayName("キーワードは、大文字・小文字を区別しない（どちらで入れても、どちらの備品も見つかる）")
	void keywordIgnoresCase() throws Exception {
		long category = category("大文字小文字", "Q");
		equipment("ZB110", "MANAGED", category, "Lenovo", "ThinkPad", null);
		equipment("ZB111", "MANAGED", category, "dell", "latitude", null);

		searchKeyword(category, "THINKPAD")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB110")));
		searchKeyword(category, "zb110")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB110")));
		searchKeyword(category, "DELL")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB111")));
	}

	@Test
	@DisplayName("キーワードで探さないもの：シリアルNo・メモ・借用者の氏名（借りられる備品に借用者はいないが、返却済みの人の氏名でも見つからない）")
	void keywordDoesNotSearchOtherColumns() throws Exception {
		long category = category("探さない列", "Q");
		long id = equipment("ZB120", "MANAGED", category, "A社", "m", null);
		jdbc.update("UPDATE equipment SET serial_no = 'SN-ONLY-HERE', note = 'メモだけの言葉' WHERE id = ?", id);
		loan(id, userId(SOUMU), LocalDate.now(clock).minusDays(5), null, LocalDate.now(clock).minusDays(1));
		String soumuName = jdbc.queryForObject("SELECT name FROM users WHERE email = ?", String.class, SOUMU);

		searchKeyword(category, "sn-only-here").andExpect(jsonPath("$.data.items", empty()));
		searchKeyword(category, "メモだけの言葉")
				.andExpect(jsonPath("$.data.items", empty()));
		searchKeyword(category, soumuName)
				.andExpect(jsonPath("$.data.items", empty()));
	}

	@Test
	@DisplayName("キーワードの前後の空白（全角も）は取り除く。空・空白だけなら、条件にしない")
	void keywordStripped() throws Exception {
		long category = category("空白", "Q");
		equipment("ZB130", "MANAGED", category, "Lenovo", "ThinkPad", null);
		equipment("ZB131", "MANAGED", category, "Dell", "Latitude", null);

		searchKeyword(category, "　 lenovo　 ")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB130")));
		searchKeyword(category, "")
				.andExpect(jsonPath("$.data.totalCount").value(2));
		searchKeyword(category, "   　")
				.andExpect(jsonPath("$.data.totalCount").value(2));
	}

	@Test
	@DisplayName("キーワードの % と _ と ! は、ふつうの文字として探す（% は全部に当たらない。_ は1文字に当たらない）")
	void keywordSpecialCharacters() throws Exception {
		long category = category("特別な文字", "Q");
		equipment("ZB140", "MANAGED", category, "100%メーカー", "a_b", null);
		equipment("ZB141", "MANAGED", category, "1000メーカー", "axb", null);
		equipment("ZB142", "MANAGED", category, "注意!社", "c", null);

		searchKeyword(category, "%")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB140")));
		searchKeyword(category, "a_b")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB140")));
		searchKeyword(category, "_")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB140")));
		searchKeyword(category, "!")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB142")));
		searchKeyword(category, "!社")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB142")));
	}

	@Test
	@DisplayName("キーワードと種別の両方を付けると、両方に合うものだけ。貸出中の備品は、キーワードに合っても出ない")
	void keywordAndCategoryAndLent() throws Exception {
		long a = category("両方A", "Q");
		long b = category("両方B", "R");
		equipment("ZB150", "MANAGED", a, "Lenovo", "x", null);
		equipment("ZB151", "MANAGED", b, "Lenovo", "x", null);
		long lent = equipment("ZB152", "MANAGED", a, "Lenovo", "x", null);
		loan(lent, userId(SOUMU), LocalDate.now(clock), null, null);

		searchKeyword(a, "lenovo")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB150")))
				.andExpect(jsonPath("$.data.totalCount").value(1));
	}

	// ---------- ページ分け（3.1・5章 No.7・6章） ----------

	@Test
	@DisplayName("20件ずつ：25件なら、1ページ目は20件、2ページ目は5件、3ページ目は空。totalCount は25、totalPages は2、size は20")
	void paging() throws Exception {
		long category = category("ページ", "Q");
		for (int i = 1; i <= 25; i++) {
			equipment(String.format("ZB2%02d", i), "MANAGED", category, null, null, null);
		}

		search(IPPAN, "?categoryId=" + category)
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.items", hasSize(20)))
				.andExpect(jsonPath("$.data.items[0].managementNo").value("ZB201"))
				.andExpect(jsonPath("$.data.items[19].managementNo").value("ZB220"))
				.andExpect(jsonPath("$.data.size").value(20))
				.andExpect(jsonPath("$.data.totalCount").value(25))
				.andExpect(jsonPath("$.data.totalPages").value(2));
		search(IPPAN, "?categoryId=" + category + "&page=2")
				.andExpect(jsonPath("$.data.page").value(2))
				.andExpect(jsonPath("$.data.items", hasSize(5)))
				.andExpect(jsonPath("$.data.items[0].managementNo").value("ZB221"))
				.andExpect(jsonPath("$.data.items[4].managementNo").value("ZB225"))
				.andExpect(jsonPath("$.data.totalCount").value(25))
				.andExpect(jsonPath("$.data.totalPages").value(2));
		search(IPPAN, "?categoryId=" + category + "&page=3")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(3))
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalCount").value(25))
				.andExpect(jsonPath("$.data.totalPages").value(2));
	}

	@Test
	@DisplayName("ちょうど20件：1ページだけ（totalPages は1）。21件目から2ページ目")
	void pagingBoundary() throws Exception {
		long category = category("境界", "Q");
		for (int i = 1; i <= 20; i++) {
			equipment(String.format("ZB3%02d", i), "MANAGED", category, null, null, null);
		}

		search(IPPAN, "?categoryId=" + category)
				.andExpect(jsonPath("$.data.items", hasSize(20)))
				.andExpect(jsonPath("$.data.totalPages").value(1));
		search(IPPAN, "?categoryId=" + category + "&page=2")
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalPages").value(1));
		equipment("ZB321", "MANAGED", category, null, null, null);
		sqlSession.clearCache();
		search(IPPAN, "?categoryId=" + category + "&page=2")
				.andExpect(jsonPath("$.data.items[*].managementNo", contains("ZB321")))
				.andExpect(jsonPath("$.data.totalPages").value(2));
	}

	@Test
	@DisplayName("page が非常に大きくても（int の最大）、500 にならず、空で返す")
	void hugePage() throws Exception {
		long category = category("大きいページ", "Q");
		equipment("ZB400", "MANAGED", category, null, null, null);

		search(IPPAN, "?categoryId=" + category + "&page=" + Integer.MAX_VALUE)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(Integer.MAX_VALUE))
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.totalPages").value(1));
	}

	// ---------- 形の誤り（6章・9章 No.1・2） ----------

	@Test
	@DisplayName("page が 1 より小さい・数でない、categoryId が数でない、page が int を超える：400（入力内容に誤りがあります。errors なし）")
	void badInput() throws Exception {
		for (String query : new String[] { "?page=0", "?page=-1", "?page=abc", "?page=1.5", "?categoryId=abc",
				"?page=3000000000" }) {
			search(IPPAN, query)
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value("入力内容に誤りがあります。"))
					.andExpect(jsonPath("$.data").value(nullValue()))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
	}

	// ---------- 読むだけ（8章） ----------

	@Test
	@DisplayName("読むだけ：呼んでも、備品・貸出履歴の中身（version・更新日時）は変わらない")
	void readOnly() throws Exception {
		long category = category("読むだけ", "Q");
		long id = equipment("ZB500", "MANAGED", category, "A社", "m", null);
		LocalDateTime before = jdbc.queryForObject("SELECT updated_at FROM equipment WHERE id = ?", LocalDateTime.class, id);
		long equipmentCount = jdbc.queryForObject("SELECT COUNT(*) FROM equipment", Long.class);
		long loanCount = jdbc.queryForObject("SELECT COUNT(*) FROM loans", Long.class);

		searchKeyword(category, "a").andExpect(status().isOk());

		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, id)).isEqualTo(0);
		assertThat(jdbc.queryForObject("SELECT updated_at FROM equipment WHERE id = ?", LocalDateTime.class, id))
				.isEqualTo(before);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM equipment", Long.class)).isEqualTo(equipmentCount);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans", Long.class)).isEqualTo(loanCount);
	}

	// ---------- 道具 ----------

	private ResultActions search(String email, String query) throws Exception {
		return mockMvc.perform(get(URL + query).with(login(email)));
	}

	private String body(ResultActions actions) throws Exception {
		return actions.andReturn().getResponse().getContentAsString();
	}

	/**
	 * 種別とキーワードで探す。キーワードは .param で渡す（アドレスの文字列に入れると、MockMvc が % を二重に符号化し、
	 * 空白を + にして、探す文字が変わってしまうため）。
	 */
	private ResultActions searchKeyword(long categoryId, String keyword) throws Exception {
		return mockMvc.perform(get(URL).param("categoryId", String.valueOf(categoryId)).param("keyword", keyword)
				.with(login(IPPAN)));
	}

	/** そのテストだけの種別を作り、ID を返す（initial は種別ごとに違うものを使う。最初のデータは A〜F） */
	private long category(String name, String initial) {
		jdbc.update("INSERT INTO categories (name, initial, created_at, updated_at) VALUES (?, ?, NOW(), NOW())", name,
				initial);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}
}

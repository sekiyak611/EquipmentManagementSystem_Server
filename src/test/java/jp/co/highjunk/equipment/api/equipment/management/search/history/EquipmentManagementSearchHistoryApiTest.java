package jp.co.highjunk.equipment.api.equipment.management.search.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;

/**
 * D-01 貸出履歴を探す（API設計 3.4、詳細設計 equipment/management/D-01_貸出履歴を探す.md）のテスト。
 * ログインのしかたと最初のデータは testsupport.EquipmentMineApiTestBase（総務 soumu@example.com は LOAN_HISTORY_VIEW を持ち、
 * 一般社員 ippan@example.com は持たない）。書き込みは、テストが終わるたびに元に戻す（@Transactional。基底クラス）。
 * 今日は、アプリの時計（Clock）の今日。探した結果は、そのテストが入れた備品の管理番号の頭（D1…）で絞って確かめる
 * （equipment_test に、ほかのデータが入っていても、結果が変わらないように）。
 * 期待する文は、メッセージ一覧・詳細設計 9章のとおりに、このテストに書く（コードの定数は使わない）。
 * この API は読むだけで、行を押さえない（8章）ので、同時に操作されたときのテスト（LockTest）はない。
 */
@DisplayName("D-01 貸出履歴を探す")
@ExtendWith(OutputCaptureExtension.class)
class EquipmentManagementSearchHistoryApiTest extends EquipmentMineApiTestBase {

	static final String DENIED = "この操作を行う権限がありません。";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

	static final long PC = 1;

	static final long HEADSET = 2;

	LocalDate today;

	long soumuId;

	long ippanId;

	@BeforeEach
	void setUp() throws Exception {
		waitIfNearMidnight();
		today = LocalDate.now(clock);
		soumuId = userId(SOUMU);
		ippanId = userId(IPPAN);
	}

	// ---------- ログイン・権限（9章 No.3・4、10章） ----------

	@Test
	@DisplayName("ログインしていない：401（ログインしてください）")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get("/api/loans"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("LOAN_HISTORY_VIEW がない（一般社員）：403（権限がない文）")
	void noPermission() throws Exception {
		mockMvc.perform(get("/api/loans").with(login(IPPAN)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("権限項目を1つも持たない人：403（権限がない文）")
	void noPermissionRole() throws Exception {
		long userId = insertUser("nopermission-d01@example.com", insertRoleWithoutPermission());
		mockMvc.perform(get("/api/loans").with(loginAs(userId)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
	}

	@Test
	@DisplayName("一般社員が、期間が逆の条件を送っても 403（権限の確かめが、探す条件の確かめより先）。型の誤り（returnStatus）は 400 が先（9章の順）")
	void errorOrder() throws Exception {
		mockMvc.perform(get("/api/loans").param("lentFrom", "2026-12-10").param("lentTo", "2026-12-01").with(login(IPPAN)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		mockMvc.perform(get("/api/loans").param("returnStatus", "XXX").with(login(IPPAN)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR));
	}

	// ---------- 返す値（3章） ----------

	@Test
	@DisplayName("貸出中の1件：項目（id・equipmentId・equipmentDeleted・managementNo・categoryName・maker・model・userId・borrowerName・lentOn・dueOn・returnedOn・memo・overdue・registeredBy・version）が設計書のとおり。page・size・totalCount・totalPages")
	void fields() throws Exception {
		long equipmentId = equipment("D1F001", "MANAGED", PC, "Lenovo", "ThinkPad X1", today.minusDays(5));
		long loanId = loan(equipmentId, ippanId, today.minusDays(9), today.minusDays(2), null, "出張で使用");
		jdbc.update("UPDATE loans SET created_by = ?, version = 3 WHERE id = ?", soumuId, loanId);

		search("managementNo", "D1F001")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].id").value(loanId))
				.andExpect(jsonPath("$.data.items[0].equipmentId").value(equipmentId))
				.andExpect(jsonPath("$.data.items[0].equipmentDeleted").value(false))
				.andExpect(jsonPath("$.data.items[0].managementNo").value("D1F001"))
				.andExpect(jsonPath("$.data.items[0].categoryName").value("PC"))
				.andExpect(jsonPath("$.data.items[0].maker").value("Lenovo"))
				.andExpect(jsonPath("$.data.items[0].model").value("ThinkPad X1"))
				.andExpect(jsonPath("$.data.items[0].userId").value(ippanId))
				.andExpect(jsonPath("$.data.items[0].borrowerName").value(nameOf(ippanId)))
				.andExpect(jsonPath("$.data.items[0].lentOn").value(today.minusDays(9).toString()))
				.andExpect(jsonPath("$.data.items[0].dueOn").value(today.minusDays(2).toString()))
				.andExpect(jsonPath("$.data.items[0].returnedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].memo").value("出張で使用"))
				.andExpect(jsonPath("$.data.items[0].overdue").value(true))
				.andExpect(jsonPath("$.data.items[0].registeredBy").value("ADMIN"))
				.andExpect(jsonPath("$.data.items[0].version").value(3))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.totalPages").value(1));
	}

	@Test
	@DisplayName("返却済みの1件：returnedOn に日付。メーカー・モデル・返却予定日・メモがない備品と履歴は null。overdue は false")
	void returnedWithNulls() throws Exception {
		long equipmentId = equipment("D1F002", "MANAGED", HEADSET, null, null, today.minusDays(5));
		loan(equipmentId, ippanId, today.minusDays(9), null, today.minusDays(4));

		search("managementNo", "D1F002")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].categoryName").value("ヘッドセット"))
				.andExpect(jsonPath("$.data.items[0].maker").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].model").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].dueOn").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].returnedOn").value(today.minusDays(4).toString()))
				.andExpect(jsonPath("$.data.items[0].memo").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].overdue").value(false));
	}

	@Test
	@DisplayName("overdue：返却予定日が昨日で貸出中＝true。今日・明日・返却予定日なし・返却済み（予定日は過去）＝false")
	void overdue() throws Exception {
		overdueLoan("D1O001", today.minusDays(1), null);
		overdueLoan("D1O002", today, null);
		overdueLoan("D1O003", today.plusDays(1), null);
		overdueLoan("D1O004", null, null);
		overdueLoan("D1O005", today.minusDays(3), today.minusDays(2));

		search("managementNo", "D1O00")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalCount").value(5))
				.andExpect(jsonPath("$.data.items[?(@.managementNo=='D1O001')].overdue").value(contains(true)))
				.andExpect(jsonPath("$.data.items[?(@.managementNo=='D1O002')].overdue").value(contains(false)))
				.andExpect(jsonPath("$.data.items[?(@.managementNo=='D1O003')].overdue").value(contains(false)))
				.andExpect(jsonPath("$.data.items[?(@.managementNo=='D1O004')].overdue").value(contains(false)))
				.andExpect(jsonPath("$.data.items[?(@.managementNo=='D1O005')].overdue").value(contains(false)));
	}

	@Test
	@DisplayName("registeredBy：登録した人（created_by）が借用者と同じ＝SELF。総務など別の人・空＝ADMIN")
	void registeredBy() throws Exception {
		long self = registeredLoan("D1R001", ippanId);
		long admin = registeredLoan("D1R002", soumuId);
		long unknown = registeredLoan("D1R003", null);

		search("managementNo", "D1R00")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[?(@.id==" + self + ")].registeredBy").value(contains("SELF")))
				.andExpect(jsonPath("$.data.items[?(@.id==" + admin + ")].registeredBy").value(contains("ADMIN")))
				.andExpect(jsonPath("$.data.items[?(@.id==" + unknown + ")].registeredBy").value(contains("ADMIN")));
	}

	// ---------- 出す履歴・出さない履歴（5章 No.1・2） ----------

	@Test
	@DisplayName("取り消された履歴は出ない。貸出中も返却済みも出る")
	void excludesCancelled() throws Exception {
		long equipmentId = equipment("D1X001", "MANAGED", PC, null, null, today.minusDays(5));
		long lent = loan(equipmentId, ippanId, today.minusDays(1), null, null);
		long returned = loan(equipmentId, ippanId, today.minusDays(20), null, today.minusDays(10));
		long cancelled = loan(equipmentId, ippanId, today.minusDays(40), null, today.minusDays(30));
		jdbc.update("UPDATE loans SET deleted_at = NOW() WHERE id = ?", cancelled);

		search("managementNo", "D1X001")
				.andExpect(jsonPath("$.data.totalCount").value(2))
				.andExpect(jsonPath("$.data.items[*].id").value(contains((int) lent, (int) returned)));
	}

	@Test
	@DisplayName("削除済みの備品・削除済みの種別・削除済みのユーザの履歴も出る（equipmentDeleted が true。管理番号・種別・氏名は削除済みの値）")
	void includesDeletedEquipmentCategoryUser() throws Exception {
		jdbc.update("INSERT INTO categories (name, initial, created_at, updated_at) VALUES ('消す種別', 'Y', NOW(), NOW())");
		long categoryId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
		long equipmentId = equipment("D1X002", "MANAGED", categoryId, "旧メーカー", "旧モデル", today.minusDays(5));
		long userId = user("削除された人", "deleted-d01@example.com");
		long loanId = loan(equipmentId, userId, today.minusDays(10), null, today.minusDays(5));
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", equipmentId);
		jdbc.update("UPDATE categories SET deleted_at = NOW() WHERE id = ?", categoryId);
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", userId);

		search("managementNo", "D1X002")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].id").value(loanId))
				.andExpect(jsonPath("$.data.items[0].equipmentDeleted").value(true))
				.andExpect(jsonPath("$.data.items[0].managementNo").value("D1X002"))
				.andExpect(jsonPath("$.data.items[0].categoryName").value("消す種別"))
				.andExpect(jsonPath("$.data.items[0].maker").value("旧メーカー"))
				.andExpect(jsonPath("$.data.items[0].model").value("旧モデル"))
				.andExpect(jsonPath("$.data.items[0].borrowerName").value("削除された人"));
		// 削除済みのユーザの氏名・メールアドレスでも探せる（12章 No.6）
		search("borrower", "deleted-d01@")
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(loanId));
	}

	@Test
	@DisplayName("管理状態が廃棄・不明の備品の履歴も出る（管理状態を問わない）")
	void includesNotManagedEquipment() throws Exception {
		long disposed = equipment("D1X003", "DISPOSED", PC, null, null, today.minusDays(50));
		long missing = equipment("D1X004", "MISSING", PC, null, null, today.minusDays(50));
		loan(disposed, ippanId, today.minusDays(30), null, today.minusDays(20));
		loan(missing, ippanId, today.minusDays(30), null, null);

		search("managementNo", "D1X00")
				.andExpect(jsonPath("$.data.totalCount").value(2));
	}

	// ---------- 並び順（5章 No.5） ----------

	@Test
	@DisplayName("貸出日の新しい順。同じ日は、貸出履歴の ID の大きい順")
	void order() throws Exception {
		long a = loan(equipment("D1S001", "MANAGED", PC, null, null, today), ippanId, today.minusDays(5), null, today.minusDays(4));
		long b = loan(equipment("D1S002", "MANAGED", PC, null, null, today), ippanId, today.minusDays(1), null, null);
		long c = loan(equipment("D1S003", "MANAGED", PC, null, null, today), ippanId, today.minusDays(5), null, today.minusDays(3));
		long d = loan(equipment("D1S004", "MANAGED", PC, null, null, today), ippanId, today.minusDays(9), null, null);

		search("managementNo", "D1S00")
				.andExpect(jsonPath("$.data.items[*].id").value(contains((int) b, (int) c, (int) a, (int) d)));
	}

	// ---------- 探す条件（2.2・5章 No.3・4） ----------

	@Test
	@DisplayName("管理番号：含んでいれば出る（A001 で A0010 も出る）。大文字・小文字を区別しない。前後の空白（全角も）は取り除く")
	void managementNoContains() throws Exception {
		long hit1 = loan(equipment("D1M001", "MANAGED", PC, null, null, today), ippanId, today.minusDays(2), null, null);
		long hit2 = loan(equipment("D1M0010", "MANAGED", PC, null, null, today), ippanId, today.minusDays(3), null, null);
		loan(equipment("D1M002", "MANAGED", PC, null, null, today), ippanId, today.minusDays(4), null, null);

		search("managementNo", "D1M001")
				.andExpect(jsonPath("$.data.totalCount").value(2))
				.andExpect(jsonPath("$.data.items[*].id").value(contains((int) hit1, (int) hit2)));
		search("managementNo", "d1m001")
				.andExpect(jsonPath("$.data.totalCount").value(2));
		search("managementNo", "　 d1m001\t　")
				.andExpect(jsonPath("$.data.totalCount").value(2));
		search("managementNo", "M002")
				.andExpect(jsonPath("$.data.totalCount").value(1));
	}

	@ParameterizedTest(name = "管理番号に「{0}」を含む")
	@ValueSource(strings = { "%", "_", "!" })
	@DisplayName("管理番号の探し方：%・_・! は文字として扱う（ワイルドカードにしない）")
	void managementNoSpecialCharacters(String special) throws Exception {
		long target = loan(equipment("D1P" + special + "1", "MANAGED", PC, null, null, today), ippanId, today.minusDays(2), null, null);
		loan(equipment("D1PZZ1", "MANAGED", PC, null, null, today), ippanId, today.minusDays(3), null, null);

		search("managementNo", "D1P" + special)
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(target));
	}

	@Test
	@DisplayName("管理番号・借用者が空・空白だけなら、条件にしない（全角の空白だけも同じ）")
	void blankKeywordsAreIgnored() throws Exception {
		loan(equipment("D1B001", "MANAGED", PC, null, null, today), ippanId, today.minusDays(2), null, null);
		loan(equipment("D1B002", "MANAGED", PC, null, null, today), ippanId, today.minusDays(3), null, null);

		for (String blank : List.of("", " ", "　", " 　 ")) {
			mockMvc.perform(get("/api/loans").param("managementNo", blank).param("borrower", blank)
					.param("lentFrom", today.minusDays(3).toString()).param("lentTo", today.minusDays(2).toString())
					.with(login(SOUMU)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.items[?(@.managementNo=='D1B001')]", hasSize(1)))
					.andExpect(jsonPath("$.data.items[?(@.managementNo=='D1B002')]", hasSize(1)));
		}
	}

	@Test
	@DisplayName("管理番号・借用者の文字数：100文字ちょうどは通る（前後の空白は数えない）。101文字は 400（errors は null）")
	void keywordLength() throws Exception {
		String hundred = "a".repeat(100);
		String over = "a".repeat(101);
		for (String name : List.of("managementNo", "borrower")) {
			search(name, hundred).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalCount").value(0));
			search(name, "　" + hundred + " ").andExpect(status().isOk());
			search(name, over)
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors").value(nullValue()));
			search(name, over + "　")
					.andExpect(status().isBadRequest());
		}
	}

	@Test
	@DisplayName("借用者：氏名かメールアドレスに含んでいれば出る。大文字・小文字を区別しない。前後の空白は取り除く")
	void borrowerContains() throws Exception {
		long yamada = user("山田 太郎", "taro.yamada-d01@example.com");
		long suzuki = user("鈴木 花子", "hanako.SUZUKI-d01@example.com");
		long loanYamada = loan(equipment("D1U001", "MANAGED", PC, null, null, today), yamada, today.minusDays(2), null, null);
		long loanSuzuki = loan(equipment("D1U002", "MANAGED", PC, null, null, today), suzuki, today.minusDays(3), null, null);

		search("borrower", "山田 太")
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(loanYamada));
		search("borrower", "TARO.yamada-d01")
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(loanYamada));
		search("borrower", " 　suzuki-d01@　")
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(loanSuzuki));
		search("borrower", "-d01@example.com")
				.andExpect(jsonPath("$.data.totalCount").value(2));
	}

	@ParameterizedTest(name = "借用者に「{0}」を含む")
	@ValueSource(strings = { "%", "_", "!" })
	@DisplayName("借用者の探し方：%・_・! は文字として扱う（ワイルドカードにしない）")
	void borrowerSpecialCharacters(String special) throws Exception {
		int code = Math.abs(special.hashCode());
		long target = user("特別" + special + "さん", "special" + code + "-d01@example.com");
		long other = user("特別ZZさん", "special-other" + code + "-d01@example.com");
		long targetLoan = loan(equipment("D1V" + code, "MANAGED", PC, null, null, today), target, today.minusDays(2), null, null);
		loan(equipment("D1W" + code, "MANAGED", PC, null, null, today), other, today.minusDays(3), null, null);

		search("borrower", "特別" + special)
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(targetLoan));
	}

	@Test
	@DisplayName("管理番号と借用者を両方指定すると、両方に合うものだけが出る。合うものがなければ 200 で空")
	void managementNoAndBorrower() throws Exception {
		long yamada = user("山田 次郎", "jiro.yamada-d01@example.com");
		long mine = loan(equipment("D1C001", "MANAGED", PC, null, null, today), yamada, today.minusDays(2), null, null);
		loan(equipment("D1C002", "MANAGED", PC, null, null, today), ippanId, today.minusDays(3), null, null);

		mockMvc.perform(get("/api/loans").param("managementNo", "D1C00").param("borrower", "jiro.yamada-d01").with(login(SOUMU)))
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(mine));
		mockMvc.perform(get("/api/loans").param("managementNo", "D1C002").param("borrower", "jiro.yamada-d01").with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalCount").value(0))
				.andExpect(jsonPath("$.data.totalPages").value(0));
	}

	@Test
	@DisplayName("管理番号・借用者が1件も当たらないとき：200 で items は空、page は受け取った値、size は50、totalCount・totalPages は0")
	void nothingMatches() throws Exception {
		mockMvc.perform(get("/api/loans").param("managementNo", "NOHIT-D01").param("page", "3").with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.page").value(3))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(0))
				.andExpect(jsonPath("$.data.totalPages").value(0));
		mockMvc.perform(get("/api/loans").param("borrower", "NOHIT-D01").with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalCount").value(0));
	}

	@Test
	@DisplayName("貸出日の期間：両端を含む。始めだけ・終わりだけでもよい。始めと終わりが同じ日でもよい")
	void lentPeriod() throws Exception {
		LocalDate base = today.minusDays(30);
		long d0 = loan(equipment("D1D001", "MANAGED", PC, null, null, today), ippanId, base, null, base.plusDays(1));
		long d1 = loan(equipment("D1D002", "MANAGED", PC, null, null, today), ippanId, base.plusDays(1), null, base.plusDays(2));
		long d2 = loan(equipment("D1D003", "MANAGED", PC, null, null, today), ippanId, base.plusDays(2), null, base.plusDays(3));
		long d3 = loan(equipment("D1D004", "MANAGED", PC, null, null, today), ippanId, base.plusDays(3), null, base.plusDays(4));

		period("D1D00", base.plusDays(1), base.plusDays(2))
				.andExpect(jsonPath("$.data.items[*].id").value(contains((int) d2, (int) d1)));
		period("D1D00", base.plusDays(1), null)
				.andExpect(jsonPath("$.data.items[*].id").value(contains((int) d3, (int) d2, (int) d1)));
		period("D1D00", null, base.plusDays(1))
				.andExpect(jsonPath("$.data.items[*].id").value(contains((int) d1, (int) d0)));
		period("D1D00", base.plusDays(2), base.plusDays(2))
				.andExpect(jsonPath("$.data.items[*].id").value(contains((int) d2)));
		period("D1D00", base.plusDays(10), base.plusDays(20))
				.andExpect(jsonPath("$.data.items", empty()));
	}

	@Test
	@DisplayName("貸出日の始めが終わりより後ろ：400（入力内容に誤りがあります。errors は null）。1日違いでも 400。同じ日は通る")
	void lentPeriodReversed() throws Exception {
		period("D1D00", LocalDate.parse("2026-12-10"), LocalDate.parse("2026-12-01"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		period("D1D00", LocalDate.parse("2026-12-02"), LocalDate.parse("2026-12-01")).andExpect(status().isBadRequest());
		period("D1D00", LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-01")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("状態：LENT は返却日が空だけ、RETURNED は返却日があるだけ、ALL は両方。省略・空のままは ALL")
	void returnStatus() throws Exception {
		long equipmentId = equipment("D1T001", "MANAGED", PC, null, null, today);
		long returned = loan(equipmentId, ippanId, today.minusDays(20), null, today.minusDays(10));
		long lent = loan(equipmentId, ippanId, today.minusDays(5), null, null);

		byStatus("D1T001", "LENT").andExpect(jsonPath("$.data.items[*].id").value(contains((int) lent)));
		byStatus("D1T001", "RETURNED").andExpect(jsonPath("$.data.items[*].id").value(contains((int) returned)));
		byStatus("D1T001", "ALL").andExpect(jsonPath("$.data.items[*].id").value(contains((int) lent, (int) returned)));
		search("managementNo", "D1T001").andExpect(jsonPath("$.data.items[*].id").value(contains((int) lent, (int) returned)));
		byStatus("D1T001", "").andExpect(jsonPath("$.data.items[*].id").value(contains((int) lent, (int) returned)));
	}

	@ParameterizedTest(name = "returnStatus={0}")
	@ValueSource(strings = { "XXX", "lent", "貸出中", "1" })
	@DisplayName("状態が ALL・LENT・RETURNED のどれでもない：400（入力内容に誤りがあります。errors は null）")
	void returnStatusInvalid(String value) throws Exception {
		byStatus("D1T001", value)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "lentFrom=2026-13-01", "lentFrom=2026-02-30", "lentFrom=20261201", "lentFrom=abc", "lentTo=2026/12/01",
			"lentTo=12-01", "page=abc", "page=1.5", "page=99999999999" })
	@DisplayName("日付・ページの形が誤り（日付でない・数でない・int に収まらない大きな数）：400（errors は null）")
	void typeMismatch(String query) throws Exception {
		String[] pair = query.split("=", 2);
		mockMvc.perform(get("/api/loans").param(pair[0], pair[1]).with(login(SOUMU)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------- ページ分け（5章 No.6） ----------

	@Test
	@DisplayName("1ページ50件：51件あるとき、1ページ目は50件・totalCount 51・totalPages 2。2ページ目は残りの1件（いちばん古い）")
	void paging() throws Exception {
		long equipmentId = equipment("D1G001", "MANAGED", PC, null, null, today);
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < 51; i++) {
			// i が大きいほど古い（貸出日の新しい順で、ids の並びと同じになる）
			ids.add(loan(equipmentId, ippanId, today.minusDays(100 + i), null, today.minusDays(100 + i)));
		}

		search("managementNo", "D1G001")
				.andExpect(jsonPath("$.data.items", hasSize(50)))
				.andExpect(jsonPath("$.data.items[0].id").value(ids.get(0)))
				.andExpect(jsonPath("$.data.items[49].id").value(ids.get(49)))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(51))
				.andExpect(jsonPath("$.data.totalPages").value(2));
		mockMvc.perform(get("/api/loans").param("managementNo", "D1G001").param("page", "2").with(login(SOUMU)))
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].id").value(ids.get(50)))
				.andExpect(jsonPath("$.data.page").value(2))
				.andExpect(jsonPath("$.data.totalCount").value(51))
				.andExpect(jsonPath("$.data.totalPages").value(2));
	}

	@Test
	@DisplayName("ちょうど50件：totalPages は1。2ページ目は空")
	void exactlyOnePage() throws Exception {
		long equipmentId = equipment("D1G002", "MANAGED", PC, null, null, today);
		for (int i = 0; i < 50; i++) {
			loan(equipmentId, ippanId, today.minusDays(100 + i), null, today.minusDays(100 + i));
		}
		search("managementNo", "D1G002")
				.andExpect(jsonPath("$.data.items", hasSize(50)))
				.andExpect(jsonPath("$.data.totalCount").value(50))
				.andExpect(jsonPath("$.data.totalPages").value(1));
		mockMvc.perform(get("/api/loans").param("managementNo", "D1G002").param("page", "2").with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.totalCount").value(50));
	}

	@ParameterizedTest(name = "page={0}")
	@ValueSource(strings = { "3", "100", "2147483647" })
	@DisplayName("最後のページより後ろの page：誤りにせず、200 で items は空（page は受け取った値のまま、totalCount・totalPages は本当の値）。大きな page でも 500 にならない")
	void pageBeyondLast(String page) throws Exception {
		loan(equipment("D1G003", "MANAGED", PC, null, null, today), ippanId, today.minusDays(2), null, null);
		mockMvc.perform(get("/api/loans").param("managementNo", "D1G003").param("page", page).with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.page").value(Integer.parseInt(page)))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(1))
				.andExpect(jsonPath("$.data.totalPages").value(1));
	}

	@ParameterizedTest(name = "page={0}")
	@ValueSource(strings = { "0", "-1", "-2147483648" })
	@DisplayName("page が 1 より小さい：400（入力内容に誤りがあります。errors は null）")
	void pageTooSmall(String page) throws Exception {
		mockMvc.perform(get("/api/loans").param("page", page).with(login(SOUMU)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("省略と、空のまま送ったとき（?returnStatus=&page=&lentFrom=&lentTo=&managementNo=&borrower=）は同じ結果（page は1、状態は ALL、条件なし）")
	void emptyParametersAreOmitted() throws Exception {
		loan(equipment("D1E001", "MANAGED", PC, null, null, today), ippanId, today.minusDays(2), null, null);
		mockMvc.perform(get("/api/loans").param("returnStatus", "").param("page", "").param("lentFrom", "").param("lentTo", "")
				.param("managementNo", "").param("borrower", "").with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(50));
		mockMvc.perform(get("/api/loans").param("managementNo", "D1E001").param("page", "").with(login(SOUMU)))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.totalCount").value(1));
	}

	// ---------- ログ（12章 No.17） ----------

	@Test
	@DisplayName("ログに、探した文字（氏名・メールアドレス）を出さない")
	void doesNotLogKeywords(CapturedOutput output) throws Exception {
		// 出力を取れていることの確かめ（取れていないと、「出ていない」が空振りで通ってしまう）。D-01 自身はログを出さないので、
		// 目印の1行を、このテストの中で出す（サーバーの起動のログは、ほかのテストが先にサーバーを起動していると出ないため、あてにしない）
		String marker = "d01-log-capture-check";
		LoggerFactory.getLogger(EquipmentManagementSearchHistoryApiTest.class).info(marker);
		search("borrower", "ひみつの氏名-d01").andExpect(status().isOk());
		search("managementNo", "ひみつの番号-d01").andExpect(status().isOk());
		assertThat(output.getAll()).contains(marker);
		assertThat(output.getAll()).doesNotContain("ひみつの氏名-d01").doesNotContain("ひみつの番号-d01");
	}

	// ---------- 道具 ----------

	ResultActions search(String name, String value) throws Exception {
		return mockMvc.perform(get("/api/loans").param(name, value).with(login(SOUMU)));
	}

	ResultActions byStatus(String managementNo, String returnStatus) throws Exception {
		return mockMvc.perform(
				get("/api/loans").param("managementNo", managementNo).param("returnStatus", returnStatus).with(login(SOUMU)));
	}

	ResultActions period(String managementNo, LocalDate from, LocalDate to) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/loans").param("managementNo", managementNo);
		if (from != null) {
			request.param("lentFrom", from.toString());
		}
		if (to != null) {
			request.param("lentTo", to.toString());
		}
		return mockMvc.perform(request.with(login(SOUMU)));
	}

	void overdueLoan(String managementNo, LocalDate dueOn, LocalDate returnedOn) {
		long equipmentId = equipment(managementNo, "MANAGED", PC, null, null, today);
		loan(equipmentId, ippanId, today.minusDays(10), dueOn, returnedOn);
	}

	long registeredLoan(String managementNo, Long createdBy) {
		long equipmentId = equipment(managementNo, "MANAGED", PC, null, null, today);
		long loanId = loan(equipmentId, ippanId, today.minusDays(3), null, null);
		jdbc.update("UPDATE loans SET created_by = ? WHERE id = ?", createdBy, loanId);
		return loanId;
	}

	/** 一般社員のユーザを1人入れ、ID を返す */
	long user(String name, String email) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at)"
				+ " VALUES (?, ?, ?, 2, NOW(), NOW())", "U" + Integer.toHexString(email.hashCode()), name, email);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	String nameOf(long userId) {
		return jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, userId);
	}
}

package jp.co.highjunk.equipment.api.equipment.management.search.itemdetails;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;

/**
 * C-02 備品1件と、その備品の貸出履歴（新しい順に5件）を返す（API設計 3.3・4.8、詳細設計 equipment/management/C-02_備品1件を返す.md）のテスト。
 * 期待する結果は、実装ではなく、詳細設計（3章の返す項目、5章の業務ルール、9章のエラー、10章の認可）から決めた。
 * 備品・貸出履歴・ユーザは、テストごとに入れて、終わったら元に戻す（@Transactional。docs/テスト方針 4章）。
 * 「今日」は、アプリの時計（Clock）の今日。日付が変わる直前は、0時を過ぎるまで待つ（保証切れの境目を確かめるため）。
 * 最初のデータ（V2）の種別：1 PC、3 マウス。ユーザは開発用データ（db/devdata/R__dev_users.sql）の、総務 soumu@example.com（EQUIPMENT_VIEW などを持つ）と、
 * 一般社員 ippan@example.com（持たない）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("C-02 備品1件と貸出履歴（最新5件）を返す")
class EquipmentManagementSearchItemDetailsApiTest {

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final long PC = 1;

	static final long MOUSE = 3;

	static final String UNAUTHORIZED_MESSAGE = "ログインしてください。";

	static final String NOT_FOUND_MESSAGE = "対象が見つかりません。";

	static final String BAD_REQUEST_MESSAGE = "入力内容に誤りがあります。";

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Clock clock;

	LocalDate today;

	@BeforeEach
	void setUp() throws InterruptedException {
		LocalTime now = LocalTime.now(clock);
		if (now.isAfter(LocalTime.of(23, 59, 55))) {
			Thread.sleep(Duration.between(now, LocalTime.MAX).toMillis() + 1500);
		}
		today = LocalDate.now(clock);
	}

	// ---------------------------------------------------------------- 認証・認可（10章）

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。data・errors は null（9章 No.2）")
	void notLoggedIn() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		mockMvc.perform(get("/api/equipment/{id}", id))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("ログインしていない人が、数でない id で呼んでも、401（ログインの確認が先。4章の1）")
	void notLoggedInWithBadId() throws Exception {
		mockMvc.perform(get("/api/equipment/abc"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
	}

	@Test
	@DisplayName("権限項目がない一般社員でも、ログインしていれば 200（403 にならない。借用者の氏名と履歴のメモも返す。10章）")
	void ippanWithoutPermissionsGets200() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long borrower = user("山田太郎", false);
		loan(id, borrower, today.minusDays(10), null, null, "メモあり", null);
		show(IPPAN, id)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.managementNo").value("A001"))
				.andExpect(jsonPath("$.data.borrowerName").value("山田太郎"))
				.andExpect(jsonPath("$.data.loans[0].borrowerName").value("山田太郎"))
				.andExpect(jsonPath("$.data.loans[0].memo").value("メモあり"));
	}

	@Test
	@DisplayName("権限項目が1つもない権限の人でも、ログインしていれば 200（403 にならない）")
	void roleWithoutAnyPermission() throws Exception {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES ('空の権限', FALSE, NOW(), NOW())");
		long roleId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at)"
				+ " VALUES ('EMPTYROLE1', '権限なし太郎', 'empty-role@example.com', 'x', ?, NOW(), NOW())", roleId);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM role_permissions WHERE role_id = ?", Integer.class, roleId))
				.isZero();
		long id = equipment("A001", PC, "MANAGED");
		show("empty-role@example.com", id).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id));
	}

	@Test
	@DisplayName("総務と一般社員で、同じ備品なら、まったく同じ内容が返る（権限で、見える項目・履歴が変わらない）")
	void sameResultForSoumuAndIppan() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long borrower = user("山田太郎", false);
		loan(id, borrower, today.minusDays(30), today.minusDays(5), today.minusDays(7), "傷あり", null);
		loan(id, borrower, today.minusDays(3), null, null, null, null);
		String soumu = show(SOUMU, id).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String ippan = show(IPPAN, id).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(ippan).isEqualTo(soumu);
	}

	// ---------------------------------------------------------------- 成功（3章）

	@Test
	@DisplayName("成功：200「処理が正常に完了しました。」。備品のすべての項目（機能一覧 13章）と、C-01 の10項目・categoryId・version が、そのまま返る")
	void returnsAllFields() throws Exception {
		LocalDate purchasedOn = LocalDate.of(2024, 4, 1);
		LocalDate warrantyUntil = today.plusDays(100);
		LocalDate lastConfirmedOn = today.withDayOfMonth(1);
		long id = equipmentFull("A001", PC, "MANAGED", "Lenovo", "ThinkPad X1", "ABC123", "24インチ", "1920×1200", true,
				false, purchasedOn, warrantyUntil, null, lastConfirmedOn, "備考です");
		jdbc.update("UPDATE equipment SET version = 3 WHERE id = ?", id);
		show(SOUMU, id)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.id").value(id))
				.andExpect(jsonPath("$.data.managementNo").value("A001"))
				.andExpect(jsonPath("$.data.categoryId").value(PC))
				.andExpect(jsonPath("$.data.categoryName").value("PC"))
				.andExpect(jsonPath("$.data.maker").value("Lenovo"))
				.andExpect(jsonPath("$.data.model").value("ThinkPad X1"))
				.andExpect(jsonPath("$.data.serialNo").value("ABC123"))
				.andExpect(jsonPath("$.data.size").value("24インチ"))
				.andExpect(jsonPath("$.data.resolution").value("1920×1200"))
				.andExpect(jsonPath("$.data.heightAdjustable").value(true))
				.andExpect(jsonPath("$.data.pivot").value(false))
				.andExpect(jsonPath("$.data.purchasedOn").value("2024-04-01"))
				.andExpect(jsonPath("$.data.warrantyUntil").value(warrantyUntil.toString()))
				.andExpect(jsonPath("$.data.warrantyExpired").value(false))
				.andExpect(jsonPath("$.data.status").value("MANAGED"))
				.andExpect(jsonPath("$.data.disposedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.lastConfirmedOn").value(lastConfirmedOn.toString()))
				.andExpect(jsonPath("$.data.confirmedThisMonth").value(true))
				.andExpect(jsonPath("$.data.note").value("備考です"))
				.andExpect(jsonPath("$.data.loanStatus").value("IN_STOCK"))
				.andExpect(jsonPath("$.data.borrowerName").value(nullValue()))
				.andExpect(jsonPath("$.data.version").value(3))
				.andExpect(jsonPath("$.data.loans", hasSize(0)))
				// 返す項目は、詳細設計 3.1 の23項目だけ（設計書にない項目が増えていない）
				.andExpect(jsonPath("$.data.length()").value(23));
	}

	@Test
	@DisplayName("値のない項目は null（昇降・ピボットは、あり＝true・なし＝false・未記入＝null）。履歴は空の配列。保証切れは false")
	void nullableFieldsAreNull() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		show(SOUMU, id)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.maker").value(nullValue()))
				.andExpect(jsonPath("$.data.model").value(nullValue()))
				.andExpect(jsonPath("$.data.serialNo").value(nullValue()))
				.andExpect(jsonPath("$.data.size").value(nullValue()))
				.andExpect(jsonPath("$.data.resolution").value(nullValue()))
				.andExpect(jsonPath("$.data.heightAdjustable").value(nullValue()))
				.andExpect(jsonPath("$.data.pivot").value(nullValue()))
				.andExpect(jsonPath("$.data.purchasedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.warrantyUntil").value(nullValue()))
				.andExpect(jsonPath("$.data.warrantyExpired").value(false))
				.andExpect(jsonPath("$.data.disposedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.lastConfirmedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.confirmedThisMonth").value(false))
				.andExpect(jsonPath("$.data.note").value(nullValue()))
				.andExpect(jsonPath("$.data.loans", hasSize(0)));
	}

	@Test
	@DisplayName("昇降・ピボットの、なし（false）と あり（true）が、そのまま返る")
	void booleanValuesAreReturnedAsTheyAre() throws Exception {
		long id = equipmentFull("A001", PC, "MANAGED", null, null, null, null, null, false, true, null, null, null, null,
				null);
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.heightAdjustable").value(false))
				.andExpect(jsonPath("$.data.pivot").value(true));
	}

	@Test
	@DisplayName("管理状態が廃棄の備品：status と廃棄日が返る。不明の備品：status が MISSING。どちらも 200")
	void disposedAndMissingEquipment() throws Exception {
		LocalDate disposedOn = today.minusDays(20);
		long disposed = equipmentFull("A001", PC, "DISPOSED", null, null, null, null, null, null, null, null, null,
				disposedOn, null, null);
		long missing = equipment("A002", PC, "MISSING");
		show(SOUMU, disposed)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("DISPOSED"))
				.andExpect(jsonPath("$.data.disposedOn").value(disposedOn.toString()));
		show(SOUMU, missing)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("MISSING"))
				.andExpect(jsonPath("$.data.disposedOn").value(nullValue()));
	}

	@Test
	@DisplayName("今月確認済みか：最終確認日が今月なら true、先月なら false、未記入なら false")
	void confirmedThisMonth() throws Exception {
		LocalDate firstDay = today.withDayOfMonth(1);
		long thisMonth = equipmentFull("A001", PC, "MANAGED", null, null, null, null, null, null, null, null, null, null,
				firstDay, null);
		long lastMonth = equipmentFull("A002", PC, "MANAGED", null, null, null, null, null, null, null, null, null,
				null, firstDay.minusDays(1), null);
		long none = equipment("A003", PC, "MANAGED");
		show(SOUMU, thisMonth).andExpect(jsonPath("$.data.confirmedThisMonth").value(true));
		show(SOUMU, lastMonth).andExpect(jsonPath("$.data.confirmedThisMonth").value(false));
		show(SOUMU, none).andExpect(jsonPath("$.data.confirmedThisMonth").value(false));
	}

	@Test
	@DisplayName("種別の名前が返る。種別が削除済みでも、備品が指していれば名前を返す")
	void categoryNameEvenIfCategoryDeleted() throws Exception {
		jdbc.update("INSERT INTO categories (name, initial, deleted_at, created_at, updated_at)"
				+ " VALUES ('旧種別', NULL, NOW(), NOW(), NOW())");
		long deletedCategory = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
		long mouse = equipment("M001", MOUSE, "MANAGED");
		long old = equipment("Z001", deletedCategory, "MANAGED");
		show(SOUMU, mouse).andExpect(jsonPath("$.data.categoryName").value("マウス"))
				.andExpect(jsonPath("$.data.categoryId").value(MOUSE));
		show(SOUMU, old).andExpect(jsonPath("$.data.categoryName").value("旧種別"))
				.andExpect(jsonPath("$.data.categoryId").value(deletedCategory));
	}

	// ---------------------------------------------------------------- 保証切れ（5章 No.6）

	@Test
	@DisplayName("保証切れ：保証期日が昨日なら true。当日・明日・期日なしは false（当日は、まだ保証内）")
	void warrantyExpiredBoundary() throws Exception {
		long yesterday = equipmentFull("A001", PC, "MANAGED", null, null, null, null, null, null, null, null,
				today.minusDays(1), null, null, null);
		long sameDay = equipmentFull("A002", PC, "MANAGED", null, null, null, null, null, null, null, null, today, null,
				null, null);
		long tomorrow = equipmentFull("A003", PC, "MANAGED", null, null, null, null, null, null, null, null,
				today.plusDays(1), null, null, null);
		long none = equipment("A004", PC, "MANAGED");
		show(SOUMU, yesterday).andExpect(jsonPath("$.data.warrantyExpired").value(true));
		show(SOUMU, sameDay).andExpect(jsonPath("$.data.warrantyExpired").value(false));
		show(SOUMU, tomorrow).andExpect(jsonPath("$.data.warrantyExpired").value(false));
		show(SOUMU, none).andExpect(jsonPath("$.data.warrantyExpired").value(false));
	}

	// ---------------------------------------------------------------- 貸出状態・借用者（5章 No.2）

	@Test
	@DisplayName("貸出中：loanStatus が LENT で、borrowerName に借用者の氏名。履歴の先頭は、返却日が空の今の貸出（貸出日・返却予定日つき）")
	void lentEquipment() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long borrower = user("山田太郎", false);
		LocalDate lentOn = today.minusDays(10);
		LocalDate dueOn = today.plusDays(20);
		loan(id, borrower, lentOn, dueOn, null, null, null);
		show(SOUMU, id)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"))
				.andExpect(jsonPath("$.data.borrowerName").value("山田太郎"))
				.andExpect(jsonPath("$.data.loans", hasSize(1)))
				.andExpect(jsonPath("$.data.loans[0].lentOn").value(lentOn.toString()))
				.andExpect(jsonPath("$.data.loans[0].dueOn").value(dueOn.toString()))
				.andExpect(jsonPath("$.data.loans[0].returnedOn").value(nullValue()));
	}

	@Test
	@DisplayName("返却済みだけの備品：loanStatus が IN_STOCK で、borrowerName は null。履歴には、返却日とメモが入って返る")
	void returnedEquipment() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long borrower = user("佐藤次郎", false);
		LocalDate lentOn = today.minusDays(60);
		LocalDate returnedOn = today.minusDays(30);
		long loanId = loan(id, borrower, lentOn, today.minusDays(31), returnedOn, "画面に小さな傷", null);
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.loanStatus").value("IN_STOCK"))
				.andExpect(jsonPath("$.data.borrowerName").value(nullValue()))
				.andExpect(jsonPath("$.data.loans", hasSize(1)))
				.andExpect(jsonPath("$.data.loans[0].id").value(loanId))
				.andExpect(jsonPath("$.data.loans[0].borrowerName").value("佐藤次郎"))
				.andExpect(jsonPath("$.data.loans[0].lentOn").value(lentOn.toString()))
				.andExpect(jsonPath("$.data.loans[0].dueOn").value(today.minusDays(31).toString()))
				.andExpect(jsonPath("$.data.loans[0].returnedOn").value(returnedOn.toString()))
				.andExpect(jsonPath("$.data.loans[0].memo").value("画面に小さな傷"))
				// 貸出履歴の1件は、詳細設計 3.1 の6項目だけ
				.andExpect(jsonPath("$.data.loans[0].length()").value(6));
	}

	@Test
	@DisplayName("借用者が削除済みのユーザでも、今の借用者・履歴の氏名を返す")
	void deletedUserNameIsReturned() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long deletedUser = user("退職した人", true);
		loan(id, deletedUser, today.minusDays(40), null, today.minusDays(35), null, null);
		long current = user("山田太郎", false);
		loan(id, current, today.minusDays(5), null, null, null, null);
		long deletedBorrower = equipment("A002", PC, "MANAGED");
		loan(deletedBorrower, deletedUser, today.minusDays(5), null, null, null, null);
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.loans[0].borrowerName").value("山田太郎"))
				.andExpect(jsonPath("$.data.loans[1].borrowerName").value("退職した人"))
				.andExpect(jsonPath("$.data.borrowerName").value("山田太郎"));
		show(SOUMU, deletedBorrower)
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"))
				.andExpect(jsonPath("$.data.borrowerName").value("退職した人"))
				.andExpect(jsonPath("$.data.loans[0].borrowerName").value("退職した人"));
	}

	@Test
	@DisplayName("返却予定日・メモのない履歴：dueOn・memo が null で返る（貸出中のとき returnedOn も null）")
	void loanWithoutDueDateAndMemo() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		loan(id, user, today.minusDays(40), null, today.minusDays(35), null, null);
		loan(id, user, today.minusDays(5), null, null, null, null);
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.loans", hasSize(2)))
				.andExpect(jsonPath("$.data.loans[0].dueOn").value(nullValue()))
				.andExpect(jsonPath("$.data.loans[0].memo").value(nullValue()))
				.andExpect(jsonPath("$.data.loans[0].returnedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.loans[1].dueOn").value(nullValue()))
				.andExpect(jsonPath("$.data.loans[1].memo").value(nullValue()))
				.andExpect(jsonPath("$.data.loans[1].returnedOn").value(today.minusDays(35).toString()));
	}

	@Test
	@DisplayName("管理状態が不明で、貸出の記録が残っている備品：API は貸出の事実どおり LENT と借用者を返す（「―」にするかは画面が決める。C-01 と同じ）")
	void missingEquipmentWithOpenLoan() throws Exception {
		long id = equipment("A001", PC, "MISSING");
		long user = user("山田太郎", false);
		loan(id, user, today.minusDays(5), null, null, null, null);
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.status").value("MISSING"))
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"))
				.andExpect(jsonPath("$.data.borrowerName").value("山田太郎"));
	}

	// ---------------------------------------------------------------- 貸出履歴（5章 No.4）

	@Test
	@DisplayName("貸出履歴は、貸出日の新しい順に、最新5件まで。6件以上あっても、いちばん古い分は返らない")
	void latestFiveLoansNewestFirst() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		// 貸出日の古い順に7件入れる（日付と id の並びを、あえて逆にして入れる）
		long l3 = loan(id, user, today.minusDays(70), null, today.minusDays(65), "3", null);
		long l1 = loan(id, user, today.minusDays(90), null, today.minusDays(85), "1", null);
		long l7 = loan(id, user, today.minusDays(10), null, null, "7", null);
		long l2 = loan(id, user, today.minusDays(80), null, today.minusDays(75), "2", null);
		long l5 = loan(id, user, today.minusDays(50), null, today.minusDays(45), "5", null);
		long l4 = loan(id, user, today.minusDays(60), null, today.minusDays(55), "4", null);
		long l6 = loan(id, user, today.minusDays(40), null, today.minusDays(15), "6", null);
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.loans", hasSize(5)))
				.andExpect(jsonPath("$.data.loans[*].id", contains(idAsInt(l7), idAsInt(l6), idAsInt(l5), idAsInt(l4),
						idAsInt(l3))))
				.andExpect(jsonPath("$.data.loans[*].memo", contains("7", "6", "5", "4", "3")))
				// いちばん古い2件（貸出日が90日前・80日前）は返らない
				.andExpect(jsonPath("$.data.loans[*].id", not(hasItem(idAsInt(l1)))))
				.andExpect(jsonPath("$.data.loans[*].id", not(hasItem(idAsInt(l2)))));
	}

	@Test
	@DisplayName("ちょうど5件なら5件、4件なら4件。履歴がなければ空の配列")
	void fiveFourAndZeroLoans() throws Exception {
		long five = equipment("A001", PC, "MANAGED");
		long four = equipment("A002", PC, "MANAGED");
		long zero = equipment("A003", PC, "MANAGED");
		long user = user("山田太郎", false);
		for (int i = 0; i < 5; i++) {
			loan(five, user, today.minusDays(100 - i * 10L), null, today.minusDays(95 - i * 10L), null, null);
		}
		for (int i = 0; i < 4; i++) {
			loan(four, user, today.minusDays(100 - i * 10L), null, today.minusDays(95 - i * 10L), null, null);
		}
		show(SOUMU, five).andExpect(jsonPath("$.data.loans", hasSize(5)));
		show(SOUMU, four).andExpect(jsonPath("$.data.loans", hasSize(4)));
		show(SOUMU, zero).andExpect(jsonPath("$.data.loans", hasSize(0)));
	}

	@Test
	@DisplayName("同じ日の貸出（貸出・返却・再貸出）は、貸出履歴の id の大きい順（新しいものが先）")
	void sameDayLoansNewestIdFirst() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		LocalDate day = today.minusDays(3);
		long first = loan(id, user, day, null, day, "1回目", null);
		long second = loan(id, user, day, null, day, "2回目", null);
		long third = loan(id, user, day, null, null, "3回目（貸出中）", null);
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.loans[*].id", contains(idAsInt(third), idAsInt(second), idAsInt(first))))
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"));
	}

	@Test
	@DisplayName("取り消された貸出履歴（deleted_at に値がある）は、履歴にも、今の貸出にも出ない。取り消しを除いてから5件にする（取り消し分が枠を取らない）")
	void cancelledLoansAreNotReturned() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		// 取り消されていない返却済みの履歴が5件（貸出日が古い）。そのあとに、貸出日の新しい取り消し済みの履歴を3件入れる
		for (int i = 1; i <= 5; i++) {
			LocalDate lentOn = today.minusDays(100 - i * 10L);
			loan(id, user, lentOn, null, lentOn.plusDays(5), "有効" + i, null);
		}
		long cancelled1 = loan(id, user, today.minusDays(30), null, today.minusDays(20), "取り消し（返却済み）", LocalDateTime.now());
		long cancelled2 = loan(id, user, today.minusDays(10), null, null, "取り消し（貸出中だった）", LocalDateTime.now());
		long cancelled3 = loan(id, user, today.minusDays(2), null, today.minusDays(1), "取り消し（いちばん新しい）", LocalDateTime.now());
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.loans", hasSize(5)))
				.andExpect(jsonPath("$.data.loans[*].memo", contains("有効5", "有効4", "有効3", "有効2", "有効1")))
				.andExpect(jsonPath("$.data.loans[*].id", not(hasItem(idAsInt(cancelled1)))))
				.andExpect(jsonPath("$.data.loans[*].id", not(hasItem(idAsInt(cancelled2)))))
				.andExpect(jsonPath("$.data.loans[*].id", not(hasItem(idAsInt(cancelled3)))))
				// 取り消された貸出中の履歴は、今の貸出にも数えない
				.andExpect(jsonPath("$.data.loanStatus").value("IN_STOCK"))
				.andExpect(jsonPath("$.data.borrowerName").value(nullValue()));
	}

	@Test
	@DisplayName("ほかの備品の貸出履歴は混ざらない")
	void otherEquipmentLoansAreNotMixed() throws Exception {
		long target = equipment("A001", PC, "MANAGED");
		long other = equipment("A002", PC, "MANAGED");
		long user = user("山田太郎", false);
		long mine = loan(target, user, today.minusDays(20), null, today.minusDays(10), "A001 の分", null);
		loan(other, user, today.minusDays(5), null, null, "A002 の分", null);
		show(SOUMU, target)
				.andExpect(jsonPath("$.data.loans", hasSize(1)))
				.andExpect(jsonPath("$.data.loans[0].id").value(mine))
				.andExpect(jsonPath("$.data.loanStatus").value("IN_STOCK"));
	}

	@Test
	@DisplayName("今の貸出が、最新5件に入らない並びのデータでも、貸出状態は貸出中で、借用者の氏名が返る（今の貸出は、履歴とは別に読む。12章 No.9）")
	void currentLoanIsReadSeparately() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		// 実際のシステムでは作れない形（貸出中のまま、あとから別の貸出が入ることになる）。履歴の並びに頼った誤った作りを防ぐための、防御用のデータ。
		// 貸出日の新しい返却済みの履歴が5件あり、貸出中の履歴の貸出日のほうが古い（最新5件に今の貸出が入らない）
		loan(id, user, today.minusDays(100), null, null, "貸出中（貸出日は古い）", null);
		for (int i = 0; i < 5; i++) {
			loan(id, user, today.minusDays(50 - i * 5L), null, today.minusDays(48 - i * 5L), null, null);
		}
		show(SOUMU, id)
				.andExpect(jsonPath("$.data.loans", hasSize(5)))
				// 前提：返す5件に、貸出中（返却日が空）の履歴が入っていない
				.andExpect(jsonPath("$.data.loans[?(@.returnedOn == null)]", hasSize(0)))
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"))
				.andExpect(jsonPath("$.data.borrowerName").value("山田太郎"));
	}

	// ---------------------------------------------------------------- 見つからない・誤り（9章）

	@Test
	@DisplayName("存在しない id：404「対象が見つかりません。」。data・errors は null（9章 No.4）")
	void unknownIdIs404() throws Exception {
		long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM equipment", Long.class);
		show(SOUMU, max + 1000)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value(NOT_FOUND_MESSAGE))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("削除された備品（deleted_at に値がある）：404「対象が見つかりません。」。貸出履歴が残っていても返さない")
	void deletedEquipmentIs404() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		loan(id, user, today.minusDays(10), null, today.minusDays(5), null, null);
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", id);
		show(SOUMU, id)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND_MESSAGE));
		show(IPPAN, id).andExpect(status().isNotFound());
	}

	@ParameterizedTest(name = "id が {0} のとき 404")
	@ValueSource(strings = { "0", "-1", "-9223372036854775808" })
	@DisplayName("id が 0 や負の数：そのような備品はないので 404")
	void zeroOrNegativeIdIs404(String id) throws Exception {
		mockMvc.perform(get("/api/equipment/" + id).with(login(SOUMU)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND_MESSAGE));
	}

	@ParameterizedTest(name = "id が {0} のとき 400")
	@ValueSource(strings = { "abc", "1.5", "99999999999999999999", "9223372036854775808" })
	@DisplayName("id が数でない・Long の範囲を超える：400「入力内容に誤りがあります。」。data・errors は null（9章 No.1）")
	void notANumberIdIs400(String id) throws Exception {
		mockMvc.perform(get("/api/equipment/" + id).with(login(SOUMU)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(BAD_REQUEST_MESSAGE))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------------------------------------------------------------- 読むだけ（8章）

	@Test
	@DisplayName("読むだけ：呼んでも、備品・貸出履歴の行も、version も変わらない")
	void readOnly() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		loan(id, user, today.minusDays(10), null, null, null, null);
		Integer versionBefore = jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, id);
		LocalDateTime updatedBefore = jdbc.queryForObject("SELECT updated_at FROM equipment WHERE id = ?",
				LocalDateTime.class, id);
		Integer loansBefore = jdbc.queryForObject("SELECT COUNT(*) FROM loans", Integer.class);
		show(SOUMU, id).andExpect(status().isOk());
		show(IPPAN, id).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, id))
				.isEqualTo(versionBefore);
		assertThat(jdbc.queryForObject("SELECT updated_at FROM equipment WHERE id = ?", LocalDateTime.class, id))
				.isEqualTo(updatedBefore);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans", Integer.class)).isEqualTo(loansBefore);
	}

	@Test
	@DisplayName("返す値に、パスワードのハッシュなど、返してはいけない項目が入らない（ユーザの氏名だけ）")
	void noSensitiveFields() throws Exception {
		long id = equipment("A001", PC, "MANAGED");
		long user = user("山田太郎", false);
		loan(id, user, today.minusDays(10), null, null, null, null);
		show(SOUMU, id)
				.andExpect(content().string(not(org.hamcrest.Matchers.containsString("password"))))
				.andExpect(content().string(not(org.hamcrest.Matchers.containsString("email"))))
				.andExpect(jsonPath("$.data.loans[0].userId").doesNotExist());
	}

	// ---------------------------------------------------------------- 道具

	ResultActions show(String email, long id) throws Exception {
		return mockMvc.perform(get("/api/equipment/{id}", id).with(login(email)));
	}

	RequestPostProcessor login(String email) {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
		return authentication(new UsernamePasswordAuthenticationToken(new LoginUser(userId, LocalDateTime.now()), null,
				List.of()));
	}

	/** 備品を1つ入れ、ID を返す（必須の項目だけ） */
	long equipment(String managementNo, long categoryId, String status) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at)"
				+ " VALUES (?, ?, ?, NOW(), NOW())", managementNo, categoryId, status);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** 備品を1つ入れ、ID を返す（すべての項目を指定する） */
	long equipmentFull(String managementNo, long categoryId, String status, String maker, String model,
			String serialNo, String size, String resolution, Boolean heightAdjustable, Boolean pivot,
			LocalDate purchasedOn, LocalDate warrantyUntil, LocalDate disposedOn, LocalDate lastConfirmedOn,
			String note) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, maker, model, serial_no, size,"
				+ " resolution, height_adjustable, pivot, purchased_on, warranty_until, disposed_on, last_confirmed_on,"
				+ " note, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())",
				managementNo, categoryId, status, maker, model, serialNo, size, resolution, heightAdjustable, pivot,
				purchasedOn, warrantyUntil, disposedOn, lastConfirmedOn, note);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** ユーザを1人入れ、ID を返す（権限は一般社員。deleted なら削除済み） */
	long user(String name, boolean deleted) {
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, deleted_at, created_at, updated_at)"
				+ " VALUES (?, ?, ?, 'x', 2, ?, NOW(), NOW())", "U" + Integer.toHexString(name.hashCode()), name,
				name.hashCode() + "@example.com",
				deleted ? LocalDateTime.now() : null);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** 貸出履歴を1つ入れ、ID を返す（返却日が空・取り消されていなければ貸出中。取り消すなら deletedAt を入れる） */
	long loan(long equipmentId, long userId, LocalDate lentOn, LocalDate dueOn, LocalDate returnedOn, String memo,
			LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, due_on, returned_on, memo, deleted_at,"
				+ " created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, NOW(), NOW())", equipmentId, userId, lentOn,
				dueOn, returnedOn, memo, deletedAt);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** JSON の数は int になるので、contains の比較用に int にする（テストの ID は小さい） */
	static int idAsInt(long id) {
		return Math.toIntExact(id);
	}
}

package jp.co.highjunk.equipment.api.equipment.mine.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;

/**
 * B-02 備品を借りる（API設計 3.2・4.6、詳細設計 equipment/mine/B-02_備品を借りる.md）のテスト。
 * 書き込みは、テストが終わるたびに元に戻す（@Transactional。基底クラス）。今日は、アプリの時計（Clock）の今日。
 * 失敗するテストは、備品と貸出履歴が、何も変わっていないことまで確かめる。
 * 同時に操作されたときの守りは、EquipmentMineEntryItemLockTest。
 */
@DisplayName("B-02 備品を借りる")
class EquipmentMineEntryItemApiTest extends EquipmentMineApiTestBase {

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_BORROWABLE = "この備品は借りられません。総務へお問い合わせください。";

	static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	static final String DUE_ON_BEFORE_TODAY = "返却予定日は今日以降の日付を入力してください";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

	LocalDate today;

	LocalDate lastMonth;

	@BeforeEach
	void setUp() throws Exception {
		waitIfNearMidnight();
		today = LocalDate.now(clock);
		lastMonth = today.withDayOfMonth(1).minusDays(1);
	}

	// ---------- ログイン・権限（9章 No.2・6） ----------

	@Test
	@DisplayName("ログインしていない：401（ログインしてください）")
	void notLoggedIn() throws Exception {
		mockMvc.perform(post("/api/me/loans").with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content("{\"equipmentId\":1}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("LOAN_SELF がない：403（権限がない文）。備品も貸出履歴も変わらない")
	void noPermission() throws Exception {
		long equipmentId = freeEquipment("B2001");
		long roleId = insertRoleWithoutPermission();
		long userId = insertUser("nopermission@example.com", roleId);
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post("/api/me/loans").with(loginAs(userId)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(equipmentId, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403（権限がない文）。備品も貸出履歴も変わらない")
	void noCsrfToken() throws Exception {
		long equipmentId = freeEquipment("B2002");
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post("/api/me/loans").with(login(IPPAN)).contentType(MediaType.APPLICATION_JSON)
				.content(body(equipmentId, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	// ---------- 成功（3章・5章・7章） ----------

	@Test
	@DisplayName("借りる：201。借用者はログインしている人、貸出日は今日、返却予定日はそのまま。備品の最終確認日が今日・version+1・更新日時・更新者。data は B-01 の items の1件と同じ形")
	void borrow() throws Exception {
		long equipmentId = equipment("B2010", "MANAGED", 1, "Lenovo", "ThinkPad X1", lastMonth);
		Map<String, Object> before = state(equipmentId);
		LocalDate due = today.plusDays(7);
		LocalDateTime start = LocalDateTime.now(clock).minusSeconds(2);

		borrow(IPPAN, body(equipmentId, due.toString()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value(201))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.loanId").isNumber())
				.andExpect(jsonPath("$.data.equipmentId").value(equipmentId))
				.andExpect(jsonPath("$.data.managementNo").value("B2010"))
				.andExpect(jsonPath("$.data.categoryName").value("PC"))
				.andExpect(jsonPath("$.data.maker").value("Lenovo"))
				.andExpect(jsonPath("$.data.model").value("ThinkPad X1"))
				.andExpect(jsonPath("$.data.lentOn").value(today.toString()))
				.andExpect(jsonPath("$.data.dueOn").value(due.toString()))
				.andExpect(jsonPath("$.data.overdue").value(false))
				.andExpect(jsonPath("$.data.lastConfirmedOn").value(today.toString()))
				.andExpect(jsonPath("$.data.confirmedThisMonth").value(true));
		LocalDateTime end = LocalDateTime.now(clock).plusSeconds(2);

		Map<String, Object> loan = onlyLoan(equipmentId);
		assertThat(longOf(loan, "user_id")).isEqualTo(userId(IPPAN));
		assertThat(loan.get("lent_on").toString()).isEqualTo(today.toString());
		assertThat(loan.get("due_on").toString()).isEqualTo(due.toString());
		assertThat(loan.get("returned_on")).isNull();
		assertThat(loan.get("memo")).isNull();
		assertThat(loan.get("deleted_at")).isNull();
		assertThat(intOf(loan, "version")).isEqualTo(0);
		assertThat(longOf(loan, "active_equipment_id")).isEqualTo(equipmentId);
		assertThat(longOf(loan, "created_by")).isEqualTo(userId(IPPAN));
		assertThat(longOf(loan, "updated_by")).isEqualTo(userId(IPPAN));
		assertThat(timeOf(loan, "created_at")).isBetween(start, end);
		assertThat(timeOf(loan, "updated_at")).isBetween(start, end);

		Map<String, Object> after = state(equipmentId);
		assertThat(after.get("last_confirmed_on").toString()).isEqualTo(today.toString());
		assertThat(intOf(after, "version")).isEqualTo(intOf(before, "version") + 1);
		assertThat(longOf(after, "updated_by")).isEqualTo(userId(IPPAN));
		assertThat(timeOf(after, "updated_at")).isBetween(start, end);
		assertThat(after.get("status")).isEqualTo("MANAGED");
	}

	@Test
	@DisplayName("返した loanId は、作った貸出履歴の ID。メーカー・モデルがない備品は null で返る")
	void loanIdMatchesAndNullable() throws Exception {
		long equipmentId = equipment("B2011", "MANAGED", 2, null, null, lastMonth);
		borrow(IPPAN, body(equipmentId, null)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.loanId").value(longOf(onlyLoan(equipmentId), "id")))
				.andExpect(jsonPath("$.data.categoryName").value("ヘッドセット"))
				.andExpect(jsonPath("$.data.maker").value(nullValue()))
				.andExpect(jsonPath("$.data.model").value(nullValue()));
	}

	@Test
	@DisplayName("返却予定日は、なくても借りられる（項目なし・null）。null で返り、貸出履歴の due_on も空")
	void borrowWithoutDueOn() throws Exception {
		long noField = freeEquipment("B2020");
		borrow(IPPAN, "{\"equipmentId\":" + noField + "}").andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.dueOn").value(nullValue()))
				.andExpect(jsonPath("$.data.overdue").value(false));
		assertThat(onlyLoan(noField).get("due_on")).isNull();

		long explicitNull = freeEquipment("B2021");
		borrow(IPPAN, "{\"equipmentId\":" + explicitNull + ",\"dueOn\":null}").andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.dueOn").value(nullValue()));
		assertThat(onlyLoan(explicitNull).get("due_on")).isNull();
	}

	@Test
	@DisplayName("返却予定日が今日なら借りられる（境界）。overdue は false")
	void dueOnToday() throws Exception {
		long equipmentId = freeEquipment("B2022");
		borrow(IPPAN, body(equipmentId, today.toString())).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.dueOn").value(today.toString()))
				.andExpect(jsonPath("$.data.overdue").value(false));
		assertThat(onlyLoan(equipmentId).get("due_on").toString()).isEqualTo(today.toString());
	}

	@Test
	@DisplayName("貸出日・借用者は受け取らない：送っても使わず、貸出日は今日、借用者はログインしている人")
	void ignoresLentOnAndUser() throws Exception {
		long equipmentId = freeEquipment("B2030");
		borrow(IPPAN, "{\"equipmentId\":" + equipmentId + ",\"userId\":" + userId(SOUMU)
				+ ",\"lentOn\":\"2020-01-01\",\"returnedOn\":\"2020-01-02\",\"memo\":\"送られたメモ\"}")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.lentOn").value(today.toString()));
		Map<String, Object> loan = onlyLoan(equipmentId);
		assertThat(longOf(loan, "user_id")).isEqualTo(userId(IPPAN));
		assertThat(loan.get("lent_on").toString()).isEqualTo(today.toString());
		assertThat(loan.get("returned_on")).isNull();
		assertThat(loan.get("memo")).isNull();
	}

	@Test
	@DisplayName("総務も、この API では自分の分だけ借りる（借用者は総務本人）")
	void soumuBorrowsOwn() throws Exception {
		long equipmentId = freeEquipment("B2031");
		borrow(SOUMU, body(equipmentId, null)).andExpect(status().isCreated());
		assertThat(longOf(onlyLoan(equipmentId), "user_id")).isEqualTo(userId(SOUMU));
	}

	@Test
	@DisplayName("返済済みの備品・取り消された貸出履歴のある備品は、また借りられる。前の貸出履歴は変わらず、新しい行が増える")
	void borrowAgain() throws Exception {
		long returnedEq = freeEquipment("B2040");
		long oldReturned = loan(returnedEq, userId(SOUMU), today.minusDays(9), null, today.minusDays(3));
		borrow(IPPAN, body(returnedEq, null)).andExpect(status().isCreated());
		assertThat(loanCount(returnedEq)).isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, oldReturned)
				.toString()).isEqualTo(today.minusDays(3).toString());

		long cancelledEq = freeEquipment("B2041");
		long cancelled = loan(cancelledEq, userId(SOUMU), today.minusDays(5), null, null);
		jdbc.update("UPDATE loans SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), cancelled);
		borrow(IPPAN, body(cancelledEq, null)).andExpect(status().isCreated());
		// 取り消された行は残り（deleted_at がある）、取り消されていない貸出履歴が新しく1つ増える
		assertThat(loanCount(cancelledEq)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ?", Long.class, cancelledEq))
				.isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT deleted_at FROM loans WHERE id = ?", Object.class, cancelled))
				.isNotNull();
	}

	// ---------- 形の誤り（9章 No.1・6章） ----------

	@Test
	@DisplayName("equipmentId がない・null・数でない、日付の形が違う、JSON が壊れている、本文がない：errors なしの 400（入力内容に誤りがあります）。何も変わらない")
	void badShape() throws Exception {
		long equipmentId = freeEquipment("B2050");
		Map<String, Object> before = state(equipmentId);
		String[] bodies = { "{}", "{\"equipmentId\":null}", "{\"dueOn\":\"" + today + "\"}",
				"{\"equipmentId\":\"abc\"}", "{\"equipmentId\":" + equipmentId + ",\"dueOn\":\"2026-13-45\"}",
				"{\"equipmentId\":" + equipmentId + ",\"dueOn\":\"あした\"}", "{\"equipmentId\":", "" };
		for (String json : bodies) {
			borrow(IPPAN, json).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	// ---------- 業務のチェック（4章の7・9章 No.3〜5） ----------

	@Test
	@DisplayName("返却予定日が今日より前：400。errors に入力欄 dueOn の文。何も変わらない")
	void dueOnBeforeToday() throws Exception {
		long equipmentId = freeEquipment("B2060");
		Map<String, Object> before = state(equipmentId);
		borrow(IPPAN, body(equipmentId, today.minusDays(1).toString())).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("dueOn"))
				.andExpect(jsonPath("$.errors[0].message").value(DUE_ON_BEFORE_TODAY));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("管理中でない（廃棄・不明）・削除された・ない備品：400（この備品は借りられません）。貸出履歴は増えない")
	void notBorrowable() throws Exception {
		long disposed = equipment("B2070", "DISPOSED", 1, null, null, lastMonth);
		long missing = equipment("B2071", "MISSING", 1, null, null, lastMonth);
		long deleted = freeEquipment("B2072");
		jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), deleted);
		Map<String, Object> beforeDisposed = state(disposed);
		Map<String, Object> beforeMissing = state(missing);
		Map<String, Object> beforeDeleted = state(deleted);

		for (long id : new long[] { disposed, missing, deleted, 999_999_999L }) {
			borrow(IPPAN, body(id, null)).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(NOT_BORROWABLE))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		assertThat(state(disposed)).isEqualTo(beforeDisposed);
		assertThat(state(missing)).isEqualTo(beforeMissing);
		assertThat(state(deleted)).isEqualTo(beforeDeleted);
	}

	@Test
	@DisplayName("すでに貸し出されている：409（この備品はすでに貸し出されています）。ほかの人が借りていても、自分が借りていても同じ。何も変わらない")
	void alreadyLent() throws Exception {
		long othersEq = freeEquipment("B2080");
		long others = loan(othersEq, userId(SOUMU), today.minusDays(2), null, null);
		long ownEq = freeEquipment("B2081");
		loan(ownEq, userId(IPPAN), today.minusDays(2), null, null);
		Map<String, Object> beforeOthers = state(othersEq);
		Map<String, Object> beforeOwn = state(ownEq);

		borrow(IPPAN, body(othersEq, null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.message").value(ALREADY_LENT))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		borrow(IPPAN, body(ownEq, null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(ALREADY_LENT));

		assertThat(state(othersEq)).isEqualTo(beforeOthers);
		assertThat(state(ownEq)).isEqualTo(beforeOwn);
		assertThat(longOf(onlyLoan(othersEq), "id")).isEqualTo(others);
	}

	@Test
	@DisplayName("守れないものが2つ以上あるとき、先のものを返す：管理中でない → 貸出中 → 返却予定日")
	void order() throws Exception {
		long disposedAndLent = equipment("B2090", "DISPOSED", 1, null, null, lastMonth);
		loan(disposedAndLent, userId(SOUMU), today.minusDays(2), null, null);
		borrow(IPPAN, body(disposedAndLent, today.minusDays(1).toString())).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(NOT_BORROWABLE))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		long lentAndPastDue = freeEquipment("B2091");
		loan(lentAndPastDue, userId(SOUMU), today.minusDays(2), null, null);
		borrow(IPPAN, body(lentAndPastDue, today.minusDays(1).toString())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(ALREADY_LENT));

		long missingAndPastDue = equipment("B2092", "MISSING", 1, null, null, lastMonth);
		borrow(IPPAN, body(missingAndPastDue, today.minusDays(1).toString())).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(NOT_BORROWABLE))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------- 道具 ----------

	/** 管理中で、借りられていない備品を入れ、ID を返す（最終確認日は先月） */
	long freeEquipment(String managementNo) {
		return equipment(managementNo, "MANAGED", 1, "テスト", "T-1", lastMonth);
	}

	static String body(long equipmentId, String dueOn) {
		return dueOn == null ? "{\"equipmentId\":" + equipmentId + "}"
				: "{\"equipmentId\":" + equipmentId + ",\"dueOn\":\"" + dueOn + "\"}";
	}

	ResultActions borrow(String email, String json) throws Exception {
		return mockMvc.perform(post("/api/me/loans").with(login(email)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	/** 備品の、変わるかもしれない列と、貸出履歴の数を読む（失敗したときに、何も変わっていないことを確かめるため） */
	Map<String, Object> state(long equipmentId) {
		return jdbc.queryForMap("SELECT e.last_confirmed_on, e.version, e.updated_by, e.updated_at, e.status,"
				+ " e.deleted_at, (SELECT COUNT(*) FROM loans l WHERE l.equipment_id = e.id) AS loan_count"
				+ " FROM equipment e WHERE e.id = ?", equipmentId);
	}

	long loanCount(long equipmentId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND deleted_at IS NULL",
				Long.class, equipmentId);
	}

	/** その備品の貸出履歴が1つだけであることを確かめて、その行を読む */
	Map<String, Object> onlyLoan(long equipmentId) {
		assertThat(loanCount(equipmentId)).isEqualTo(1);
		return jdbc.queryForMap("SELECT id, user_id, lent_on, due_on, returned_on, memo, active_equipment_id,"
				+ " deleted_at, version, created_at, created_by, updated_at, updated_by FROM loans"
				+ " WHERE equipment_id = ? AND deleted_at IS NULL", equipmentId);
	}

	static int intOf(Map<String, Object> row, String key) {
		return ((Number) row.get(key)).intValue();
	}

	static long longOf(Map<String, Object> row, String key) {
		return ((Number) row.get(key)).longValue();
	}

	static LocalDateTime timeOf(Map<String, Object> row, String key) {
		Object value = row.get(key);
		return value instanceof LocalDateTime time ? time : ((Timestamp) value).toLocalDateTime();
	}
}

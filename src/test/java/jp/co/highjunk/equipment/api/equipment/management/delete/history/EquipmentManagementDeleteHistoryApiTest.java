package jp.co.highjunk.equipment.api.equipment.management.delete.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;

/**
 * D-03 貸出履歴を取り消す（API設計 3.4、詳細設計 equipment/management/D-03_貸出履歴を取り消す.md）のテスト。
 * ログインのしかたと最初のデータは testsupport.EquipmentMineApiTestBase（総務 soumu@example.com は LOAN_MANAGE を持ち、
 * 一般社員 ippan@example.com は持たない）。書き込みは、テストが終わるたびに元に戻す（@Transactional。基底クラス）。
 * 期待する文は、メッセージ一覧・詳細設計 9章のとおりに、このテストに書く（コードの定数は使わない）。
 * 失敗するテストは、貸出履歴と備品が、何も変わっていないことまで確かめる。
 * 同時に操作されたときの守りは EquipmentManagementDeleteHistoryLockTest。
 */
@DisplayName("D-03 貸出履歴を取り消す")
@ExtendWith(OutputCaptureExtension.class)
class EquipmentManagementDeleteHistoryApiTest extends EquipmentMineApiTestBase {

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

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
	@DisplayName("ログインしていない：401（ログインしてください）。貸出履歴は変わらない")
	void notLoggedIn() throws Exception {
		long loanId = returnedLoan("D3001");
		Map<String, Object> before = loanRow(loanId);
		mockMvc.perform(delete(path(loanId)).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("LOAN_MANAGE がない（一般社員）：403（権限がない文）。貸出履歴は変わらない")
	void noPermission() throws Exception {
		long loanId = returnedLoan("D3002");
		Map<String, Object> before = loanRow(loanId);
		cancel(IPPAN, loanId)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("権限項目を1つも持たない人：403（権限がない文）。貸出履歴は変わらない")
	void noPermissionRole() throws Exception {
		long loanId = returnedLoan("D3003");
		long userId = insertUser("nopermission-d03@example.com", insertRoleWithoutPermission());
		Map<String, Object> before = loanRow(loanId);
		mockMvc.perform(delete(path(loanId)).with(loginAs(userId)).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403（権限がない文）。貸出履歴は変わらない")
	void noCsrfToken() throws Exception {
		long loanId = returnedLoan("D3004");
		Map<String, Object> before = loanRow(loanId);
		mockMvc.perform(delete(path(loanId)).with(login(SOUMU)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	// ---------- 成功（3章・5章・7章） ----------

	@Test
	@DisplayName("返却済みの履歴を取り消す：200（data は null）。deleted_at に今の日時、version+1、更新した人は総務。備品は何も変わらない（最終確認日・version・更新日時・更新した人）")
	void cancelReturnedLoan() throws Exception {
		long equipmentId = equipment("D3010", "MANAGED", 1, "Lenovo", "ThinkPad X1", today.minusDays(40));
		long loanId = loan(equipmentId, ippanId, today.minusDays(10), today.minusDays(3), today.minusDays(4), "返しました");
		Map<String, Object> equipmentBefore = equipmentRow(equipmentId);
		Map<String, Object> before = loanRow(loanId);
		LocalDateTime start = LocalDateTime.now(clock).minusSeconds(2);

		cancel(SOUMU, loanId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		Map<String, Object> after = loanRow(loanId);
		assertThat(time(after, "deleted_at"))
				.isBetween(start, LocalDateTime.now(clock).plusSeconds(2));
		assertThat(after.get("version")).isEqualTo((Integer) before.get("version") + 1);
		assertThat(after.get("updated_by")).isEqualTo(soumuId);
		assertThat(time(after, "updated_at"))
				.isBetween(start, LocalDateTime.now(clock).plusSeconds(2));
		// 取り消す前と変わらない列
		for (String column : List.of("equipment_id", "user_id", "lent_on", "due_on", "returned_on", "memo", "created_at")) {
			assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
		}
		// 備品は、押さえない・書き換えない（最終確認日・version・更新日時・更新した人もそのまま）
		assertThat(equipmentRow(equipmentId)).isEqualTo(equipmentBefore);
	}

	@Test
	@DisplayName("貸出中の履歴を取り消す：200。貸出履歴は取り消され、その備品は保管中に戻る（active_equipment_id が空。備品1件の API で IN_STOCK・borrowerName は null）。備品は何も変わらない")
	void cancelLentLoan() throws Exception {
		long equipmentId = equipment("D3011", "MANAGED", 1, "Dell", "Latitude", today.minusDays(40));
		long loanId = loan(equipmentId, ippanId, today.minusDays(2), today.plusDays(5), null);
		Map<String, Object> equipmentBefore = equipmentRow(equipmentId);
		assertThat(activeEquipmentId(loanId)).isEqualTo(equipmentId);
		mockMvc.perform(get("/api/equipment/" + equipmentId).with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"));

		cancel(SOUMU, loanId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value(200));

		assertThat(loanRow(loanId).get("deleted_at")).isNotNull();
		assertThat(activeEquipmentId(loanId)).isNull();
		mockMvc.perform(get("/api/equipment/" + equipmentId).with(login(SOUMU)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.loanStatus").value("IN_STOCK"))
				.andExpect(jsonPath("$.data.borrowerName").value(nullValue()))
				.andExpect(jsonPath("$.data.loans.length()").value(0));
		assertThat(equipmentRow(equipmentId)).isEqualTo(equipmentBefore);
	}

	@Test
	@DisplayName("取り消した貸出中の行は、貸出の重複禁止から外れる：同じ備品に、新しい貸出（返却日が空）を足せる")
	void canLendAgainAfterCancel() throws Exception {
		long equipmentId = equipment("D3012", "MANAGED", 1, null, null, today.minusDays(10));
		long loanId = loan(equipmentId, ippanId, today.minusDays(2), null, null);

		cancel(SOUMU, loanId).andExpect(status().isOk());

		long newLoanId = loan(equipmentId, soumuId, today, null, null);
		assertThat(activeEquipmentId(newLoanId)).isEqualTo(equipmentId);
	}

	@Test
	@DisplayName("ほかの人（借用者本人でない総務）の履歴も取り消せる。同じ備品のほかの履歴・ほかの備品の履歴は変わらない")
	void cancelOnlyTheTarget() throws Exception {
		long equipmentId = equipment("D3013", "MANAGED", 1, null, null, today.minusDays(60));
		long old = loan(equipmentId, ippanId, today.minusDays(30), null, today.minusDays(25));
		long target = loan(equipmentId, soumuId, today.minusDays(20), null, today.minusDays(15));
		long latest = loan(equipmentId, ippanId, today.minusDays(5), today.plusDays(2), null);
		long otherEquipment = equipment("D3014", "MANAGED", 1, null, null, today.minusDays(60));
		long otherLoan = loan(otherEquipment, ippanId, today.minusDays(5), null, null);
		Map<String, Object> oldBefore = loanRow(old);
		Map<String, Object> latestBefore = loanRow(latest);
		Map<String, Object> otherBefore = loanRow(otherLoan);

		cancel(SOUMU, target).andExpect(status().isOk());

		assertThat(loanRow(target).get("deleted_at")).isNotNull();
		assertThat(loanRow(old)).isEqualTo(oldBefore);
		assertThat(loanRow(latest)).isEqualTo(latestBefore);
		assertThat(loanRow(otherLoan)).isEqualTo(otherBefore);
		// 間の履歴を取り除いても、残った履歴は、貸出中の1件が先頭のまま（備品1件の API）
		mockMvc.perform(get("/api/equipment/" + equipmentId).with(login(SOUMU)))
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"))
				.andExpect(jsonPath("$.data.loans.length()").value(2));
	}

	@Test
	@DisplayName("管理状態が廃棄・不明の備品の履歴も、備品が削除済みの履歴も取り消せる（制限しない）。備品は何も変わらない")
	void cancelRegardlessOfEquipmentState() throws Exception {
		long disposed = equipment("D3020", "DISPOSED", 1, null, null, today.minusDays(60));
		long missing = equipment("D3021", "MISSING", 1, null, null, today.minusDays(60));
		long deleted = equipment("D3022", "MANAGED", 1, null, null, today.minusDays(60));
		long disposedLoan = loan(disposed, ippanId, today.minusDays(30), null, today.minusDays(20));
		long missingLoan = loan(missing, ippanId, today.minusDays(30), null, null);
		long deletedLoan = loan(deleted, ippanId, today.minusDays(30), null, null);
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", deleted);
		Map<String, Object> disposedBefore = equipmentRow(disposed);
		Map<String, Object> missingBefore = equipmentRow(missing);
		Map<String, Object> deletedBefore = equipmentRow(deleted);

		cancel(SOUMU, disposedLoan).andExpect(status().isOk());
		cancel(SOUMU, missingLoan).andExpect(status().isOk());
		cancel(SOUMU, deletedLoan).andExpect(status().isOk());

		for (long id : List.of(disposedLoan, missingLoan, deletedLoan)) {
			assertThat(loanRow(id).get("deleted_at")).as("loan " + id).isNotNull();
		}
		assertThat(equipmentRow(disposed)).isEqualTo(disposedBefore);
		assertThat(equipmentRow(missing)).isEqualTo(missingBefore);
		assertThat(equipmentRow(deleted)).isEqualTo(deletedBefore);
	}

	@Test
	@DisplayName("本文の version を送らなくても取り消せる。ほかの人が先に直して version が進んでいても、取り消す（version を比べない）")
	void ignoresVersion() throws Exception {
		long loanId = returnedLoan("D3030");
		jdbc.update("UPDATE loans SET version = 7 WHERE id = ?", loanId);

		cancel(SOUMU, loanId).andExpect(status().isOk());

		assertThat(loanRow(loanId).get("deleted_at")).isNotNull();
		assertThat(loanRow(loanId).get("version")).isEqualTo(8);
	}

	@Test
	@DisplayName("ログに、取り消した貸出履歴の ID と備品の ID だけを出す（メモ・氏名・メールアドレスは出さない）")
	void logsWithoutPersonalData(CapturedOutput output) throws Exception {
		long equipmentId = equipment("D3040", "MANAGED", 1, null, null, today.minusDays(60));
		long loanId = loan(equipmentId, ippanId, today.minusDays(10), null, today.minusDays(5), "ひみつのメモ");

		cancel(SOUMU, loanId).andExpect(status().isOk());

		assertThat(output.getAll()).contains("貸出履歴を取り消しました（loanId=" + loanId + ", equipmentId=" + equipmentId + "）");
		assertThat(output.getAll()).doesNotContain("ひみつのメモ").doesNotContain(IPPAN)
				.doesNotContain(jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, ippanId));
	}

	// ---------- 見つからない・数でない（6章・9章 No.1・2） ----------

	@Test
	@DisplayName("ない貸出履歴の ID：404（対象が見つかりません。）。何も変わらない")
	void notFound() throws Exception {
		long loanId = returnedLoan("D3050");
		Map<String, Object> before = loanRow(loanId);
		long missingId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 1000 FROM loans", Long.class);

		cancel(SOUMU, missingId)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("すでに取り消された履歴：404（対象が見つかりません。）。deleted_at・version は変わらない。2回目の取り消しも同じ")
	void alreadyCancelled() throws Exception {
		long loanId = returnedLoan("D3051");

		cancel(SOUMU, loanId).andExpect(status().isOk());
		Map<String, Object> afterFirst = loanRow(loanId);

		cancel(SOUMU, loanId)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND));
		assertThat(loanRow(loanId)).isEqualTo(afterFirst);
	}

	@Test
	@DisplayName("権限のない人（一般社員）が数でない ID を送ると、403 ではなく 400（パスの型の変換が先。10章）。何も変わらない")
	void idNotNumberBeforePermission() throws Exception {
		long loanId = returnedLoan("D3053");
		Map<String, Object> before = loanRow(loanId);
		mockMvc.perform(delete("/api/loans/abc").with(login(IPPAN)).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("貸出履歴の ID が数でない（abc・小数・桁あふれ）：400（入力内容に誤りがあります。errors は null）。何も変わらない")
	void idNotNumber() throws Exception {
		long loanId = returnedLoan("D3052");
		Map<String, Object> before = loanRow(loanId);
		for (String id : List.of("abc", "1.5", "99999999999999999999")) {
			mockMvc.perform(delete("/api/loans/" + id).with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	// ---------- 道具 ----------

	static String path(long loanId) {
		return "/api/loans/" + loanId;
	}

	ResultActions cancel(String email, long loanId) throws Exception {
		return mockMvc.perform(delete(path(loanId)).with(login(email)).with(CsrfTestHelper.csrfToken(mockMvc)));
	}

	/** 返却済みの貸出履歴を、新しい備品に1つ入れる */
	long returnedLoan(String managementNo) {
		long equipmentId = equipment(managementNo, "MANAGED", 1, null, null, today.minusDays(40));
		return loan(equipmentId, ippanId, today.minusDays(10), today.minusDays(3), today.minusDays(4));
	}

	Map<String, Object> loanRow(long loanId) {
		return jdbc.queryForMap("SELECT * FROM loans WHERE id = ?", loanId);
	}

	Map<String, Object> equipmentRow(long equipmentId) {
		return jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", equipmentId);
	}

	/** 行の日時の列を LocalDateTime で読む（ドライバによって Timestamp で返ることもある） */
	static LocalDateTime time(Map<String, Object> row, String key) {
		Object value = row.get(key);
		return value instanceof LocalDateTime t ? t : ((java.sql.Timestamp) value).toLocalDateTime();
	}

	Long activeEquipmentId(long loanId) {
		return jdbc.queryForObject("SELECT active_equipment_id FROM loans WHERE id = ?", Long.class, loanId);
	}
}

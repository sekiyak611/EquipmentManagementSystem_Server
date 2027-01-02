package jp.co.highjunk.equipment.api.equipment.management.update.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;

/**
 * D-02 貸出履歴を直す（API設計 3.4、詳細設計 equipment/management/D-02_貸出履歴を直す.md）のテスト。
 * ログインのしかたと最初のデータは testsupport.EquipmentMineApiTestBase（総務 soumu@example.com は LOAN_MANAGE を持ち、
 * 一般社員 ippan@example.com は持たない）。書き込みは、テストが終わるたびに元に戻す（@Transactional。基底クラス）。今日は、アプリの時計（Clock）の今日。
 * 期待する文は、メッセージ一覧・詳細設計 6章・9章のとおりに、このテストに書く（コードの定数は使わない）。
 * 失敗するテストは、貸出履歴と備品が、何も変わっていないことまで確かめる。
 * 業務チェック（日付の決まり・期間の重なり）の境目は EquipmentManagementUpdateHistoryValidatorTest、
 * 同時に操作されたときの守りは EquipmentManagementUpdateHistoryLockTest。
 */
@DisplayName("D-02 貸出履歴を直す")
@ExtendWith(OutputCaptureExtension.class)
class EquipmentManagementUpdateHistoryApiTest extends EquipmentMineApiTestBase {

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

	static final String VERSION_CONFLICT = "ほかの人が先にこの履歴を更新しました。画面を開き直して、最新の内容を確かめてください。";

	static final String BORROWER_REQUIRED = "借用者を選んでください";

	static final String LENT_ON_FUTURE = "貸出日は今日以前の日付を入力してください";

	static final String DUE_BEFORE_LENT = "返却予定日は貸出日以降の日付を入力してください";

	static final String RETURNED_FUTURE = "返却日は今日以前の日付を入力してください";

	static final String RETURNED_BEFORE_LENT = "返却日は貸出日以降にしてください";

	static final String NEWER_EXISTS = "この履歴より新しい履歴があるため、返却日は空にできません";

	static final String EQUIPMENT_DELETED = "削除された備品の履歴は、返却日を空にできません";

	static final String MEMO_TOO_LONG = "メモは200文字以内で入力してください";

	static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy/MM/dd");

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

	// ---------- ログイン・権限（9章 No.8・9、10章） ----------

	@Test
	@DisplayName("ログインしていない：401（ログインしてください）。貸出履歴は変わらない")
	void notLoggedIn() throws Exception {
		long loanId = returnedLoan("D2001");
		Map<String, Object> before = loanRow(loanId);
		mockMvc.perform(put(path(loanId)).with(CsrfTestHelper.csrfToken(mockMvc)).contentType(MediaType.APPLICATION_JSON)
				.content(body(ippanId, today.minusDays(10), null, today.minusDays(4), null, 0)))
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
		long loanId = returnedLoan("D2002");
		Map<String, Object> before = loanRow(loanId);
		update(IPPAN, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), "直す", 0))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("権限項目を1つも持たない人：403（権限がない文）。貸出履歴は変わらない")
	void noPermissionRole() throws Exception {
		long loanId = returnedLoan("D2003");
		long userId = insertUser("nopermission-d02@example.com", insertRoleWithoutPermission());
		Map<String, Object> before = loanRow(loanId);
		mockMvc.perform(put(path(loanId)).with(loginAs(userId)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(ippanId, today.minusDays(10), null, today.minusDays(4), "直す", 0)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403（権限がない文）。貸出履歴は変わらない")
	void noCsrfToken() throws Exception {
		long loanId = returnedLoan("D2004");
		Map<String, Object> before = loanRow(loanId);
		mockMvc.perform(put(path(loanId)).with(login(SOUMU)).contentType(MediaType.APPLICATION_JSON)
				.content(body(ippanId, today.minusDays(10), null, today.minusDays(4), "直す", 0)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("権限のない人が、userId を空にして送ると 403 ではなく 400（形式のチェックが先。10章）。データは変わらない")
	void formatCheckBeforePermission() throws Exception {
		long loanId = returnedLoan("D2005");
		Map<String, Object> before = loanRow(loanId);
		update(IPPAN, loanId, "{\"lentOn\":\"" + today.minusDays(10) + "\",\"version\":0}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	// ---------- 成功（3章・5章） ----------

	@Test
	@DisplayName("全項目を直す：200。借用者・貸出日・返却予定日・返却日・メモが変わり、version+1・更新した人は総務。備品・作った日時・作った人は変わらない。data は直した1件")
	void updateAllFields() throws Exception {
		long equipmentId = equipment("D2010", "MANAGED", 1, "Lenovo", "ThinkPad X1", today.minusDays(40));
		long loanId = loan(equipmentId, ippanId, today.minusDays(10), today.minusDays(3), today.minusDays(4), "旧メモ");
		jdbc.update("UPDATE loans SET created_by = ?, version = 2 WHERE id = ?", ippanId, loanId);
		Map<String, Object> equipmentBefore = equipmentRow(equipmentId);
		Map<String, Object> before = loanRow(loanId);
		LocalDateTime start = LocalDateTime.now(clock).minusSeconds(2);
		LocalDate lentOn = today.minusDays(12);
		LocalDate dueOn = today.minusDays(5);
		LocalDate returnedOn = today.minusDays(6);

		update(SOUMU, loanId, body(soumuId, lentOn, dueOn, returnedOn, "新しいメモ", 2))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.id").value(loanId))
				.andExpect(jsonPath("$.data.equipmentId").value(equipmentId))
				.andExpect(jsonPath("$.data.managementNo").value("D2010"))
				.andExpect(jsonPath("$.data.userId").value(soumuId))
				.andExpect(jsonPath("$.data.borrowerName").value(nameOf(soumuId)))
				.andExpect(jsonPath("$.data.lentOn").value(lentOn.toString()))
				.andExpect(jsonPath("$.data.dueOn").value(dueOn.toString()))
				.andExpect(jsonPath("$.data.returnedOn").value(returnedOn.toString()))
				.andExpect(jsonPath("$.data.memo").value("新しいメモ"));

		Map<String, Object> after = loanRow(loanId);
		assertThat(after.get("user_id")).isEqualTo(soumuId);
		assertThat(after.get("lent_on").toString()).isEqualTo(lentOn.toString());
		assertThat(after.get("due_on").toString()).isEqualTo(dueOn.toString());
		assertThat(after.get("returned_on").toString()).isEqualTo(returnedOn.toString());
		assertThat(after.get("memo")).isEqualTo("新しいメモ");
		assertThat(after.get("version")).isEqualTo(3);
		assertThat(after.get("updated_by")).isEqualTo(soumuId);
		assertThat(time(after, "updated_at")).isBetween(start, LocalDateTime.now(clock).plusSeconds(2));
		// 変わらない列
		for (String column : List.of("equipment_id", "created_at", "created_by", "deleted_at")) {
			assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
		}
		// 備品の行は、押さえない・書き換えない（最終確認日・version・更新日時・更新した人もそのまま）
		assertThat(equipmentRow(equipmentId)).isEqualTo(equipmentBefore);
	}

	@Test
	@DisplayName("PUT は置き換え：返却予定日・返却日・メモを送らない（null）と、空になる。貸出中に戻り、貸出の重複禁止の列（active_equipment_id）に備品の ID が入る")
	void updateReplacesWithEmpty() throws Exception {
		long equipmentId = equipment("D2011", "MANAGED", 1, null, null, today.minusDays(40));
		long loanId = loan(equipmentId, ippanId, today.minusDays(10), today.minusDays(3), today.minusDays(4), "旧メモ");
		assertThat(activeEquipmentId(loanId)).isNull();

		update(SOUMU, loanId, "{\"userId\":" + ippanId + ",\"lentOn\":\"" + today.minusDays(10) + "\",\"version\":0}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.dueOn").value(nullValue()))
				.andExpect(jsonPath("$.data.returnedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.memo").value(nullValue()));

		Map<String, Object> after = loanRow(loanId);
		assertThat(after.get("due_on")).isNull();
		assertThat(after.get("returned_on")).isNull();
		assertThat(after.get("memo")).isNull();
		assertThat(activeEquipmentId(loanId)).isEqualTo(equipmentId);
	}

	@Test
	@DisplayName("ほかの人の履歴（借用者本人でない総務が、一般社員の履歴）も直せる。同じ備品のほかの履歴・ほかの備品の履歴は変わらない")
	void updateOnlyTarget() throws Exception {
		long equipmentId = equipment("D2012", "MANAGED", 1, null, null, today.minusDays(60));
		long other = loan(equipmentId, soumuId, today.minusDays(30), null, today.minusDays(25));
		long target = loan(equipmentId, ippanId, today.minusDays(20), null, today.minusDays(15));
		long otherEquipment = equipment("D2013", "MANAGED", 1, null, null, today.minusDays(60));
		long otherLoan = loan(otherEquipment, ippanId, today.minusDays(20), null, null);
		Map<String, Object> otherBefore = loanRow(other);
		Map<String, Object> otherLoanBefore = loanRow(otherLoan);

		update(SOUMU, target, body(ippanId, today.minusDays(20), null, today.minusDays(16), "直した", 0)).andExpect(status().isOk());

		assertThat(loanRow(target).get("memo")).isEqualTo("直した");
		assertThat(loanRow(other)).isEqualTo(otherBefore);
		assertThat(loanRow(otherLoan)).isEqualTo(otherLoanBefore);
	}

	@Test
	@DisplayName("メモ：前後の空白（全角も）を取って保存する。空白だけなら null（直す前のメモも消える）。200文字ちょうどは通る")
	void memoHandling() throws Exception {
		long equipmentId = equipment("D2014", "MANAGED", 1, null, null, today.minusDays(40));
		long loanId = loan(equipmentId, ippanId, today.minusDays(10), null, today.minusDays(4), "旧メモ");

		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), "　 前後に空白 　", 0))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.memo").value("前後に空白"));
		assertThat(loanRow(loanId).get("memo")).isEqualTo("前後に空白");

		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), " 　 ", 1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.memo").value(nullValue()));
		assertThat(loanRow(loanId).get("memo")).isNull();

		String max = "あ".repeat(200);
		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), " " + max + "　", 2))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.memo").value(max));
		assertThat(loanRow(loanId).get("memo")).isEqualTo(max);
	}

	@Test
	@DisplayName("境目：貸出日が今日・返却日が今日・返却予定日が貸出日と同じ・返却日が貸出日と同じ（0日の貸出）は通る")
	void boundariesPass() throws Exception {
		long equipmentId = equipment("D2015", "MANAGED", 1, null, null, today.minusDays(40));
		long loanId = loan(equipmentId, ippanId, today.minusDays(10), null, today.minusDays(4));

		update(SOUMU, loanId, body(ippanId, today, today, today, null, 0)).andExpect(status().isOk());
		assertThat(loanRow(loanId).get("lent_on").toString()).isEqualTo(today.toString());
		assertThat(loanRow(loanId).get("returned_on").toString()).isEqualTo(today.toString());
	}

	@Test
	@DisplayName("借用者を変えないとき、借用者が削除済みのユーザでも、ほかの項目を直せる。借用者を削除済みのユーザに変えると 400（借用者を選んでください）")
	void deletedBorrower() throws Exception {
		long deletedUser = user("削除された人", "deleted-d02@example.com");
		long equipmentId = equipment("D2020", "MANAGED", 1, null, null, today.minusDays(40));
		long loanId = loan(equipmentId, deletedUser, today.minusDays(10), null, today.minusDays(4), null);
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", deletedUser);

		update(SOUMU, loanId, body(deletedUser, today.minusDays(10), null, today.minusDays(4), "メモだけ直した", 0))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.borrowerName").value("削除された人"));
		assertThat(loanRow(loanId).get("memo")).isEqualTo("メモだけ直した");

		// 別の削除済みのユーザに変えるのは断る
		long otherDeleted = user("削除された人2", "deleted2-d02@example.com");
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", otherDeleted);
		Map<String, Object> before = loanRow(loanId);
		update(SOUMU, loanId, body(otherDeleted, today.minusDays(10), null, today.minusDays(4), "メモだけ直した", 1))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("userId"))
				.andExpect(jsonPath("$.errors[0].message").value(BORROWER_REQUIRED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("借用者が削除されたユーザの履歴は、借用者を変えないまま返却日を空にできない：400（returnedOn：削除されたユーザの履歴は、返却日を空にできません）。削除されていないユーザに変えれば、空にできる（5章の No.13・12章の No.20）")
	void deletedBorrowerCannotBecomeLent() throws Exception {
		long deletedUser = user("削除された人", "deleted-d02@example.com");
		long equipmentId = equipment("D2040", "MANAGED", 1, null, null, today.minusDays(40));
		long loanId = loan(equipmentId, deletedUser, today.minusDays(10), null, today.minusDays(4), null);
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", deletedUser);
		Map<String, Object> before = loanRow(loanId);

		update(SOUMU, loanId, body(deletedUser, today.minusDays(10), null, null, null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
				.andExpect(jsonPath("$.errors[0].message").value("削除されたユーザの履歴は、返却日を空にできません"));
		assertThat(loanRow(loanId)).isEqualTo(before);

		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, null, null, 0)).andExpect(status().isOk());
		assertThat(loanRow(loanId).get("returned_on")).isNull();
		assertThat(((Number) loanRow(loanId).get("user_id")).longValue()).isEqualTo(ippanId);
	}

	@Test
	@DisplayName("削除されたユーザに変えて、返却日を空にする：userId の「借用者を選んでください」だけ（returnedOn の誤りは出さない。5章の No.13）")
	void changeToDeletedBorrowerAndReopen() throws Exception {
		long deletedUser = user("削除された人", "deleted-d02@example.com");
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE id = ?", deletedUser);
		long loanId = returnedLoan("D2041");
		Map<String, Object> before = loanRow(loanId);

		update(SOUMU, loanId, body(deletedUser, today.minusDays(10), null, null, null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("userId"))
				.andExpect(jsonPath("$.errors[0].message").value(BORROWER_REQUIRED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("借用者に、いないユーザの ID を送ると 400（userId：借用者を選んでください）。貸出履歴は変わらない")
	void unknownBorrower() throws Exception {
		long loanId = returnedLoan("D2021");
		Map<String, Object> before = loanRow(loanId);
		update(SOUMU, loanId, body(999_999_999L, today.minusDays(10), null, today.minusDays(4), null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("userId"))
				.andExpect(jsonPath("$.errors[0].message").value(BORROWER_REQUIRED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("管理状態が廃棄・不明の備品の履歴も直せる（管理状態を問わない）。備品は変わらない")
	void notManagedEquipment() throws Exception {
		long disposed = equipment("D2022", "DISPOSED", 1, null, null, today.minusDays(60));
		long loanId = loan(disposed, ippanId, today.minusDays(30), null, today.minusDays(20));
		Map<String, Object> equipmentBefore = equipmentRow(disposed);

		update(SOUMU, loanId, body(ippanId, today.minusDays(30), null, today.minusDays(19), "直した", 0)).andExpect(status().isOk());

		assertThat(loanRow(loanId).get("memo")).isEqualTo("直した");
		assertThat(equipmentRow(disposed)).isEqualTo(equipmentBefore);
	}

	// ---------- 削除済みの備品（5章 No.1・6） ----------

	@Test
	@DisplayName("備品が削除済みでも、返却日があれば直せる（管理番号は削除済みの備品の値で返る）")
	void deletedEquipmentCanBeUpdated() throws Exception {
		long equipmentId = equipment("D2030", "MANAGED", 1, null, null, today.minusDays(60));
		long loanId = loan(equipmentId, ippanId, today.minusDays(30), null, today.minusDays(20));
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", equipmentId);

		update(SOUMU, loanId, body(ippanId, today.minusDays(30), null, today.minusDays(19), "直した", 0))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.managementNo").value("D2030"));
		assertThat(loanRow(loanId).get("memo")).isEqualTo("直した");
	}

	@Test
	@DisplayName("備品が削除済みの履歴で、返却日を空にする直し：400（returnedOn：削除された備品の履歴は、返却日を空にできません）。新しい履歴がなくても同じ。変わらない")
	void deletedEquipmentCannotReopen() throws Exception {
		long equipmentId = equipment("D2031", "MANAGED", 1, null, null, today.minusDays(60));
		long loanId = loan(equipmentId, ippanId, today.minusDays(30), null, today.minusDays(20));
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", equipmentId);
		Map<String, Object> before = loanRow(loanId);

		update(SOUMU, loanId, body(ippanId, today.minusDays(30), null, null, null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
				.andExpect(jsonPath("$.errors[0].message").value(EQUIPMENT_DELETED));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	// ---------- 返却日を空にする（5章 No.6） ----------

	@Test
	@DisplayName("返却日を空にできるのは、その備品のいちばん新しい履歴だけ：新しい履歴がある → 400（returnedOn：この履歴より新しい履歴があるため…）。いちばん新しければ 200")
	void reopenOnlyLatest() throws Exception {
		long equipmentId = equipment("D2040", "MANAGED", 1, null, null, today.minusDays(60));
		long older = loan(equipmentId, ippanId, today.minusDays(30), null, today.minusDays(25));
		long newer = loan(equipmentId, ippanId, today.minusDays(20), null, today.minusDays(15));
		Map<String, Object> before = loanRow(older);

		update(SOUMU, older, body(ippanId, today.minusDays(30), null, null, null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
				.andExpect(jsonPath("$.errors[0].message").value(NEWER_EXISTS));
		assertThat(loanRow(older)).isEqualTo(before);

		update(SOUMU, newer, body(ippanId, today.minusDays(20), null, null, null, 0))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.returnedOn").value(nullValue()));
		assertThat(activeEquipmentId(newer)).isEqualTo(equipmentId);
	}

	@Test
	@DisplayName("返却日を空にするとき、取り消された履歴は新しい履歴に数えない。ほかの備品の履歴も数えない")
	void reopenIgnoresCancelledAndOtherEquipment() throws Exception {
		long equipmentId = equipment("D2041", "MANAGED", 1, null, null, today.minusDays(60));
		long target = loan(equipmentId, ippanId, today.minusDays(30), null, today.minusDays(25));
		long cancelled = loan(equipmentId, ippanId, today.minusDays(20), null, today.minusDays(15));
		jdbc.update("UPDATE loans SET deleted_at = NOW() WHERE id = ?", cancelled);
		long otherEquipment = equipment("D2042", "MANAGED", 1, null, null, today.minusDays(60));
		loan(otherEquipment, ippanId, today.minusDays(10), null, null);

		update(SOUMU, target, body(ippanId, today.minusDays(30), null, null, null, 0)).andExpect(status().isOk());
		assertThat(activeEquipmentId(target)).isEqualTo(equipmentId);
	}

	// ---------- 期間の重なり（5章 No.7、9章 No.7） ----------

	@Test
	@DisplayName("同じ備品のほかの履歴と期間が重なる：400（同じ備品の別の履歴（2026/…〜2026/…）と期間が重なっています。errors は null）。変わらない。返却日が前の履歴の貸出日と同じ日なら重ならない")
	void overlap() throws Exception {
		long equipmentId = equipment("D2050", "MANAGED", 1, null, null, today.minusDays(80));
		LocalDate otherFrom = today.minusDays(50);
		LocalDate otherTo = today.minusDays(40);
		loan(equipmentId, ippanId, otherFrom, null, otherTo);
		long target = loan(equipmentId, ippanId, today.minusDays(30), null, today.minusDays(25));
		Map<String, Object> before = loanRow(target);

		// 前の履歴の返却日より前に貸出日を動かす：重なる（前のとなりの期間を出す）
		update(SOUMU, target, body(ippanId, otherTo.minusDays(1), null, today.minusDays(25), null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value("同じ備品の別の履歴（" + otherFrom.format(DISPLAY) + "〜" + otherTo.format(DISPLAY) + "）と期間が重なっています"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(target)).isEqualTo(before);

		// 貸出日が前の履歴の返却日と同じ日：重ならない
		update(SOUMU, target, body(ippanId, otherTo, null, today.minusDays(25), null, 0)).andExpect(status().isOk());
		assertThat(loanRow(target).get("lent_on").toString()).isEqualTo(otherTo.toString());
	}

	@Test
	@DisplayName("後ろのとなりと重なる：返却日を後ろの履歴の貸出日より後ろにすると 400（後ろの履歴の期間を出す）。同じ日なら通る。後ろの履歴が貸出中なら「〜」で終わる期間")
	void overlapWithNext() throws Exception {
		long equipmentId = equipment("D2051", "MANAGED", 1, null, null, today.minusDays(80));
		long target = loan(equipmentId, ippanId, today.minusDays(40), null, today.minusDays(35));
		LocalDate nextFrom = today.minusDays(30);
		loan(equipmentId, ippanId, nextFrom, null, null);

		update(SOUMU, target, body(ippanId, today.minusDays(40), null, nextFrom.plusDays(1), null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("同じ備品の別の履歴（" + nextFrom.format(DISPLAY) + "〜）と期間が重なっています"))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		update(SOUMU, target, body(ippanId, today.minusDays(40), null, nextFrom, null, 0)).andExpect(status().isOk());
	}

	@Test
	@DisplayName("取り消された履歴・ほかの備品の履歴とは、期間が重なっても断らない")
	void overlapIgnoresCancelledAndOthers() throws Exception {
		long equipmentId = equipment("D2052", "MANAGED", 1, null, null, today.minusDays(80));
		long target = loan(equipmentId, ippanId, today.minusDays(30), null, today.minusDays(25));
		long cancelled = loan(equipmentId, ippanId, today.minusDays(60), null, today.minusDays(20));
		jdbc.update("UPDATE loans SET deleted_at = NOW() WHERE id = ?", cancelled);
		long otherEquipment = equipment("D2053", "MANAGED", 1, null, null, today.minusDays(80));
		loan(otherEquipment, ippanId, today.minusDays(40), null, today.minusDays(10));

		update(SOUMU, target, body(ippanId, today.minusDays(35), null, today.minusDays(22), null, 0)).andExpect(status().isOk());
	}

	// ---------- 入力の誤り（6章・9章 No.3・6） ----------

	@Test
	@DisplayName("userId・lentOn が空：400（errors に userId と lentOn の文）。メモが201文字：memo の文。変わらない")
	void requiredAndMemoLength() throws Exception {
		long loanId = returnedLoan("D2060");
		Map<String, Object> before = loanRow(loanId);

		update(SOUMU, loanId, "{\"version\":0}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(2)))
				.andExpect(jsonPath("$.errors[?(@.field=='userId')].message").value(contains(BORROWER_REQUIRED)))
				.andExpect(jsonPath("$.errors[?(@.field=='lentOn')].message").value(contains(LENT_ON_FUTURE)));
		update(SOUMU, loanId, "{\"userId\":null,\"lentOn\":null,\"version\":0}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(2)));
		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), "あ".repeat(201), 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("memo"))
				.andExpect(jsonPath("$.errors[0].message").value(MEMO_TOO_LONG));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("日付の決まり：貸出日が明日→lentOn、返却予定日が貸出日の前日→dueOn、返却日が明日→returnedOn、返却日が貸出日の前日→returnedOn。1つの欄には1つの文だけ")
	void dateRules() throws Exception {
		long loanId = returnedLoan("D2061");
		Map<String, Object> before = loanRow(loanId);

		update(SOUMU, loanId, body(ippanId, today.plusDays(1), null, null, null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[?(@.field=='lentOn')].message").value(contains(LENT_ON_FUTURE)));
		update(SOUMU, loanId, body(ippanId, today.minusDays(10), today.minusDays(11), today.minusDays(4), null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("dueOn"))
				.andExpect(jsonPath("$.errors[0].message").value(DUE_BEFORE_LENT));
		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.plusDays(1), null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
				.andExpect(jsonPath("$.errors[0].message").value(RETURNED_FUTURE));
		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(11), null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
				.andExpect(jsonPath("$.errors[0].message").value(RETURNED_BEFORE_LENT));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("入力欄の誤りが重なったとき、まとめて返る（userId・lentOn・dueOn・returnedOn の順）。期間の重なりは、入力欄の誤りがないときだけ確かめる")
	void multipleFieldErrorsInOrder() throws Exception {
		long loanId = returnedLoan("D2062");
		update(SOUMU, loanId, body(999_999_999L, today.plusDays(2), today.plusDays(1), today.plusDays(3), null, 0))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(4)))
				.andExpect(jsonPath("$.errors[0].field").value("userId"))
				.andExpect(jsonPath("$.errors[1].field").value("lentOn"))
				.andExpect(jsonPath("$.errors[2].field").value("dueOn"))
				.andExpect(jsonPath("$.errors[3].field").value("returnedOn"));
	}

	// ---------- 形が誤り（9章 No.1・2） ----------

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "{", "", "[]", "abc" })
	@DisplayName("JSON が壊れている・空・形が違う：400（入力内容に誤りがあります。errors は null）。変わらない")
	void brokenJson(String json) throws Exception {
		long loanId = returnedLoan("D2070");
		Map<String, Object> before = loanRow(loanId);
		update(SOUMU, loanId, json)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "\"lentOn\":\"2026-13-01\"", "\"lentOn\":\"2026-02-30\"", "\"lentOn\":\"20261201\"", "\"lentOn\":\"abc\"",
			"\"dueOn\":\"2026/12/01\"", "\"returnedOn\":\"abc\"", "\"userId\":\"abc\"", "\"version\":\"abc\"" })
	@DisplayName("日付の形が違う・userId や version が数でない：400（errors は null）。変わらない")
	void wrongTypes(String override) throws Exception {
		long loanId = returnedLoan("D2071");
		Map<String, Object> before = loanRow(loanId);
		// 正しい項目のあとに、誤った項目を足す（JSON では、あとに書いた同じ名前の項目が使われる）
		String json = "{\"userId\":" + ippanId + ",\"lentOn\":\"" + today.minusDays(10) + "\",\"returnedOn\":\"" + today.minusDays(4)
				+ "\",\"version\":0," + override + "}";
		update(SOUMU, loanId, json)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("version がない・null：400（errors は null）。変わらない")
	void versionMissing() throws Exception {
		long loanId = returnedLoan("D2072");
		Map<String, Object> before = loanRow(loanId);
		String common = "\"userId\":" + ippanId + ",\"lentOn\":\"" + today.minusDays(10) + "\"";
		update(SOUMU, loanId, "{" + common + "}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		update(SOUMU, loanId, "{" + common + ",\"version\":null}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("返却予定日・返却日・メモを空の文字（\"\"）で送る：項目がない・null と同じ「空」に扱う（2.3・12章 No.18）。200 で、空になる")
	void emptyStringIsEmpty() throws Exception {
		long loanId = returnedLoan("D2073");
		String head = "{\"userId\":" + ippanId + ",\"lentOn\":\"" + today.minusDays(10) + "\",\"version\":";
		update(SOUMU, loanId, head + "0,\"dueOn\":\"\",\"returnedOn\":\"\",\"memo\":\"\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.dueOn").value(nullValue()))
				.andExpect(jsonPath("$.data.returnedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.memo").value(nullValue()));
		Map<String, Object> after = loanRow(loanId);
		assertThat(after.get("due_on")).isNull();
		assertThat(after.get("returned_on")).isNull();
		assertThat(after.get("memo")).isNull();
	}

	@ParameterizedTest(name = "loanId={0}")
	@ValueSource(strings = { "abc", "1.5", "99999999999999999999" })
	@DisplayName("パスの貸出履歴の ID が数でない：400（入力内容に誤りがあります。errors は null）")
	void idNotNumber(String id) throws Exception {
		mockMvc.perform(put("/api/loans/" + id).with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(ippanId, today.minusDays(10), null, null, null, 0)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------- 404・409（9章 No.4・5） ----------

	@Test
	@DisplayName("ない貸出履歴の ID：404（対象が見つかりません。）。取り消された履歴も 404。入力欄が誤りでも 404 が先")
	void notFound() throws Exception {
		long loanId = returnedLoan("D2080");
		jdbc.update("UPDATE loans SET deleted_at = NOW() WHERE id = ?", loanId);
		Map<String, Object> before = loanRow(loanId);
		long missing = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 1000 FROM loans", Long.class);

		update(SOUMU, missing, body(ippanId, today.minusDays(10), null, null, null, 0))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, null, null, 0))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND));
		update(SOUMU, loanId, body(999_999_999L, today.plusDays(3), null, null, null, 0))
				.andExpect(status().isNotFound());
		assertThat(loanRow(loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("形式のチェックは 404 より先：ない・取り消し済みの ID に、userId と lentOn がない本文を送ると 404 ではなく 400（errors 2件）。version がなくても 400（errors なし）")
	void formatCheckBeforeNotFound() throws Exception {
		long loanId = returnedLoan("D2083");
		jdbc.update("UPDATE loans SET deleted_at = NOW() WHERE id = ?", loanId);
		long missing = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 1000 FROM loans", Long.class);
		for (long id : new long[] { missing, loanId }) {
			update(SOUMU, id, "{\"version\":0}")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors", hasSize(2)));
			update(SOUMU, id, "{\"userId\":" + ippanId + ",\"lentOn\":\"" + today.minusDays(10) + "\"}")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
	}

	@Test
	@DisplayName("version が古い・新しすぎる：409（ほかの人が先にこの履歴を更新しました…）。変わらない。入力欄が誤りでも 409 が先。正しい version なら通る")
	void versionConflict() throws Exception {
		long loanId = returnedLoan("D2081");
		jdbc.update("UPDATE loans SET version = 4 WHERE id = ?", loanId);
		Map<String, Object> before = loanRow(loanId);

		for (int stale : new int[] { 0, 3, 5 }) {
			update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), "直す", stale))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.status").value(409))
					.andExpect(jsonPath("$.message").value(VERSION_CONFLICT))
					.andExpect(jsonPath("$.data").value(nullValue()))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		update(SOUMU, loanId, body(999_999_999L, today.plusDays(1), null, null, null, 3))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(VERSION_CONFLICT));
		assertThat(loanRow(loanId)).isEqualTo(before);

		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), "直す", 4)).andExpect(status().isOk());
		assertThat(loanRow(loanId).get("version")).isEqualTo(5);
	}

	@Test
	@DisplayName("同じ内容で続けて2回保存：1回目は200（version 0→1）、同じ version のままの2回目は 409。version を進めれば保存できる")
	void saveTwice() throws Exception {
		long loanId = returnedLoan("D2082");
		String json = body(ippanId, today.minusDays(10), null, today.minusDays(4), "直す", 0);
		update(SOUMU, loanId, json).andExpect(status().isOk());
		update(SOUMU, loanId, json).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(VERSION_CONFLICT));
		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), "直す2", 1)).andExpect(status().isOk());
		assertThat(loanRow(loanId).get("version")).isEqualTo(2);
	}

	// ---------- ログ（9章・12章） ----------

	@Test
	@DisplayName("ログに、直した貸出履歴の ID と備品の ID だけを出す（メモ・氏名・メールアドレスは出さない）")
	void logsWithoutPersonalData(CapturedOutput output) throws Exception {
		long equipmentId = equipment("D2090", "MANAGED", 1, null, null, today.minusDays(40));
		long loanId = loan(equipmentId, ippanId, today.minusDays(10), null, today.minusDays(4), "旧ひみつメモ");

		update(SOUMU, loanId, body(ippanId, today.minusDays(10), null, today.minusDays(4), "新ひみつメモ", 0)).andExpect(status().isOk());

		assertThat(output.getAll()).contains("貸出履歴を修正しました（loanId=" + loanId + ", equipmentId=" + equipmentId + "）");
		assertThat(output.getAll()).doesNotContain("新ひみつメモ").doesNotContain("旧ひみつメモ").doesNotContain(IPPAN)
				.doesNotContain(nameOf(ippanId));
	}

	// ---------- 道具 ----------

	static String path(long loanId) {
		return "/api/loans/" + loanId;
	}

	/** 本文の JSON を作る（null の日付・メモも、そのまま null で送る） */
	static String body(long userId, LocalDate lentOn, LocalDate dueOn, LocalDate returnedOn, String memo, int version) {
		return "{\"userId\":" + userId + ",\"lentOn\":" + quote(lentOn) + ",\"dueOn\":" + quote(dueOn) + ",\"returnedOn\":"
				+ quote(returnedOn) + ",\"memo\":" + (memo == null ? "null" : "\"" + memo + "\"") + ",\"version\":" + version + "}";
	}

	static String quote(LocalDate date) {
		return date == null ? "null" : "\"" + date + "\"";
	}

	ResultActions update(String email, long loanId, String json) throws Exception {
		return mockMvc.perform(put(path(loanId)).with(login(email)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	/** 返却済みの貸出履歴を、新しい備品に1つ入れる（貸出日は10日前、返却日は4日前） */
	long returnedLoan(String managementNo) {
		long equipmentId = equipment(managementNo, "MANAGED", 1, null, null, today.minusDays(40));
		return loan(equipmentId, ippanId, today.minusDays(10), today.minusDays(3), today.minusDays(4));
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

	Map<String, Object> loanRow(long loanId) {
		return jdbc.queryForMap("SELECT * FROM loans WHERE id = ?", loanId);
	}

	Map<String, Object> equipmentRow(long equipmentId) {
		return jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", equipmentId);
	}

	Long activeEquipmentId(long loanId) {
		return jdbc.queryForObject("SELECT active_equipment_id FROM loans WHERE id = ?", Long.class, loanId);
	}

	static LocalDateTime time(Map<String, Object> row, String key) {
		Object value = row.get(key);
		return value instanceof LocalDateTime t ? t : ((Timestamp) value).toLocalDateTime();
	}
}

package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;

/**
 * C-08 総務が、返却を登録する（API設計 3.3、詳細設計 equipment/management/C-08_総務の返却登録.md）のテスト。
 * ログインのしかたと最初のデータは testsupport.EquipmentMineApiTestBase（総務 soumu@example.com は LOAN_MANAGE を持ち、
 * 一般社員 ippan@example.com は持たない）。書き込みは、テストが終わるたびに元に戻す（@Transactional。基底クラス）。今日は、アプリの時計（Clock）の今日。
 * 期待する文は、メッセージ一覧・画面設計 11章のとおりに、このテストに書く（コードの定数は使わない）。
 * 失敗するテストは、備品と貸出履歴が、何も変わっていないことまで確かめる。
 * 同時に操作されたときの守りは EquipmentManagementUpdateItemForManagerLockTest、途中で失敗したときは同 FailureTest。
 */
@DisplayName("C-08 総務が、返却を登録する")
@ExtendWith(OutputCaptureExtension.class)
class EquipmentManagementUpdateItemForManagerApiTest extends EquipmentMineApiTestBase {

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

	static final String ALREADY_RETURNED = "この備品はすでに返却されています";

	static final String RETURNED_ON_FUTURE = "返却日は今日以前の日付を入力してください";

	static final String MEMO_TOO_LONG = "メモは200文字以内で入力してください";

	static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy/MM/dd");

	LocalDate today;

	LocalDate lastMonth;

	@BeforeEach
	void setUp() throws Exception {
		waitIfNearMidnight();
		today = LocalDate.now(clock);
		lastMonth = today.withDayOfMonth(1).minusDays(1);
	}

	// ---------- ログイン・権限（9章 No.6・8） ----------

	@Test
	@DisplayName("ログインしていない：401（ログインしてください）")
	void notLoggedIn() throws Exception {
		mockMvc.perform(post("/api/equipment/1/return").with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(today, null)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("LOAN_MANAGE がない（一般社員）：403（権限がない文）。自分の貸出でも返せない。備品も貸出履歴も変わらない")
	void noPermission() throws Exception {
		long equipmentId = lentEquipment("C8001", IPPAN);
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post(path(equipmentId)).with(login(IPPAN)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(today, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("権限項目を1つも持たない人：403（権限がない文）。備品も貸出履歴も変わらない")
	void noPermissionRole() throws Exception {
		long equipmentId = lentEquipment("C8002", IPPAN);
		long userId = insertUser("nopermission@example.com", insertRoleWithoutPermission());
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post(path(equipmentId)).with(loginAs(userId)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(today, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403（権限がない文）。備品も貸出履歴も変わらない")
	void noCsrfToken() throws Exception {
		long equipmentId = lentEquipment("C8003", IPPAN);
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post(path(equipmentId)).with(login(SOUMU)).contentType(MediaType.APPLICATION_JSON)
				.content(body(today, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	// ---------- 成功（3章・5章・7章） ----------

	@Test
	@DisplayName("ほかの人の貸出の返却を登録する：200。貸出履歴に返却日・メモ・version+1・更新者（総務）が入り、備品の最終確認日が今日・version+1・更新者（総務）。管理状態は変わらない。data は返却を登録した貸出履歴の1件")
	void returnIt() throws Exception {
		long equipmentId = equipment("C8010", "MANAGED", 1, "Lenovo", "ThinkPad X1", lastMonth);
		LocalDate lentOn = today.minusDays(5);
		LocalDate dueOn = today.plusDays(2);
		long borrower = userId(IPPAN);
		long loanId = loan(equipmentId, borrower, lentOn, dueOn, null);
		Map<String, Object> loanBefore = loanRow(loanId);
		Map<String, Object> equipmentBefore = state(equipmentId);
		LocalDate returnedOn = today.minusDays(1);
		LocalDateTime start = LocalDateTime.now(clock).minusSeconds(2);

		register(SOUMU, equipmentId, body(returnedOn, "画面に小さな傷"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.id").value(loanId))
				.andExpect(jsonPath("$.data.equipmentId").value(equipmentId))
				.andExpect(jsonPath("$.data.managementNo").value("C8010"))
				.andExpect(jsonPath("$.data.userId").value(borrower))
				.andExpect(jsonPath("$.data.borrowerName").value(nameOf(borrower)))
				.andExpect(jsonPath("$.data.lentOn").value(lentOn.toString()))
				.andExpect(jsonPath("$.data.dueOn").value(dueOn.toString()))
				.andExpect(jsonPath("$.data.returnedOn").value(returnedOn.toString()))
				.andExpect(jsonPath("$.data.memo").value("画面に小さな傷"));
		LocalDateTime end = LocalDateTime.now(clock).plusSeconds(2);

		Map<String, Object> loanAfter = loanRow(loanId);
		assertThat(loanAfter.get("returned_on").toString()).isEqualTo(returnedOn.toString());
		assertThat(loanAfter.get("memo")).isEqualTo("画面に小さな傷");
		assertThat(intOf(loanAfter, "version")).isEqualTo(intOf(loanBefore, "version") + 1);
		assertThat(longOf(loanAfter, "updated_by")).isEqualTo(userId(SOUMU));
		assertThat(timeOf(loanAfter, "updated_at")).isBetween(start, end);
		// 返却日を入れると、重複禁止の列（active_equipment_id）が空になり、その備品をまた借りられる
		assertThat(loanAfter.get("active_equipment_id")).isNull();
		assertThat(loanAfter.get("deleted_at")).isNull();
		// 借用者・貸出日・返却予定日・作った人・作った日時は、変わらない
		assertThat(longOf(loanAfter, "user_id")).isEqualTo(borrower);
		assertThat(loanAfter.get("lent_on").toString()).isEqualTo(lentOn.toString());
		assertThat(loanAfter.get("due_on").toString()).isEqualTo(dueOn.toString());
		assertThat(loanAfter.get("created_by")).isEqualTo(loanBefore.get("created_by"));
		assertThat(loanAfter.get("created_at")).isEqualTo(loanBefore.get("created_at"));

		// 最終確認日は、返却日ではなく、登録した日（今日）。管理状態は変えない
		Map<String, Object> after = state(equipmentId);
		assertThat(after.get("last_confirmed_on").toString()).isEqualTo(today.toString());
		assertThat(intOf(after, "version")).isEqualTo(intOf(equipmentBefore, "version") + 1);
		assertThat(longOf(after, "updated_by")).isEqualTo(userId(SOUMU));
		assertThat(timeOf(after, "updated_at")).isBetween(start, end);
		assertThat(after.get("status")).isEqualTo("MANAGED");
		assertThat(after.get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("メモが空（項目なし・null・空白だけ）のとき：貸出履歴にすでにあるメモを変えない。返す memo は、更新後の行のメモ（12章 No.16）。もとのメモもなければ null")
	void emptyMemoKeepsExistingMemo() throws Exception {
		String[] bodies = { "{\"returnedOn\":\"" + today + "\"}", "{\"returnedOn\":\"" + today + "\",\"memo\":null}",
				"{\"returnedOn\":\"" + today + "\",\"memo\":\"   \"}",
				"{\"returnedOn\":\"" + today + "\",\"memo\":\"　　\"}" };
		int number = 0;
		for (String json : bodies) {
			long equipmentId = equipment("C8020" + number, "MANAGED", 1, null, null, lastMonth);
			long loanId = loan(equipmentId, userId(IPPAN), today.minusDays(3), null, null, "貸出のときのメモ");
			register(SOUMU, equipmentId, json).andExpect(status().isOk())
					.andExpect(jsonPath("$.data.memo").value("貸出のときのメモ"));
			assertThat(loanRow(loanId).get("memo")).isEqualTo("貸出のときのメモ");
			assertThat(loanRow(loanId).get("returned_on").toString()).isEqualTo(today.toString());
			number++;
		}
		// もとのメモもないときは null のまま
		long noMemo = equipment("C8029", "MANAGED", 1, null, null, lastMonth);
		long noMemoLoan = loan(noMemo, userId(IPPAN), today.minusDays(3), null, null);
		register(SOUMU, noMemo, body(today, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.memo").value(nullValue()));
		assertThat(loanRow(noMemoLoan).get("memo")).isNull();
		assertThat(loanRow(noMemoLoan).get("returned_on").toString()).isEqualTo(today.toString());
	}

	@Test
	@DisplayName("メモは、前後の空白（全角も）を取って記録する。200文字ちょうどは通る（空白を除いて数える）。201文字は 400（メモは200文字以内で入力してください）。何も変わらない")
	void memoTrimmedAndLength() throws Exception {
		long trimmedEq = lentEquipment("C8030", IPPAN);
		register(SOUMU, trimmedEq, body(today, "  　傷あり　  ")).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.memo").value("傷あり"));
		assertThat(onlyLoanOf(trimmedEq).get("memo")).isEqualTo("傷あり");

		String exactly200 = "あ".repeat(200);
		long boundaryEq = lentEquipment("C8031", IPPAN);
		register(SOUMU, boundaryEq, body(today, "  " + exactly200 + "  ")).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.memo").value(exactly200));
		assertThat(onlyLoanOf(boundaryEq).get("memo")).isEqualTo(exactly200);

		long tooLongEq = lentEquipment("C8032", IPPAN);
		Map<String, Object> before = state(tooLongEq);
		register(SOUMU, tooLongEq, body(today, "あ".repeat(201))).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("memo"))
				.andExpect(jsonPath("$.errors[0].message").value(MEMO_TOO_LONG));
		assertThat(state(tooLongEq)).isEqualTo(before);
	}

	@Test
	@DisplayName("返却日の境界：今日・貸出日と同じ日・今日と貸出日のあいだは返却できる（過去でもよい。登録した日と違ってよい）")
	void returnedOnBoundary() throws Exception {
		LocalDate lentOn = today.minusDays(10);

		long todayEq = equipment("C8040", "MANAGED", 1, null, null, lastMonth);
		loan(todayEq, userId(IPPAN), lentOn, null, null);
		register(SOUMU, todayEq, body(today, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.returnedOn").value(today.toString()));
		assertThat(onlyLoanOf(todayEq).get("returned_on").toString()).isEqualTo(today.toString());

		long sameDayEq = equipment("C8041", "MANAGED", 1, null, null, lastMonth);
		loan(sameDayEq, userId(IPPAN), lentOn, null, null);
		register(SOUMU, sameDayEq, body(lentOn, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.returnedOn").value(lentOn.toString()));
		assertThat(onlyLoanOf(sameDayEq).get("returned_on").toString()).isEqualTo(lentOn.toString());
		// 最終確認日は、返却日ではなく、登録した日
		assertThat(state(sameDayEq).get("last_confirmed_on").toString()).isEqualTo(today.toString());

		long betweenEq = equipment("C8042", "MANAGED", 1, null, null, lastMonth);
		loan(betweenEq, userId(IPPAN), lentOn, null, null);
		register(SOUMU, betweenEq, body(today.minusDays(4), null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.returnedOn").value(today.minusDays(4).toString()));
		assertThat(onlyLoanOf(betweenEq).get("returned_on").toString()).isEqualTo(today.minusDays(4).toString());
	}

	@Test
	@DisplayName("返却日の誤り：今日より後（明日が境界）は 400（返却日は今日以前の日付を入力してください）。貸出日より前（前日が境界）は 400（返却日は貸出日（2026/10/05 の形）以降にしてください）。errors は入力欄 returnedOn の1つだけ。何も変わらない")
	void returnedOnOutOfRange() throws Exception {
		LocalDate lentOn = today.minusDays(10);
		long equipmentId = equipment("C8050", "MANAGED", 1, null, null, lastMonth);
		loan(equipmentId, userId(IPPAN), lentOn, null, null);
		Map<String, Object> before = state(equipmentId);

		for (LocalDate future : new LocalDate[] { today.plusDays(1), today.plusYears(1) }) {
			register(SOUMU, equipmentId, body(future, null)).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors", hasSize(1)))
					.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
					.andExpect(jsonPath("$.errors[0].message").value(RETURNED_ON_FUTURE));
		}
		for (LocalDate beforeLent : new LocalDate[] { lentOn.minusDays(1), lentOn.minusYears(1) }) {
			register(SOUMU, equipmentId, body(beforeLent, null)).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors", hasSize(1)))
					.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
					.andExpect(jsonPath("$.errors[0].message")
							.value("返却日は貸出日（" + lentOn.format(DISPLAY) + "）以降にしてください"));
		}
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	// ---------- 形の誤り（9章 No.1・2・3） ----------

	@Test
	@DisplayName("returnedOn が空（項目なし・null）：400。errors は入力欄 returnedOn の「返却日は今日以前の日付を入力してください」。returnedOn が空で、メモも201文字のときは、2つの欄のエラー。何も変わらない")
	void requiredFields() throws Exception {
		long equipmentId = lentEquipment("C8060", IPPAN);
		Map<String, Object> before = state(equipmentId);

		register(SOUMU, equipmentId, "{}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
				.andExpect(jsonPath("$.errors[0].message").value(RETURNED_ON_FUTURE));
		register(SOUMU, equipmentId, "{\"returnedOn\":null,\"memo\":\"傷\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"))
				.andExpect(jsonPath("$.errors[0].message").value(RETURNED_ON_FUTURE));

		// 2つの欄とも誤り：並びは Bean Validation 任せなので、欄と文の組だけを確かめる
		register(SOUMU, equipmentId, "{\"memo\":\"" + "あ".repeat(201) + "\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(2)))
				.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("returnedOn", "memo")))
				.andExpect(jsonPath("$.errors[*].message", containsInAnyOrder(RETURNED_ON_FUTURE, MEMO_TOO_LONG)))
				.andExpect(jsonPath("$.errors[?(@.field=='returnedOn')].message", contains(RETURNED_ON_FUTURE)))
				.andExpect(jsonPath("$.errors[?(@.field=='memo')].message", contains(MEMO_TOO_LONG)));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("日付の形が違う・存在しない日付・JSON が壊れている・本文がない：errors なしの 400（入力内容に誤りがあります）。何も変わらない")
	void badShape() throws Exception {
		long equipmentId = lentEquipment("C8061", IPPAN);
		Map<String, Object> before = state(equipmentId);
		String[] bodies = { "{\"returnedOn\":\"2026-13-45\"}", "{\"returnedOn\":\"あした\"}",
				"{\"returnedOn\":\"2026-02-30\"}", "{\"returnedOn\":\"2026/12/10\"}", "{\"returnedOn\":", "" };
		for (String json : bodies) {
			register(SOUMU, equipmentId, json).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("パスの備品のID が数でない：errors なしの 400（入力内容に誤りがあります）")
	void pathIdNotNumber() throws Exception {
		mockMvc.perform(post("/api/equipment/abc/return").with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(today, null)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------- 対象の確かめ（4章の5・6、9章 No.4・5） ----------

	@Test
	@DisplayName("備品がない・削除された：404（対象が見つかりません。）。errors なし。何も変わらない")
	void equipmentNotFound() throws Exception {
		long deleted = lentEquipment("C8070", IPPAN);
		jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), deleted);
		Map<String, Object> beforeDeleted = state(deleted);
		for (long id : new long[] { deleted, 999_999_999L }) {
			register(SOUMU, id, body(today, null)).andExpect(status().isNotFound())
					.andExpect(jsonPath("$.status").value(404))
					.andExpect(jsonPath("$.message").value(NOT_FOUND))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		assertThat(state(deleted)).isEqualTo(beforeDeleted);
	}

	@Test
	@DisplayName("貸出中でない（一度も貸していない・すでに返却済み・貸出が取り消された）：409（この備品はすでに返却されています）。errors なし。何も変わらない")
	void notLent() throws Exception {
		long neverLent = equipment("C8080", "MANAGED", 1, null, null, lastMonth);
		long returnedEq = equipment("C8081", "MANAGED", 1, null, null, lastMonth);
		loan(returnedEq, userId(IPPAN), today.minusDays(9), null, today.minusDays(3));
		long cancelledEq = equipment("C8082", "MANAGED", 1, null, null, lastMonth);
		long cancelled = loan(cancelledEq, userId(IPPAN), today.minusDays(5), null, null);
		jdbc.update("UPDATE loans SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), cancelled);
		long disposedEq = equipment("C8083", "DISPOSED", 1, null, null, lastMonth);

		for (long id : new long[] { neverLent, returnedEq, cancelledEq, disposedEq }) {
			Map<String, Object> before = state(id);
			register(SOUMU, id, body(today, null)).andExpect(status().isConflict())
					.andExpect(jsonPath("$.status").value(409))
					.andExpect(jsonPath("$.message").value(ALREADY_RETURNED))
					.andExpect(jsonPath("$.errors").value(nullValue()));
			assertThat(state(id)).isEqualTo(before);
		}
	}

	@Test
	@DisplayName("返却を登録したあと、同じ備品にもう一度登録すると 409。その備品は、また貸出を足せる（重複禁止の列が空になっている）")
	void returnAgainIsConflictAndCanBeLentAgain() throws Exception {
		long equipmentId = lentEquipment("C8090", IPPAN);
		register(SOUMU, equipmentId, body(today, null)).andExpect(status().isOk());
		Map<String, Object> afterFirst = state(equipmentId);

		register(SOUMU, equipmentId, body(today, null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(ALREADY_RETURNED));
		assertThat(state(equipmentId)).isEqualTo(afterFirst);

		// 重複禁止の索引に当たらず、新しい貸出を足せる
		loan(equipmentId, userId(SOUMU), today, null, null);
		assertThat(jdbc.queryForObject(
				"SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				Long.class, equipmentId)).isEqualTo(1);
	}

	// ---------- 管理状態・借用者（5章 No.2・5、12章 No.4・11・12・14） ----------

	@Test
	@DisplayName("貸出中のまま「不明」にした備品でも、返却を登録できる。管理状態は変えない（不明のまま）。最終確認日は今日になる")
	void missingEquipmentCanBeReturned() throws Exception {
		long equipmentId = equipment("C8100", "MISSING", 1, null, null, lastMonth);
		long loanId = loan(equipmentId, userId(IPPAN), today.minusDays(6), null, null);
		register(SOUMU, equipmentId, body(today, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(loanId));
		Map<String, Object> after = state(equipmentId);
		assertThat(after.get("status")).isEqualTo("MISSING");
		assertThat(after.get("last_confirmed_on").toString()).isEqualTo(today.toString());
		assertThat(intOf(after, "version")).isEqualTo(1);
		assertThat(loanRow(loanId).get("returned_on").toString()).isEqualTo(today.toString());
	}

	@Test
	@DisplayName("総務が、自分が借りている備品の返却も、この API で登録できる")
	void soumuReturnsOwnLoan() throws Exception {
		long equipmentId = lentEquipment("C8110", SOUMU);
		register(SOUMU, equipmentId, body(today, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userId").value(userId(SOUMU)))
				.andExpect(jsonPath("$.data.borrowerName").value(nameOf(userId(SOUMU))));
		assertThat(onlyLoanOf(equipmentId).get("returned_on").toString()).isEqualTo(today.toString());
	}

	@Test
	@DisplayName("借用者のユーザが削除されていても、返却を登録できる。借用者の氏名は、削除済みのユーザの氏名が返る（12章 No.12）")
	void deletedBorrowerNameIsReturned() throws Exception {
		long borrower = insertUser("deleted-borrower@example.com", 2L);
		long equipmentId = equipment("C8120", "MANAGED", 1, null, null, lastMonth);
		loan(equipmentId, borrower, today.minusDays(4), null, null);
		jdbc.update("UPDATE users SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), borrower);
		register(SOUMU, equipmentId, body(today, null)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userId").value(borrower))
				.andExpect(jsonPath("$.data.borrowerName").value(nameOf(borrower)));
	}

	@Test
	@DisplayName("返すのは、その備品の今の貸出だけ：前に返却済みの貸出・取り消された貸出・別の備品の貸出中の貸出は変わらない")
	void returnsOnlyCurrentLoan() throws Exception {
		long equipmentId = equipment("C8130", "MANAGED", 1, null, null, lastMonth);
		long oldReturned = loan(equipmentId, userId(SOUMU), today.minusDays(30), null, today.minusDays(20), "前のメモ");
		long cancelled = loan(equipmentId, userId(IPPAN), today.minusDays(15), null, null);
		jdbc.update("UPDATE loans SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), cancelled);
		long current = loan(equipmentId, userId(IPPAN), today.minusDays(5), null, null);
		long otherEq = lentEquipment("C8131", IPPAN);
		Map<String, Object> otherBefore = state(otherEq);
		Map<String, Object> oldBefore = loanRow(oldReturned);
		Map<String, Object> cancelledBefore = loanRow(cancelled);

		register(SOUMU, equipmentId, body(today, "返した")).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(current));

		assertThat(loanRow(current).get("returned_on").toString()).isEqualTo(today.toString());
		assertThat(loanRow(oldReturned)).isEqualTo(oldBefore);
		assertThat(loanRow(cancelled)).isEqualTo(cancelledBefore);
		assertThat(state(otherEq)).isEqualTo(otherBefore);
	}

	// ---------- 守れないものが2つ以上あるとき（9章の末尾、12章 No.15） ----------

	@Test
	@DisplayName("守れないものが2つ以上あるとき、先のものを返す：形式の誤り（400。errors あり）→ 備品がない（404）→ 貸出中でない（409）→ 返却日の誤り（400）")
	void order() throws Exception {
		LocalDate tomorrow = today.plusDays(1);
		long lentEq = lentEquipment("C8141", IPPAN);
		long notLentEq = equipment("C8140", "MANAGED", 1, null, null, lastMonth);
		Map<String, Object> lentBefore = state(lentEq);
		Map<String, Object> notLentBefore = state(notLentEq);

		// 備品がなく、返却日も誤り：404
		register(SOUMU, 999_999_999L, body(tomorrow, null)).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND));

		// 備品がなく、形式の誤り（返却日が空）：形式のチェックが先なので 400（errors あり）
		register(SOUMU, 999_999_999L, "{}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"));

		// 貸出中でなく、返却日も誤り：409
		register(SOUMU, notLentEq, body(tomorrow, null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(ALREADY_RETURNED))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		// 貸出中で、返却日だけが誤り：400（入力欄）
		register(SOUMU, lentEq, body(tomorrow, null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("returnedOn"));

		// どの失敗でも、備品も貸出履歴も変わらない
		assertThat(state(lentEq)).isEqualTo(lentBefore);
		assertThat(state(notLentEq)).isEqualTo(notLentBefore);
	}

	// ---------- ログ（4章の11、12章 No.13） ----------

	@Test
	@DisplayName("ログ：返却を登録したことを INFO で残す（貸出履歴の ID・管理番号）。メモの中身・借用者の氏名・メールアドレスは出さない")
	void logsWithoutPersonalData(CapturedOutput output) throws Exception {
		long equipmentId = lentEquipment("C8150", IPPAN);
		long borrower = userId(IPPAN);
		register(SOUMU, equipmentId, body(today, "ひみつのメモ")).andExpect(status().isOk());

		long loanId = longOf(onlyLoanOf(equipmentId), "id");
		// C-08 が残した行（返却を登録しました）だけを取り出して、確かめる（ほかのログは見ない）
		List<String> lines = output.getAll().lines().filter(line -> line.contains("返却を登録しました")).toList();
		assertThat(lines).hasSize(1);
		assertThat(lines.get(0)).contains("INFO").contains("返却を登録しました（loanId=" + loanId + ", managementNo=C8150）");
		assertThat(lines.get(0)).doesNotContain("ひみつのメモ").doesNotContain(nameOf(borrower)).doesNotContain(IPPAN);
	}

	// ---------- 道具 ----------

	/** 管理中の備品を入れ、borrowerEmail の人が5日前から借りている貸出履歴（返却予定日は2日後）を入れて、備品の ID を返す（最終確認日は先月） */
	long lentEquipment(String managementNo, String borrowerEmail) {
		long equipmentId = equipment(managementNo, "MANAGED", 1, "テスト", "T-1", lastMonth);
		loan(equipmentId, userId(borrowerEmail), today.minusDays(5), today.plusDays(2), null);
		return equipmentId;
	}

	static String path(long equipmentId) {
		return "/api/equipment/" + equipmentId + "/return";
	}

	static String body(LocalDate returnedOn, String memo) {
		String json = "{\"returnedOn\":\"" + returnedOn + "\"";
		return memo == null ? json + "}" : json + ",\"memo\":\"" + memo + "\"}";
	}

	ResultActions register(String email, long equipmentId, String json) throws Exception {
		return mockMvc.perform(post(path(equipmentId)).with(login(email)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	String nameOf(long userId) {
		return jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, userId);
	}

	/** 備品の、変わるかもしれない列と、その備品の貸出履歴（すべて。取り消されたものも）の、変わるかもしれない列を読む（失敗したときに、何も変わっていないことを確かめるため） */
	Map<String, Object> state(long equipmentId) {
		Map<String, Object> row = new java.util.HashMap<>(jdbc.queryForMap(
				"SELECT last_confirmed_on, version, updated_by, updated_at, status, deleted_at FROM equipment WHERE id = ?",
				equipmentId));
		List<Map<String, Object>> loans = jdbc.queryForList("SELECT id, returned_on, memo, version, updated_by, updated_at,"
				+ " deleted_at, active_equipment_id FROM loans WHERE equipment_id = ? ORDER BY id", equipmentId);
		row.put("loans", loans);
		return row;
	}

	Map<String, Object> loanRow(long loanId) {
		return jdbc.queryForMap("SELECT id, user_id, lent_on, due_on, returned_on, memo, active_equipment_id,"
				+ " deleted_at, version, created_at, created_by, updated_at, updated_by FROM loans WHERE id = ?", loanId);
	}

	/** その備品の、取り消されていない貸出履歴が1つだけであることを確かめて、その行を読む */
	Map<String, Object> onlyLoanOf(long equipmentId) {
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND deleted_at IS NULL",
				Long.class, equipmentId)).isEqualTo(1);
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

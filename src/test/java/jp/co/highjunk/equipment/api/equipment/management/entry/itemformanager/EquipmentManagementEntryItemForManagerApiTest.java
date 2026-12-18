package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager;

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
 * C-07 総務が、ほかの人の貸出を登録する（API設計 3章、詳細設計 equipment/management/C-07_総務の貸出登録.md）のテスト。
 * ログインのしかたと最初のデータは testsupport.EquipmentMineApiTestBase（総務 soumu@example.com は LOAN_MANAGE を持ち、
 * 一般社員 ippan@example.com は持たない）。書き込みは、テストが終わるたびに元に戻す（@Transactional。基底クラス）。今日は、アプリの時計（Clock）の今日。
 * 期待する文は、メッセージ一覧・画面設計 11章のとおりに、このテストに書く（コードの定数は使わない）。
 * 失敗するテストは、備品と貸出履歴が、何も変わっていないことまで確かめる。
 * 同時に操作されたときの守りは EquipmentManagementEntryItemForManagerLockTest、途中で失敗したときは同 FailureTest。
 */
@DisplayName("C-07 総務が、ほかの人の貸出を登録する")
@ExtendWith(OutputCaptureExtension.class)
class EquipmentManagementEntryItemForManagerApiTest extends EquipmentMineApiTestBase {

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

	static final String NOT_MANAGED = "管理中でない備品は貸し出せません。";

	static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	static final String BORROWER_REQUIRED = "借用者を選んでください";

	static final String LENT_ON_FUTURE = "貸出日は今日以前の日付を入力してください";

	static final String DUE_BEFORE_LENT = "返却予定日は貸出日以降の日付を入力してください";

	static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy/MM/dd");

	LocalDate today;

	LocalDate lastMonth;

	@BeforeEach
	void setUp() throws Exception {
		waitIfNearMidnight();
		today = LocalDate.now(clock);
		lastMonth = today.withDayOfMonth(1).minusDays(1);
	}

	// ---------- ログイン・権限（9章 No.8・9） ----------

	@Test
	@DisplayName("ログインしていない：401（ログインしてください）")
	void notLoggedIn() throws Exception {
		mockMvc.perform(post("/api/equipment/1/loans").with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(userId(IPPAN), today, null)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("LOAN_MANAGE がない（一般社員）：403（権限がない文）。備品も貸出履歴も変わらない")
	void noPermission() throws Exception {
		long equipmentId = freeEquipment("C7001");
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post(path(equipmentId)).with(login(IPPAN)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(userId(IPPAN), today, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("権限項目を1つも持たない人：403（権限がない文）。備品も貸出履歴も変わらない")
	void noPermissionRole() throws Exception {
		long equipmentId = freeEquipment("C7002");
		long userId = insertUser("nopermission@example.com", insertRoleWithoutPermission());
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post(path(equipmentId)).with(loginAs(userId)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(userId, today, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403（権限がない文）。備品も貸出履歴も変わらない")
	void noCsrfToken() throws Exception {
		long equipmentId = freeEquipment("C7003");
		Map<String, Object> before = state(equipmentId);
		mockMvc.perform(post(path(equipmentId)).with(login(SOUMU)).contentType(MediaType.APPLICATION_JSON)
				.content(body(userId(IPPAN), today, null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	// ---------- 成功（3章・5章・7章） ----------

	@Test
	@DisplayName("登録する：201。借用者は指定した人、貸出日・返却予定日はそのまま、登録した人は総務。備品の最終確認日が今日・version+1・更新者。data は作った貸出履歴の1件（returnedOn・memo は null）")
	void register() throws Exception {
		long equipmentId = equipment("C7010", "MANAGED", 1, "Lenovo", "ThinkPad X1", lastMonth);
		Map<String, Object> before = state(equipmentId);
		long borrower = userId(IPPAN);
		LocalDate lentOn = today.minusDays(3);
		LocalDate dueOn = today.plusDays(7);
		LocalDateTime start = LocalDateTime.now(clock).minusSeconds(2);

		register(SOUMU, equipmentId, body(borrower, lentOn, dueOn))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value(201))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.id").isNumber())
				.andExpect(jsonPath("$.data.equipmentId").value(equipmentId))
				.andExpect(jsonPath("$.data.managementNo").value("C7010"))
				.andExpect(jsonPath("$.data.userId").value(borrower))
				.andExpect(jsonPath("$.data.borrowerName").value(nameOf(borrower)))
				.andExpect(jsonPath("$.data.lentOn").value(lentOn.toString()))
				.andExpect(jsonPath("$.data.dueOn").value(dueOn.toString()))
				.andExpect(jsonPath("$.data.returnedOn").value(nullValue()))
				.andExpect(jsonPath("$.data.memo").value(nullValue()));
		LocalDateTime end = LocalDateTime.now(clock).plusSeconds(2);

		Map<String, Object> loan = onlyLoan(equipmentId);
		assertThat(longOf(loan, "user_id")).isEqualTo(borrower);
		assertThat(loan.get("lent_on").toString()).isEqualTo(lentOn.toString());
		assertThat(loan.get("due_on").toString()).isEqualTo(dueOn.toString());
		assertThat(loan.get("returned_on")).isNull();
		assertThat(loan.get("memo")).isNull();
		assertThat(loan.get("deleted_at")).isNull();
		assertThat(intOf(loan, "version")).isEqualTo(0);
		assertThat(longOf(loan, "active_equipment_id")).isEqualTo(equipmentId);
		// 登録した人（created_by・updated_by）は、借用者ではなく、ログインしている総務
		assertThat(longOf(loan, "created_by")).isEqualTo(userId(SOUMU));
		assertThat(longOf(loan, "updated_by")).isEqualTo(userId(SOUMU));
		assertThat(timeOf(loan, "created_at")).isBetween(start, end);
		assertThat(timeOf(loan, "updated_at")).isBetween(start, end);

		// 最終確認日は、貸出日ではなく、登録した日（今日）
		Map<String, Object> after = state(equipmentId);
		assertThat(after.get("last_confirmed_on").toString()).isEqualTo(today.toString());
		assertThat(intOf(after, "version")).isEqualTo(intOf(before, "version") + 1);
		assertThat(longOf(after, "updated_by")).isEqualTo(userId(SOUMU));
		assertThat(timeOf(after, "updated_at")).isBetween(start, end);
		assertThat(after.get("status")).isEqualTo("MANAGED");
	}

	@Test
	@DisplayName("返した id は、作った貸出履歴の ID")
	void idMatches() throws Exception {
		long equipmentId = freeEquipment("C7011");
		register(SOUMU, equipmentId, body(userId(IPPAN), today, null)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.id").value(longOf(onlyLoan(equipmentId), "id")));
	}

	@Test
	@DisplayName("返却予定日は、なくても登録できる（項目なし・null）。null で返り、貸出履歴の due_on も空")
	void withoutDueOn() throws Exception {
		long noField = freeEquipment("C7020");
		register(SOUMU, noField, "{\"userId\":" + userId(IPPAN) + ",\"lentOn\":\"" + today + "\"}")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.dueOn").value(nullValue()));
		assertThat(onlyLoan(noField).get("due_on")).isNull();

		long explicitNull = freeEquipment("C7021");
		register(SOUMU, explicitNull, "{\"userId\":" + userId(IPPAN) + ",\"lentOn\":\"" + today + "\",\"dueOn\":null}")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.dueOn").value(nullValue()));
		assertThat(onlyLoan(explicitNull).get("due_on")).isNull();
	}

	@Test
	@DisplayName("貸出日が今日なら登録できる（境界）。今日より前（昔の日付）も、前回の貸出履歴がなければ登録できる")
	void lentOnTodayAndPast() throws Exception {
		long todayEq = freeEquipment("C7030");
		register(SOUMU, todayEq, body(userId(IPPAN), today, null)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.lentOn").value(today.toString()));
		assertThat(onlyLoan(todayEq).get("lent_on").toString()).isEqualTo(today.toString());

		long pastEq = freeEquipment("C7031");
		LocalDate longAgo = today.minusYears(2);
		register(SOUMU, pastEq, body(userId(IPPAN), longAgo, null)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.lentOn").value(longAgo.toString()));
		assertThat(onlyLoan(pastEq).get("lent_on").toString()).isEqualTo(longAgo.toString());
	}

	@Test
	@DisplayName("返却予定日が貸出日と同じ日なら登録できる（境界）。貸出日より後でもよい。返却予定日が今日より前でも、貸出日以降なら登録できる（B-02 と違う）")
	void dueOnBoundary() throws Exception {
		long sameDay = freeEquipment("C7040");
		LocalDate lentOn = today.minusDays(10);
		register(SOUMU, sameDay, body(userId(IPPAN), lentOn, lentOn)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.dueOn").value(lentOn.toString()));
		assertThat(onlyLoan(sameDay).get("due_on").toString()).isEqualTo(lentOn.toString());

		long pastDue = freeEquipment("C7041");
		register(SOUMU, pastDue, body(userId(IPPAN), lentOn, today.minusDays(2))).andExpect(status().isCreated());
		assertThat(onlyLoan(pastDue).get("due_on").toString()).isEqualTo(today.minusDays(2).toString());
	}

	@Test
	@DisplayName("総務が、自分を借用者にして登録できる（12章 No.6）。登録した人も借用者も総務本人")
	void soumuAsBorrower() throws Exception {
		long equipmentId = freeEquipment("C7050");
		register(SOUMU, equipmentId, body(userId(SOUMU), today, null)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.userId").value(userId(SOUMU)));
		Map<String, Object> loan = onlyLoan(equipmentId);
		assertThat(longOf(loan, "user_id")).isEqualTo(userId(SOUMU));
		assertThat(longOf(loan, "created_by")).isEqualTo(userId(SOUMU));
	}

	@Test
	@DisplayName("メモ・返却日は受け取らない：送っても使わず、貸出履歴の memo・returned_on は空のまま")
	void ignoresMemoAndReturnedOn() throws Exception {
		long equipmentId = freeEquipment("C7060");
		register(SOUMU, equipmentId, "{\"userId\":" + userId(IPPAN) + ",\"lentOn\":\"" + today
				+ "\",\"memo\":\"送られたメモ\",\"returnedOn\":\"" + today + "\",\"id\":999}")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.memo").value(nullValue()))
				.andExpect(jsonPath("$.data.returnedOn").value(nullValue()));
		Map<String, Object> loan = onlyLoan(equipmentId);
		assertThat(loan.get("memo")).isNull();
		assertThat(loan.get("returned_on")).isNull();
		assertThat(longOf(loan, "id")).isNotEqualTo(999L);
	}

	@Test
	@DisplayName("返済済みの備品・取り消された貸出履歴のある備品は、また登録できる。前の貸出履歴は変わらず、新しい行が増える")
	void registerAgain() throws Exception {
		long returnedEq = freeEquipment("C7070");
		long oldReturned = loan(returnedEq, userId(SOUMU), today.minusDays(9), null, today.minusDays(3));
		register(SOUMU, returnedEq, body(userId(IPPAN), today, null)).andExpect(status().isCreated());
		assertThat(loanCount(returnedEq)).isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, oldReturned)
				.toString()).isEqualTo(today.minusDays(3).toString());

		long cancelledEq = freeEquipment("C7071");
		long cancelled = loan(cancelledEq, userId(SOUMU), today.minusDays(5), null, null);
		jdbc.update("UPDATE loans SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), cancelled);
		register(SOUMU, cancelledEq, body(userId(IPPAN), today, null)).andExpect(status().isCreated());
		assertThat(loanCount(cancelledEq)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ?", Long.class, cancelledEq))
				.isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT deleted_at FROM loans WHERE id = ?", Object.class, cancelled))
				.isNotNull();
	}

	// ---------- 前回の返却日（5章 No.3・12章 No.9・10） ----------

	@Test
	@DisplayName("貸出日が、前回の返却日と同じ日なら登録できる（境界。「以降」）。前回の返却日の前日は 400（E00025：前回の返却日が 2026/10/05 の形で入る）。何も変わらない")
	void lentOnAgainstPreviousReturn() throws Exception {
		long equipmentId = freeEquipment("C7080");
		LocalDate returnedOn = today.minusDays(5);
		loan(equipmentId, userId(IPPAN), today.minusDays(20), null, returnedOn);
		Map<String, Object> before = state(equipmentId);

		register(SOUMU, equipmentId, body(userId(IPPAN), returnedOn.minusDays(1), null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("lentOn"))
				.andExpect(jsonPath("$.errors[0].message")
						.value("貸出日は、前回の返却日（" + returnedOn.format(DISPLAY) + "）以降にしてください"));
		assertThat(state(equipmentId)).isEqualTo(before);

		register(SOUMU, equipmentId, body(userId(IPPAN), returnedOn, null)).andExpect(status().isCreated());
		assertThat(loanCount(equipmentId)).isEqualTo(2);
	}

	@Test
	@DisplayName("前回の返却日は、貸出日がいちばん新しい貸出履歴のもの（古い履歴の返却日ではない）。取り消された履歴は数えない")
	void previousIsTheLatestLoan() throws Exception {
		long equipmentId = freeEquipment("C7081");
		// 古い履歴：15日前に返却。新しい履歴：5日前に返却（これが前回）
		loan(equipmentId, userId(IPPAN), today.minusDays(20), null, today.minusDays(15));
		loan(equipmentId, userId(SOUMU), today.minusDays(10), null, today.minusDays(5));
		// 取り消された履歴：貸出日がもっと新しく、返却日も新しいが、数えない
		long cancelled = loan(equipmentId, userId(IPPAN), today.minusDays(4), null, today.minusDays(1));
		jdbc.update("UPDATE loans SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), cancelled);

		register(SOUMU, equipmentId, body(userId(IPPAN), today.minusDays(6), null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("lentOn"))
				.andExpect(jsonPath("$.errors[0].message")
						.value("貸出日は、前回の返却日（" + today.minusDays(5).format(DISPLAY) + "）以降にしてください"));
		register(SOUMU, equipmentId, body(userId(IPPAN), today.minusDays(5), null)).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("前回の貸出履歴が、貸出日が同じ日のものが2つあるとき：ID の大きいほうの返却日を前回にする（12章 No.9）")
	void previousIsTheLargerIdWhenSameLentOn() throws Exception {
		long equipmentId = freeEquipment("C7082");
		// 同じ貸出日（10日前）の2つ。ID の小さいほうは8日前に返却、大きいほうは4日前に返却
		loan(equipmentId, userId(IPPAN), today.minusDays(10), null, today.minusDays(8));
		loan(equipmentId, userId(SOUMU), today.minusDays(10), null, today.minusDays(4));

		register(SOUMU, equipmentId, body(userId(IPPAN), today.minusDays(5), null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("lentOn"))
				.andExpect(jsonPath("$.errors[0].message")
						.value("貸出日は、前回の返却日（" + today.minusDays(4).format(DISPLAY) + "）以降にしてください"));
		register(SOUMU, equipmentId, body(userId(IPPAN), today.minusDays(4), null)).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("ログ：登録したことを INFO で残す（貸出履歴の ID・管理番号・借用者の内部 ID）。借用者の氏名・メールアドレスは出さない（12章 No.14）")
	void logsWithoutPersonalData(CapturedOutput output) throws Exception {
		long equipmentId = freeEquipment("C7083");
		long borrower = userId(IPPAN);
		register(SOUMU, equipmentId, body(borrower, today, null)).andExpect(status().isCreated());

		long loanId = longOf(onlyLoan(equipmentId), "id");
		assertThat(output.getAll()).contains("貸出を登録しました（loanId=" + loanId + ", managementNo=C7083, userId=" + borrower + "）");
		assertThat(output.getAll()).doesNotContain(nameOf(borrower)).doesNotContain(IPPAN);
	}

	// ---------- 形の誤り（9章 No.1・2・3） ----------

	@Test
	@DisplayName("userId が数でない・日付の形が違う・JSON が壊れている・本文がない：errors なしの 400（入力内容に誤りがあります）。何も変わらない")
	void badShape() throws Exception {
		long equipmentId = freeEquipment("C7090");
		long borrower = userId(IPPAN);
		Map<String, Object> before = state(equipmentId);
		String[] bodies = { "{\"userId\":\"abc\",\"lentOn\":\"" + today + "\"}",
				"{\"userId\":" + borrower + ",\"lentOn\":\"2026-13-45\"}",
				"{\"userId\":" + borrower + ",\"lentOn\":\"あした\"}",
				"{\"userId\":" + borrower + ",\"lentOn\":\"" + today + "\",\"dueOn\":\"2026-02-30\"}",
				"{\"userId\":" + borrower + ",\"lentOn\":\"" + today + "\",\"dueOn\":\"あした\"}",
				"{\"userId\":", "" };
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
		mockMvc.perform(post("/api/equipment/abc/loans").with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(userId(IPPAN), today, null)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("userId・lentOn が空（項目なし・null）：400。errors に空の欄の分だけ（借用者を選んでください／貸出日は今日以前の日付を入力してください）。何も変わらない")
	void requiredFields() throws Exception {
		long equipmentId = freeEquipment("C7091");
		Map<String, Object> before = state(equipmentId);
		long borrower = userId(IPPAN);

		// 両方空：2つの欄のエラーが出る（並びは Bean Validation 任せなので、順は確かめない）
		register(SOUMU, equipmentId, "{}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(2)))
				.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("userId", "lentOn")))
				.andExpect(jsonPath("$.errors[*].message", containsInAnyOrder(BORROWER_REQUIRED, LENT_ON_FUTURE)));
		register(SOUMU, equipmentId, "{\"userId\":null,\"lentOn\":null}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(2)));

		register(SOUMU, equipmentId, "{\"lentOn\":\"" + today + "\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("userId"))
				.andExpect(jsonPath("$.errors[0].message").value(BORROWER_REQUIRED));
		register(SOUMU, equipmentId, "{\"userId\":" + borrower + "}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("lentOn"))
				.andExpect(jsonPath("$.errors[0].message").value(LENT_ON_FUTURE));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	// ---------- 業務のチェック（4章の7・6章・9章 No.7） ----------

	@Test
	@DisplayName("借用者がいない・削除されたユーザ：400。errors は入力欄 userId の「借用者を選んでください」。何も変わらない")
	void borrowerNotFound() throws Exception {
		long equipmentId = freeEquipment("C7100");
		long deletedUser = insertUser("deleted-borrower@example.com", 2L);
		jdbc.update("UPDATE users SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), deletedUser);
		Map<String, Object> before = state(equipmentId);

		for (long borrower : new long[] { deletedUser, 999_999_999L }) {
			register(SOUMU, equipmentId, body(borrower, today, null)).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors", hasSize(1)))
					.andExpect(jsonPath("$.errors[0].field").value("userId"))
					.andExpect(jsonPath("$.errors[0].message").value(BORROWER_REQUIRED));
		}
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("貸出日が今日より後（明日が境界）：400。errors は入力欄 lentOn の「貸出日は今日以前の日付を入力してください」。何も変わらない")
	void lentOnFuture() throws Exception {
		long equipmentId = freeEquipment("C7101");
		Map<String, Object> before = state(equipmentId);
		for (LocalDate lentOn : new LocalDate[] { today.plusDays(1), today.plusYears(1) }) {
			register(SOUMU, equipmentId, body(userId(IPPAN), lentOn, null)).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors", hasSize(1)))
					.andExpect(jsonPath("$.errors[0].field").value("lentOn"))
					.andExpect(jsonPath("$.errors[0].message").value(LENT_ON_FUTURE));
		}
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("返却予定日が貸出日より前（前日が境界）：400。errors は入力欄 dueOn の「返却予定日は貸出日以降の日付を入力してください」。何も変わらない")
	void dueOnBeforeLentOn() throws Exception {
		long equipmentId = freeEquipment("C7102");
		Map<String, Object> before = state(equipmentId);
		LocalDate lentOn = today.minusDays(2);
		register(SOUMU, equipmentId, body(userId(IPPAN), lentOn, lentOn.minusDays(1))).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("dueOn"))
				.andExpect(jsonPath("$.errors[0].message").value(DUE_BEFORE_LENT));
		assertThat(state(equipmentId)).isEqualTo(before);
	}

	@Test
	@DisplayName("入力欄の誤りが重なったとき、まとめて返す：借用者 → 貸出日 → 返却予定日の順（貸出日の誤りは1つだけ）")
	void fieldErrorsTogetherInOrder() throws Exception {
		long equipmentId = freeEquipment("C7103");
		LocalDate tomorrow = today.plusDays(1);
		register(SOUMU, equipmentId, body(999_999_999L, tomorrow, today)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors", hasSize(3)))
				.andExpect(jsonPath("$.errors[*].field", contains("userId", "lentOn", "dueOn")))
				.andExpect(jsonPath("$.errors[*].message", contains(BORROWER_REQUIRED, LENT_ON_FUTURE, DUE_BEFORE_LENT)));

		// 貸出日が前回の返却日より前のときも、貸出日の文は1つだけ（前回の返却日の文）
		long previousEq = freeEquipment("C7104");
		loan(previousEq, userId(IPPAN), today.minusDays(20), null, today.minusDays(5));
		register(SOUMU, previousEq, body(999_999_999L, today.minusDays(8), today.minusDays(9)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(3)))
				.andExpect(jsonPath("$.errors[*].field", contains("userId", "lentOn", "dueOn")))
				.andExpect(jsonPath("$.errors[1].message")
						.value("貸出日は、前回の返却日（" + today.minusDays(5).format(DISPLAY) + "）以降にしてください"));
	}

	@Test
	@DisplayName("管理中でない（廃棄・不明）備品：400（管理中でない備品は貸し出せません。）。errors なし。貸出履歴は増えない")
	void notManaged() throws Exception {
		long disposed = equipment("C7110", "DISPOSED", 1, null, null, lastMonth);
		long missing = equipment("C7111", "MISSING", 1, null, null, lastMonth);
		Map<String, Object> beforeDisposed = state(disposed);
		Map<String, Object> beforeMissing = state(missing);
		for (long id : new long[] { disposed, missing }) {
			register(SOUMU, id, body(userId(IPPAN), today, null)).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.message").value(NOT_MANAGED))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		assertThat(state(disposed)).isEqualTo(beforeDisposed);
		assertThat(state(missing)).isEqualTo(beforeMissing);
	}

	@Test
	@DisplayName("備品がない・削除された：404（対象が見つかりません。）。errors なし。貸出履歴は増えない")
	void equipmentNotFound() throws Exception {
		long deleted = freeEquipment("C7120");
		jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", LocalDateTime.now(clock), deleted);
		Map<String, Object> beforeDeleted = state(deleted);
		for (long id : new long[] { deleted, 999_999_999L }) {
			register(SOUMU, id, body(userId(IPPAN), today, null)).andExpect(status().isNotFound())
					.andExpect(jsonPath("$.status").value(404))
					.andExpect(jsonPath("$.message").value(NOT_FOUND))
					.andExpect(jsonPath("$.errors").value(nullValue()));
		}
		assertThat(state(deleted)).isEqualTo(beforeDeleted);
	}

	@Test
	@DisplayName("すでに貸し出されている：409（この備品はすでに貸し出されています）。借りているのがほかの人でも、借用者に指定した人本人でも同じ。何も変わらない")
	void alreadyLent() throws Exception {
		long othersEq = freeEquipment("C7130");
		long others = loan(othersEq, userId(SOUMU), today.minusDays(2), null, null);
		long sameEq = freeEquipment("C7131");
		loan(sameEq, userId(IPPAN), today.minusDays(2), null, null);
		Map<String, Object> beforeOthers = state(othersEq);
		Map<String, Object> beforeSame = state(sameEq);

		register(SOUMU, othersEq, body(userId(IPPAN), today, null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.message").value(ALREADY_LENT))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		register(SOUMU, sameEq, body(userId(IPPAN), today, null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(ALREADY_LENT));

		assertThat(state(othersEq)).isEqualTo(beforeOthers);
		assertThat(state(sameEq)).isEqualTo(beforeSame);
		assertThat(longOf(onlyLoan(othersEq), "id")).isEqualTo(others);
	}

	@Test
	@DisplayName("守れないものが2つ以上あるとき、先のものを返す：備品がない（404）→ 管理中でない（400）→ 貸出中（409）→ 入力欄の誤り（400）")
	void order() throws Exception {
		// 備品がない：入力欄が誤りでも 404
		register(SOUMU, 999_999_999L, body(999_999_999L, today.plusDays(1), null)).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND));

		// 管理中でなく、貸出中の履歴も残っている：400（管理中でない）が先。入力欄の誤りより先
		long disposedAndLent = equipment("C7140", "DISPOSED", 1, null, null, lastMonth);
		loan(disposedAndLent, userId(SOUMU), today.minusDays(2), null, null);
		register(SOUMU, disposedAndLent, body(999_999_999L, today.plusDays(1), null)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(NOT_MANAGED))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		// 貸出中で、入力欄も誤り：409 が先
		long lentAndBadFields = freeEquipment("C7141");
		loan(lentAndBadFields, userId(SOUMU), today.minusDays(2), null, null);
		register(SOUMU, lentAndBadFields, body(999_999_999L, today.plusDays(1), null)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(ALREADY_LENT))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------- 道具 ----------

	/** 管理中で、貸し出されていない備品を入れ、ID を返す（最終確認日は先月） */
	long freeEquipment(String managementNo) {
		return equipment(managementNo, "MANAGED", 1, "テスト", "T-1", lastMonth);
	}

	static String path(long equipmentId) {
		return "/api/equipment/" + equipmentId + "/loans";
	}

	static String body(long userId, LocalDate lentOn, LocalDate dueOn) {
		String json = "{\"userId\":" + userId + ",\"lentOn\":\"" + lentOn + "\"";
		return dueOn == null ? json + "}" : json + ",\"dueOn\":\"" + dueOn + "\"}";
	}

	ResultActions register(String email, long equipmentId, String json) throws Exception {
		return mockMvc.perform(post(path(equipmentId)).with(login(email)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	String nameOf(long userId) {
		return jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, userId);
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

	/** その備品の、取り消されていない貸出履歴が1つだけであることを確かめて、その行を読む */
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

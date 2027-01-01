package jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import jp.co.highjunk.equipment.testsupport.EquipmentReminderApiTestBase;

/**
 * E-04 催促の宛先ごとの記録を探す（docs/API設計.md 3.5、詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md）のテスト。
 */
@DisplayName("E-04 催促の宛先ごとの記録を探す")
class EquipmentReminderSearchItemDetailsApiTest extends EquipmentReminderApiTestBase {

	private static final String URL = "/api/reminder-logs";

	private static final String NOT_FOUND_REASON = "Slackのユーザーが見つかりません（メールアドレスがSlackと違う可能性があります）";

	private static final String INVALID = "入力内容に誤りがあります。";

	private long runId;

	private long soumu;

	private long ippan;

	@BeforeEach
	void run() {
		runId = insertRun("2026-11", "2026-11-25 09:00:00", "2026-11-25 09:00:18", 1, 1);
		soumu = userId(SOUMU);
		ippan = userId(IPPAN);
	}

	// ---------- 返す値 ----------

	@Test
	@DisplayName("items の1件は id・sentAt・recipientName・managementNos・result・failureReason の6項目。日時は日本時間の形、成功の失敗の理由は null")
	void fields() throws Exception {
		long success = success(soumu, "2026-11-25 09:00:01");
		long failure = failure(ippan, "2026-11-25 09:00:03");
		insertLogItem(failure, insertEquipment("A001", false));

		search().andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.*", hasSize(5)))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(2))
				.andExpect(jsonPath("$.data.totalPages").value(1))
				.andExpect(jsonPath("$.data.items[0].*", hasSize(6)))
				.andExpect(jsonPath("$.data.items[0].id").value((int) failure))
				.andExpect(jsonPath("$.data.items[0].sentAt").value("2026-11-25T09:00:03+09:00"))
				.andExpect(jsonPath("$.data.items[0].recipientName").value(userName(ippan)))
				.andExpect(jsonPath("$.data.items[0].managementNos", contains("A001")))
				.andExpect(jsonPath("$.data.items[0].result").value("FAILURE"))
				.andExpect(jsonPath("$.data.items[0].failureReason").value(NOT_FOUND_REASON))
				.andExpect(jsonPath("$.data.items[1].*", hasSize(6)))
				.andExpect(jsonPath("$.data.items[1].id").value((int) success))
				.andExpect(jsonPath("$.data.items[1].recipientName").value(userName(soumu)))
				.andExpect(jsonPath("$.data.items[1].managementNos", empty()))
				.andExpect(jsonPath("$.data.items[1].result").value("SUCCESS"))
				.andExpect(jsonPath("$.data.items[1].failureReason").value(nullValue()));
	}

	@Test
	@DisplayName("送った日時の新しい順。同じ日時は記録の ID の大きい順")
	void order() throws Exception {
		// 入れた順（ID の順）と、送った日時の順が違うデータにする
		long newest = success(soumu, "2026-11-25 09:00:09");
		long sameTimeSmallId = success(soumu, "2026-11-25 09:00:05");
		long sameTimeLargeId = success(ippan, "2026-11-25 09:00:05");
		long oldest = success(ippan, "2026-11-25 09:00:01");

		expectIds(search(), newest, sameTimeLargeId, sameTimeSmallId, oldest);
	}

	@Test
	@DisplayName("すべての月・すべての回の記録を出す（途中で止まった回も）。送り直した月は、同じ人が2行以上出る")
	void allRuns() throws Exception {
		long october = insertRun("2026-10", "2026-10-23 09:00:00", "2026-10-23 09:00:03", 1, 0);
		long lastMonth = insertLog(october, ippan, "2026-10-23 09:00:01", "SUCCESS", null);
		long firstTry = failure(ippan, "2026-11-25 09:00:01");
		long retry = success(ippan, "2026-11-26 09:00:01");
		// 途中で止まった回（終えた日時が空）。まだ送っていない人は、記録の上では失敗
		long unfinished = insertRun("2026-09", "2026-09-25 09:00:00", null, 0, 1);
		long stopped = insertLog(unfinished, ippan, "2026-09-25 09:00:00", "FAILURE", "Slackへの送信に失敗しました");

		expectIds(search(), retry, firstTry, lastMonth, stopped);
	}

	@Test
	@DisplayName("管理番号は、その記録の備品だけを、管理番号の順（大文字・小文字を区別しない）に並べる")
	void managementNos() throws Exception {
		long first = success(soumu, "2026-11-25 09:00:01");
		long second = success(ippan, "2026-11-25 09:00:03");
		// 入れた順と、管理番号の順が違う。大文字を先に並べる比べ方だと B002 が a003 より前になる
		insertLogItem(first, insertEquipment("B002", false));
		insertLogItem(first, insertEquipment("a003", false));
		insertLogItem(first, insertEquipment("A001", false));
		insertLogItem(second, insertEquipment("C004", false));

		search().andExpect(jsonPath("$.data.items[0].managementNos", contains("C004")))
				.andExpect(jsonPath("$.data.items[1].managementNos", contains("A001", "a003", "B002")));
	}

	@Test
	@DisplayName("削除済みのユーザ・備品も出す。削除済みのユーザは氏名で探せる")
	void deletedUserAndEquipment() throws Exception {
		long retired = insertUser("退職 花子", "retired@example.com", true);
		long log = success(retired, "2026-11-25 09:00:01");
		insertLogItem(log, insertEquipment("A001", true));
		success(ippan, "2026-11-25 09:00:03");

		expectIds(search("recipientName", "退職"), log)
				.andExpect(jsonPath("$.data.items[0].recipientName").value("退職 花子"))
				.andExpect(jsonPath("$.data.items[0].managementNos", contains("A001")));
	}

	// ---------- 条件：宛先の氏名 ----------

	@Test
	@DisplayName("氏名は、含んでいれば出す。大文字・小文字を区別せず、前後の空白（全角も）は取り除く")
	void recipientName() throws Exception {
		long hanako = success(insertUser("Tanaka Hanako", "hanako@example.com", false), "2026-11-25 09:00:01");
		success(insertUser("Suzuki Taro", "taro@example.com", false), "2026-11-25 09:00:03");
		long jiro = success(insertUser("Tanaka Jiro", "jiro@example.com", false), "2026-11-25 09:00:05");

		expectIds(search("recipientName", "\u3000 naka han \u3000"), hanako)
				.andExpect(jsonPath("$.data.totalCount").value(1));
		// 2人以上が当たれば、全員の記録を出す
		expectIds(search("recipientName", "TANAKA"), jiro, hanako)
				.andExpect(jsonPath("$.data.totalCount").value(2));
	}

	@ParameterizedTest(name = "{0} は文字として探す")
	@CsvSource({ "%", "_", "!" })
	@DisplayName("%・_・! は、文字として探す")
	void recipientNameSpecialCharacters(String keyword) throws Exception {
		long special = success(insertUser("記号" + keyword + "太郎", "special@example.com", false), "2026-11-25 09:00:01");
		success(insertUser("記号次郎", "plain@example.com", false), "2026-11-25 09:00:03");

		expectIds(search("recipientName", keyword), special);
	}

	@Test
	@DisplayName("氏名に当たる人がいなければ空。メールアドレスでは探さない")
	void recipientNameNoMatch() throws Exception {
		success(insertUser("山田 太郎", "yamada@example.com", false), "2026-11-25 09:00:01");

		expectEmpty(search("recipientName", "yamada"), 1, 0, 0);
	}

	@Test
	@DisplayName("条件を空（空白だけを含む）で送ったときは、指定しないときと同じ")
	void emptyParameters() throws Exception {
		long success = success(soumu, "2026-11-25 09:00:01");
		long failure = failure(ippan, "2026-11-25 09:00:03");

		expectIds(search("sentFrom", "", "sentTo", "", "result", "", "recipientName", " \u3000", "page", ""), failure,
				success).andExpect(jsonPath("$.data.page").value(1));
	}

	// ---------- 条件：送った日の期間・結果 ----------

	@Test
	@DisplayName("期間は両端の日を含む（始めの日の0:00:00から、終わりの日の23:59:59まで）")
	void periodBothEnds() throws Exception {
		success(soumu, "2026-11-24 23:59:59");
		long first = success(soumu, "2026-11-25 00:00:00");
		long last = success(ippan, "2026-11-26 23:59:59");
		success(ippan, "2026-11-27 00:00:00");

		expectIds(search("sentFrom", "2026-11-25", "sentTo", "2026-11-26"), last, first)
				.andExpect(jsonPath("$.data.totalCount").value(2));
	}

	@Test
	@DisplayName("期間は片方だけでもよい。同じ日を指定すれば、その日だけ")
	void periodOneSide() throws Exception {
		long before = success(soumu, "2026-11-24 09:00:00");
		long middle = success(soumu, "2026-11-25 09:00:00");
		long after = success(ippan, "2026-11-26 09:00:00");

		expectIds(search("sentFrom", "2026-11-25"), after, middle);
		expectIds(search("sentTo", "2026-11-25"), middle, before);
		expectIds(search("sentFrom", "2026-11-25", "sentTo", "2026-11-25"), middle);
		expectIds(search("sentTo", "9999-12-31"), after, middle, before);
	}

	@Test
	@DisplayName("結果は、SUCCESS なら成功だけ、FAILURE なら失敗だけ、ALL と指定なしはすべて")
	void result() throws Exception {
		long success = success(soumu, "2026-11-25 09:00:01");
		long failure = failure(ippan, "2026-11-25 09:00:03");

		expectIds(search("result", "SUCCESS"), success).andExpect(jsonPath("$.data.totalCount").value(1));
		expectIds(search("result", "FAILURE"), failure).andExpect(jsonPath("$.data.totalCount").value(1));
		expectIds(search("result", "ALL"), failure, success);
		expectIds(search(), failure, success);
	}

	@Test
	@DisplayName("条件を2つ以上指定したら、すべてに合うものだけを出す")
	void combinedConditions() throws Exception {
		long hanako = insertUser("Tanaka Hanako", "hanako@example.com", false);
		long match = failure(hanako, "2026-11-25 09:00:01");
		success(hanako, "2026-11-25 09:00:03");
		failure(hanako, "2026-10-23 09:00:01");
		failure(ippan, "2026-11-25 09:00:05");

		expectIds(search("recipientName", "hanako", "result", "FAILURE", "sentFrom", "2026-11-01", "sentTo",
				"2026-11-30"), match).andExpect(jsonPath("$.data.totalCount").value(1));
	}

	// ---------- ページ分け ----------

	@Test
	@DisplayName("1ページは50件。51件なら2ページで、2ページ目は残りの1件。最後より後ろのページは空で、件数はそのまま")
	void paging() throws Exception {
		List<Long> ids = insertLogs(51);

		search().andExpect(jsonPath("$.data.items", hasSize(50)))
				.andExpect(jsonPath("$.data.items[0].id").value(ids.get(50).intValue()))
				.andExpect(jsonPath("$.data.items[49].id").value(ids.get(1).intValue()))
				.andExpect(jsonPath("$.data.totalCount").value(51))
				.andExpect(jsonPath("$.data.totalPages").value(2));
		expectIds(search("page", "2"), ids.get(0))
				.andExpect(jsonPath("$.data.page").value(2))
				.andExpect(jsonPath("$.data.totalCount").value(51));
		expectEmpty(search("page", "3"), 3, 51, 2);
	}

	@Test
	@DisplayName("ちょうど50件なら1ページ")
	void exactlyOnePage() throws Exception {
		insertLogs(50);

		search().andExpect(jsonPath("$.data.items", hasSize(50)))
				.andExpect(jsonPath("$.data.totalCount").value(50))
				.andExpect(jsonPath("$.data.totalPages").value(1));
	}

	@Test
	@DisplayName("記録が1件もなければ、items は空で、totalCount と totalPages は0")
	void noRecords() throws Exception {
		expectEmpty(search(), 1, 0, 0);
	}

	@Test
	@DisplayName("とても大きいページ（int の最大）でも、誤りにせず空を返す")
	void largePage() throws Exception {
		success(soumu, "2026-11-25 09:00:01");

		expectEmpty(search("page", "2147483647"), 2147483647, 1, 1);
	}

	// ---------- 入力の誤り ----------

	@ParameterizedTest(name = "{0}={1} は 400")
	@CsvSource({ "result,success", "result,X", "page,a", "page,2147483648", "sentFrom,2026/11/01", "sentTo,2026-11-31",
			"page,0", "page,-1" })
	@DisplayName("決まった値・数・日付でない、page が1より小さいときは 400（errors なし）")
	void invalidValue(String name, String value) throws Exception {
		expectInvalid(search(name, value));
	}

	@Test
	@DisplayName("氏名は、前後の空白を取り除いて100文字までは通り、101文字は 400")
	void recipientNameLength() throws Exception {
		expectEmpty(search("recipientName", "\u3000" + "あ".repeat(100) + " "), 1, 0, 0);
		expectInvalid(search("recipientName", "あ".repeat(101)));
	}

	@Test
	@DisplayName("sentFrom が sentTo より後ろなら 400")
	void fromAfterTo() throws Exception {
		expectInvalid(search("sentFrom", "2026-11-26", "sentTo", "2026-11-25"));
	}

	// ---------- 認証・認可 ----------

	@Test
	@DisplayName("ログインしていなければ 401")
	void notLoggedIn() throws Exception {
		success(soumu, "2026-11-25 09:00:01");

		mockMvc.perform(get(URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("REMINDER_LOG_VIEW がない一般社員は 403")
	void forbidden() throws Exception {
		success(ippan, "2026-11-25 09:00:01");

		expectForbidden(mockMvc.perform(get(URL).with(login(IPPAN))));
	}

	@Test
	@DisplayName("REMINDER_LOG_VIEW だけを持つ人は呼べて、ほかの人の記録も見られる")
	void onlyThePermission() throws Exception {
		long roleId = roleId(IPPAN);
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ?", roleId);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'REMINDER_LOG_VIEW')", roleId);
		long others = success(soumu, "2026-11-25 09:00:01");

		expectIds(mockMvc.perform(get(URL).with(login(IPPAN))), others);
	}

	@Test
	@DisplayName("ほかの権限項目をすべて持っていても、REMINDER_LOG_VIEW がなければ 403")
	void withoutThePermission() throws Exception {
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_code = 'REMINDER_LOG_VIEW'",
				roleId(SOUMU));
		success(soumu, "2026-11-25 09:00:01");

		expectForbidden(search());
	}

	// ---------- 道具 ----------

	/** 総務で呼ぶ。nameValues は、条件の名前と値を交互に並べる。 */
	private ResultActions search(String... nameValues) throws Exception {
		MockHttpServletRequestBuilder request = get(URL).with(login(SOUMU));
		for (int i = 0; i < nameValues.length; i += 2) {
			request.param(nameValues[i], nameValues[i + 1]);
		}
		return mockMvc.perform(request);
	}

	private long success(long userId, String sentAt) {
		return insertLog(runId, userId, sentAt, "SUCCESS", null);
	}

	private long failure(long userId, String sentAt) {
		return insertLog(runId, userId, sentAt, "FAILURE", NOT_FOUND_REASON);
	}

	/** 1秒ずつ後の記録を count 件入れて、入れた順の ID を返す。 */
	private List<Long> insertLogs(int count) {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			ids.add(success(soumu, "2026-11-25 09:00:%02d".formatted(i)));
		}
		return ids;
	}

	private String userName(long userId) {
		return jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, userId);
	}

	/** 200 で、items がこの ID の順に並ぶ（ほかは出ない）。 */
	private ResultActions expectIds(ResultActions actions, long... ids) throws Exception {
		Integer[] expected = new Integer[ids.length];
		for (int i = 0; i < ids.length; i++) {
			expected[i] = (int) ids[i];
		}
		return actions.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].id", contains(expected)));
	}

	private void expectEmpty(ResultActions actions, int page, int totalCount, int totalPages) throws Exception {
		actions.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", empty()))
				.andExpect(jsonPath("$.data.page").value(page))
				.andExpect(jsonPath("$.data.size").value(50))
				.andExpect(jsonPath("$.data.totalCount").value(totalCount))
				.andExpect(jsonPath("$.data.totalPages").value(totalPages));
	}

	private void expectInvalid(ResultActions actions) throws Exception {
		actions.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	private void expectForbidden(ResultActions actions) throws Exception {
		actions.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}
}

package jp.co.highjunk.equipment.api.equipment.reminder.search.item;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.EquipmentReminderApiTestBase;

/**
 * E-03 直近の催促の結果（docs/API設計.md 3.5、詳細設計 equipment/reminder/E-03_直近の催促の結果.md）のテスト。
 */
@DisplayName("E-03 直近の催促の結果")
class EquipmentReminderSearchItemApiTest extends EquipmentReminderApiTestBase {

	private static final String URL = "/api/reminder-runs/latest";

	// ---------- 成功 ----------

	@Test
	@DisplayName("data は startedAt・finishedAt・totalCount・successCount・failureCount の5項目。日時は日本時間の形、送った人は成功と失敗の合計")
	void fields() throws Exception {
		insertRun("2026-11", "2026-11-25 09:00:00", "2026-11-25 09:00:18", 11, 1);

		expectResult(getLatest(), "2026-11-25T09:00:00+09:00", 12, 11, 1)
				.andExpect(jsonPath("$.data.finishedAt").value("2026-11-25T09:00:18+09:00"));
	}

	@Test
	@DisplayName("対象の月がいちばん新しい実行を返す（入れた順や年をまたいでも）")
	void latestMonth() throws Exception {
		// 対象の月の順が、入れた順（ID の順）とも、始めた日時の順とも違うデータにする。
		// 定期実行はこのようなデータを作らないが、「対象の月で決める」（詳細設計 E-03 の12章 No.4）を固定するため
		insertRun("2026-12", "2027-02-01 09:00:00", "2027-02-01 09:00:06", 4, 1);
		insertRun("2027-01", "2027-01-25 09:00:00", "2027-01-25 09:00:03", 2, 0);
		insertRun("2026-02", "2026-02-25 09:00:00", "2026-02-25 09:00:09", 7, 0);

		expectResult(getLatest(), "2027-01-25T09:00:00+09:00", 2, 2, 0);
	}

	@Test
	@DisplayName("終えた日時がない回（送っている途中か、途中で止まった）もそのまま返す。finishedAt は null、まだ送っていない人は失敗に数える")
	void unfinished() throws Exception {
		insertRun("2026-10", "2026-10-23 09:00:00", "2026-10-23 09:00:05", 3, 0);
		insertRun("2026-11", "2026-11-25 09:00:00", null, 3, 9);

		expectResult(getLatest(), "2026-11-25T09:00:00+09:00", 12, 3, 9)
				.andExpect(jsonPath("$.data.finishedAt").value(nullValue()));
	}

	@Test
	@DisplayName("宛先が0人だった月も直近として返す（人数は0。前の月の結果にしない）")
	void zeroTargets() throws Exception {
		insertRun("2026-10", "2026-10-23 09:00:00", "2026-10-23 09:00:05", 3, 1);
		insertRun("2026-11", "2026-11-25 09:00:00", "2026-11-25 09:00:00", 0, 0);

		expectResult(getLatest(), "2026-11-25T09:00:00+09:00", 0, 0, 0);
	}

	@Test
	@DisplayName("人数は実行の記録（reminder_runs）のもの。送り直した月に残る前の回の宛先の記録は数えない")
	void countsFromRun() throws Exception {
		long runId = insertRun("2026-11", "2026-11-26 09:00:00", "2026-11-26 09:00:02", 1, 0);
		long userId = userId(IPPAN);
		jdbc.update("INSERT INTO reminder_logs (run_id, user_id, sent_at, result, failure_reason)"
				+ " VALUES (?, ?, '2026-11-25 09:00:00', 'FAILURE', 'Slackへの送信に失敗しました')", runId, userId);
		jdbc.update("INSERT INTO reminder_logs (run_id, user_id, sent_at, result, failure_reason)"
				+ " VALUES (?, ?, '2026-11-26 09:00:01', 'SUCCESS', NULL)", runId, userId);

		expectResult(getLatest(), "2026-11-26T09:00:00+09:00", 1, 1, 0);
	}

	@Test
	@DisplayName("催促の記録が1件もないとき：200 で data は null")
	void noRecords() throws Exception {
		getLatest().andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---------- ログインと権限 ----------

	@Test
	@DisplayName("ログインしていない：401")
	void notLoggedIn() throws Exception {
		insertRun("2026-11", "2026-11-25 09:00:00", "2026-11-25 09:00:18", 11, 1);

		mockMvc.perform(get(URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("一般社員（権限項目がない）：403。結果は返さない")
	void forbidden() throws Exception {
		insertRun("2026-11", "2026-11-25 09:00:00", "2026-11-25 09:00:18", 11, 1);

		expectForbidden(mockMvc.perform(get(URL).with(login(IPPAN))));
	}

	@Test
	@DisplayName("REMINDER_LOG_VIEW だけを持てば呼べる")
	void onlyThePermission() throws Exception {
		long roleId = roleId(IPPAN);
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ?", roleId);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'REMINDER_LOG_VIEW')", roleId);
		insertRun("2026-11", "2026-11-25 09:00:00", "2026-11-25 09:00:18", 11, 1);

		expectResult(mockMvc.perform(get(URL).with(login(IPPAN))), "2026-11-25T09:00:00+09:00", 12, 11, 1);
	}

	@Test
	@DisplayName("ほかの権限項目をすべて持っていても、REMINDER_LOG_VIEW がなければ 403")
	void withoutThePermission() throws Exception {
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_code = 'REMINDER_LOG_VIEW'",
				roleId(SOUMU));
		insertRun("2026-11", "2026-11-25 09:00:00", "2026-11-25 09:00:18", 11, 1);

		expectForbidden(getLatest());
	}

	// ---------- 道具 ----------

	private ResultActions getLatest() throws Exception {
		return mockMvc.perform(get(URL).with(login(SOUMU)));
	}

	private ResultActions expectResult(ResultActions result, String startedAt, int total, int success, int failure)
			throws Exception {
		return result.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data.length()").value(5))
				.andExpect(jsonPath("$.data.startedAt").value(startedAt))
				.andExpect(jsonPath("$.data.totalCount").value(total))
				.andExpect(jsonPath("$.data.successCount").value(success))
				.andExpect(jsonPath("$.data.failureCount").value(failure))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	private void expectForbidden(ResultActions result) throws Exception {
		result.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}
}

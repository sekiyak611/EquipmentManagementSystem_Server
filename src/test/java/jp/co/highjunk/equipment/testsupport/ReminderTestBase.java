package jp.co.highjunk.equipment.testsupport;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Slack催促の定期実行（batch.reminder）のテストで共通に使う値と道具（ReminderJobTest・ReminderRecorderLockTest が継ぐ）。
 * 定期実行は、自分でまとまり（トランザクション）を確定させるので、テストに @Transactional を付けない。
 * 入れた行は、管理番号・名前・メールアドレスの目印で見つけて、テストが終わるたびに消す（元に戻す）。
 * 催促履歴の3つのテーブルは、ほかのテストが書かないので、全部消す。
 */
@SpringBootTest
public abstract class ReminderTestBase {

	/** このテストが入れる備品の管理番号の頭 */
	protected static final String NO = "RMND-";

	/** このテストが入れる種別の名前の頭 */
	protected static final String CATEGORY = "催促テスト";

	/** このテストが入れるユーザのメールアドレスの終わり */
	protected static final String DOMAIN = "@reminder.example.com";

	@Autowired
	protected JdbcTemplate jdbc;

	@AfterEach
	void cleanUpReminderRows() {
		jdbc.update("DELETE FROM reminder_log_items");
		jdbc.update("DELETE FROM reminder_logs");
		jdbc.update("DELETE FROM reminder_runs");
		jdbc.update("DELETE FROM loans WHERE equipment_id IN (SELECT id FROM equipment WHERE management_no LIKE ?)",
				NO + "%");
		jdbc.update("DELETE FROM equipment WHERE management_no LIKE ?", NO + "%");
		jdbc.update("DELETE FROM categories WHERE name LIKE ?", CATEGORY + "%");
		jdbc.update("DELETE FROM users WHERE email LIKE ?", "%" + DOMAIN);
		jdbc.update("DELETE FROM holidays WHERE holiday_on BETWEEN '2031-01-01' AND '2031-12-31'");
	}

	private static final LocalDateTime CREATED = LocalDateTime.of(2030, 1, 1, 0, 0);

	/** 一般社員を1人入れ、ユーザの ID を返す。メールアドレスは name + {@link #DOMAIN} */
	protected long newUser(String name) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at)"
				+ " VALUES (?, ?, ?, 2, ?, ?)", "RMND" + name, name, name + DOMAIN, CREATED, CREATED);
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, name + DOMAIN);
	}

	/** 種別を1つ入れ、ID を返す。名前は {@link #CATEGORY} + suffix */
	protected long newCategory(String suffix) {
		jdbc.update("INSERT INTO categories (name, created_at, updated_at) VALUES (?, ?, ?)", CATEGORY + suffix,
				CREATED, CREATED);
		return jdbc.queryForObject("SELECT id FROM categories WHERE name = ?", Long.class, CATEGORY + suffix);
	}

	/** 備品を1つ入れ、ID を返す。管理番号は {@link #NO} + suffix */
	protected long newEquipment(String suffix, long categoryId, String maker, String model, String status,
			LocalDate lastConfirmedOn) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, maker, model, status, last_confirmed_on,"
				+ " created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", NO + suffix, categoryId, maker, model,
				status, lastConfirmedOn, CREATED, CREATED);
		return jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = ?", Long.class, NO + suffix);
	}

	/** 貸出中の貸出履歴を1つ入れる */
	protected void newLoan(long equipmentId, long userId) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
				equipmentId, userId, LocalDate.of(2030, 6, 3), CREATED, CREATED);
	}

	/** 管理中で、最終確認日が未記入の備品（種別は PC）を、その人に貸し出して、備品の ID を返す */
	protected long newUnconfirmedLoan(String suffix, long userId) {
		long equipmentId = newEquipment(suffix, 1, null, null, "MANAGED", null);
		newLoan(equipmentId, userId);
		return equipmentId;
	}

	/** reminder_runs の全部の行（対象の月の順） */
	protected List<Map<String, Object>> runs() {
		return jdbc.queryForList("SELECT * FROM reminder_runs ORDER BY target_month");
	}

	/** reminder_logs の全部の行（足した順） */
	protected List<Map<String, Object>> logs() {
		return jdbc.queryForList("SELECT * FROM reminder_logs ORDER BY id");
	}

	/** その宛先の記録の備品の ID（小さい順） */
	protected List<Long> itemIdsOfLog(Object logId) {
		return jdbc.queryForList(
				"SELECT equipment_id FROM reminder_log_items WHERE log_id = ? ORDER BY equipment_id", Long.class,
				logId);
	}
}

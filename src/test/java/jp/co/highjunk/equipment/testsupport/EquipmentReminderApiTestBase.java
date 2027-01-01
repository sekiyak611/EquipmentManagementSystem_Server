package jp.co.highjunk.equipment.testsupport;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;

/**
 * api.equipment.reminder（催促履歴）の API のテストで共通に使う値と道具。
 * ログインは、開発用のユーザ（common.md 4章）の LoginUser を入れて行う。権限項目は、APIを呼ぶたびにデータベースから読み直される
 * （総務 soumu@example.com は REMINDER_LOG_VIEW を持ち、一般社員 ippan@example.com は持たない）。
 * 催促の記録は、テストごとに空にしてから入れ、テストが終わるたびに元に戻す（@Transactional。docs/テスト方針.md 4章）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public abstract class EquipmentReminderApiTestBase {

	public static final String SOUMU = "soumu@example.com";

	public static final String IPPAN = "ippan@example.com";

	@Autowired
	protected MockMvc mockMvc;

	@Autowired
	protected JdbcTemplate jdbc;

	@BeforeEach
	void deleteReminderRecords() {
		jdbc.update("DELETE FROM reminder_log_items");
		jdbc.update("DELETE FROM reminder_logs");
		jdbc.update("DELETE FROM reminder_runs");
	}

	/** 開発用のユーザでログインした状態にする。 */
	protected RequestPostProcessor login(String email) {
		LoginUser loginUser = new LoginUser(userId(email), LocalDateTime.now());
		return authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
	}

	protected long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	/** そのユーザの権限の ID */
	protected long roleId(String email) {
		return jdbc.queryForObject("SELECT role_id FROM users WHERE email = ?", Long.class, email);
	}

	/** 催促の実行を1件入れて、ID を返す。finishedAt が null なら、終えた日時は空。 */
	protected long insertRun(String targetMonth, String startedAt, String finishedAt, int success, int failure) {
		jdbc.update("INSERT INTO reminder_runs (target_month, started_at, finished_at, success_count, failure_count)"
				+ " VALUES (?, ?, ?, ?, ?)", targetMonth, startedAt, finishedAt, success, failure);
		return jdbc.queryForObject("SELECT id FROM reminder_runs WHERE target_month = ?", Long.class, targetMonth);
	}

	/** 一般社員の権限のユーザを1人入れて、ID を返す。deleted が true なら削除済みにする。 */
	protected long insertUser(String name, String email, boolean deleted) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at, deleted_at)"
				+ " VALUES (?, ?, ?, ?, NOW(), NOW(), IF(?, NOW(), NULL))",
				"R" + Integer.toHexString(email.hashCode()), name, email, roleId(IPPAN), deleted);
		return lastInsertId();
	}

	/** 備品を1件入れて、ID を返す。deleted が true なら削除済みにする。 */
	protected long insertEquipment(String managementNo, boolean deleted) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at, deleted_at)"
				+ " VALUES (?, 1, 'MANAGED', NOW(), NOW(), IF(?, NOW(), NULL))", managementNo, deleted);
		return lastInsertId();
	}

	/** 催促の宛先の記録を1件入れて、ID を返す。成功なら failureReason は null。 */
	protected long insertLog(long runId, long userId, String sentAt, String result, String failureReason) {
		jdbc.update("INSERT INTO reminder_logs (run_id, user_id, sent_at, result, failure_reason)"
				+ " VALUES (?, ?, ?, ?, ?)", runId, userId, sentAt, result, failureReason);
		return lastInsertId();
	}

	/** 宛先の記録に、対象の備品を足す。 */
	protected void insertLogItem(long logId, long equipmentId) {
		jdbc.update("INSERT INTO reminder_log_items (log_id, equipment_id) VALUES (?, ?)", logId, equipmentId);
	}

	private long lastInsertId() {
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}
}

package jp.co.highjunk.equipment.testsupport;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;

/**
 * api.role の API のテストで共通に使う値と道具。
 * API ごとにパッケージが分かれるので、テストで共通に使う値と道具は testsupport に置く（CLAUDE.md 5章。2026-11-15 に決めた）。
 * 最初のデータ（V2。データ設計 7章）に、権限が2つ（1：総務＝18項目すべて、2：一般社員＝LOAN_SELF・CONFIRM_SELF）ある。
 * 書き込みは、テストが終わるたびに元に戻す（@Transactional。テスト方針 4章）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public abstract class RoleApiTestBase {

	/** テストで使う日時（SQL の値として、そのまま書く） */
	public static final String NOW = "'2026-11-10 10:00:00'";

	public static final int SOUMU_ROLE_ID = 1;

	public static final int IPPAN_ROLE_ID = 2;

	/** 権限項目のコードを、並び順（データ設計 5.3 の表の上から。sort_order 1〜18）に並べたもの */
	protected static final String[] ALL_CODES = { "EQUIPMENT_VIEW", "EQUIPMENT_CREATE", "EQUIPMENT_UPDATE",
			"EQUIPMENT_DELETE", "CATEGORY_MANAGE", "LOAN_SELF", "LOAN_MANAGE", "LOAN_HISTORY_VIEW", "CONFIRM_SELF",
			"CONFIRM_ALL", "CONFIRM_CSV", "REMINDER_LOG_VIEW", "USER_VIEW", "USER_CREATE", "USER_UPDATE", "USER_DELETE",
			"PERMISSION_VIEW", "PERMISSION_MANAGE" };

	@Autowired
	protected MockMvc mockMvc;

	@Autowired
	protected JdbcTemplate jdbc;

	/** 権限を1つ入れて、ID を返す。deletedAt は SQL の値（null なら削除されていない）。 */
	protected long insertRole(String name, String deletedAt) {
		jdbc.update("INSERT INTO roles (name, is_default, deleted_at, created_at, updated_at) VALUES (?, FALSE, "
				+ (deletedAt == null ? "NULL" : deletedAt) + ", " + NOW + ", " + NOW + ")", name);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** 権限に、権限項目を1つ足す。 */
	protected void insertRolePermission(long roleId, String code) {
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", roleId, code);
	}

	/** ユーザを1人入れる（権限を roleId にする）。 */
	protected void insertUser(String userCode, String email, long roleId) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at) VALUES (?, '山田 太郎', ?, ?, "
				+ NOW + ", " + NOW + ")", userCode, email, roleId);
	}

	/** メールアドレスのユーザの内部ID */
	protected long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	/** メールアドレスのユーザとしてログインする。権限項目は、本番と同じく、データベースから読み直される。 */
	protected RequestPostProcessor login(String email) {
		LoginUser loginUser = new LoginUser(userId(email), LocalDateTime.now());
		return SecurityMockMvcRequestPostProcessors
				.authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
	}
}

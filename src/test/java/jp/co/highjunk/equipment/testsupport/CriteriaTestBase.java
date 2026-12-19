package jp.co.highjunk.equipment.testsupport;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * dao.criteria の Criteria クラスのテストで共通に使う値と道具（詳細設計 criteria.md 6章。ZPOP-454）。
 * テスト用のデータベース（equipment_test）に、JdbcTemplate で行を足す。書き込みは、テストが終わるたびに元に戻す（@Transactional）。
 * 最初のデータ（種別 id 1〜6、権限 id 1・2、総務のユーザ 1人）は、Flyway が入れたものを使う。
 * 注意：テストは1つのまとまり（トランザクション）の中で動くので、MyBatis が前に読んだ結果を覚えている（一次キャッシュ）。
 * 「Criteria で読む → JdbcTemplate で書き換える → 同じ条件で Criteria で読む」と書くときは、間に change() を使う
 * （AuthApiTestBase#change と同じ）。行を足すだけ・書き換えてから初めて読む、なら要らない。
 */
@SpringBootTest
@Transactional
public abstract class CriteriaTestBase {

	/** テストで使う「今」。時計は使わず、決まった日時を渡す */
	protected static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 10, 0, 0);

	/** 最初のデータの権限（一般社員） */
	protected static final long ROLE_EMPLOYEE = 2L;

	/** 最初のデータの種別（PC） */
	protected static final long CATEGORY_PC = 1L;

	@Autowired
	protected JdbcTemplate jdbc;

	@Autowired
	protected SqlSessionTemplate sqlSession;

	/** JdbcTemplate で書き換えたあと、MyBatis の一次キャッシュを捨てる */
	protected void change(String sql, Object... args) {
		jdbc.update(sql, args);
		sqlSession.clearCache();
	}

	/** ユーザを足し、id を返す。deletedAt が null でなければ、削除済みにする。パスワードのハッシュは "hash-" ＋ メールアドレス */
	protected long user(String name, String email, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at, deleted_at)"
				+ " VALUES (?, ?, ?, ?, ?, ?, ?, ?)", "U" + Integer.toHexString(email.hashCode()), name, email,
				"hash-" + email, ROLE_EMPLOYEE, NOW, NOW, deletedAt);
		return lastInsertId();
	}

	/** 種別を足し、id を返す。deletedAt が null でなければ、削除済みにする */
	protected long category(String name, String initial, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO categories (name, initial, created_at, updated_at, deleted_at) VALUES (?, ?, ?, ?, ?)",
				name, initial, NOW, NOW, deletedAt);
		return lastInsertId();
	}

	/** 備品（管理中）を足し、id を返す。deletedAt が null でなければ、削除済みにする */
	protected long equipment(String managementNo, long categoryId, LocalDateTime deletedAt) {
		return equipment(managementNo, categoryId, "MANAGED", deletedAt);
	}

	protected long equipment(String managementNo, long categoryId, String status, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at, deleted_at)"
				+ " VALUES (?, ?, ?, ?, ?, ?)", managementNo, categoryId, status, NOW, NOW, deletedAt);
		return lastInsertId();
	}

	/** 貸出履歴を足し、id を返す。貸出日は 2026-12-01。returnedOn が null なら貸出中。deletedAt が null でなければ、取り消し済みにする */
	protected long loan(long equipmentId, long userId, LocalDate returnedOn, LocalDateTime deletedAt) {
		return loan(equipmentId, userId, LocalDate.of(2026, 12, 1), returnedOn, deletedAt);
	}

	protected long loan(long equipmentId, long userId, LocalDate lentOn, LocalDate returnedOn, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, created_at, updated_at, deleted_at)"
				+ " VALUES (?, ?, ?, ?, ?, ?, ?)", equipmentId, userId, lentOn, returnedOn, NOW, NOW, deletedAt);
		return lastInsertId();
	}

	/** 同じ接続（テストの中は1つ）で、直前に足した行の id */
	protected long lastInsertId() {
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}
}

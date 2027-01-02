package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.dao.entity.User;
import jp.co.highjunk.equipment.dao.entity.custom.RoleUserCount;
import jp.co.highjunk.equipment.dao.entity.custom.UserOption;
import jp.co.highjunk.equipment.dao.entity.custom.UserSearchCondition;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * UserCriteria（users の DB の読み書き）のテスト（詳細設計 criteria.md 3章・4.1・6章 No.2〜4）。
 * 期待する結果の根拠は criteria.md（削除済みの扱いは3章の表、0件の戻り値は6章 No.4）。
 */
@DisplayName("UserCriteria")
class UserCriteriaTest extends CriteriaTestBase {

	private static final LocalDateTime LATER = NOW.plusMinutes(5);

	@Autowired
	UserCriteria userCriteria;

	@Test
	@DisplayName("findByEmail：削除されていないユーザを返す。削除済み・ないメールアドレスは null")
	void findByEmail() {
		long active = user("山田", "yamada@example.com", null);
		user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.findByEmail("yamada@example.com").getId()).isEqualTo(active);
		assertThat(userCriteria.findByEmail("deleted@example.com")).isNull();
		assertThat(userCriteria.findByEmail("none@example.com")).isNull();
	}

	@Test
	@DisplayName("existsById：削除されていないユーザなら true。削除済み・ないIDは false（G-02。criteria.md 4.1）")
	void existsById() {
		long active = user("山田", "yamada@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.existsById(active)).isTrue();
		assertThat(userCriteria.existsById(deleted)).isFalse();
		assertThat(userCriteria.existsById(999_999_999L)).isFalse();
	}

	@Test
	@DisplayName("existsByUserCode：削除されていないユーザのユーザIDなら true。削除済み・ないユーザIDは false。大文字と小文字は別（G-03。criteria.md 4.1）")
	void existsByUserCode() {
		long active = user("山田", "yamada@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);
		change("UPDATE users SET user_code = 'Ab12345' WHERE id = ?", active);
		change("UPDATE users SET user_code = 'Cd12345' WHERE id = ?", deleted);

		assertThat(userCriteria.existsByUserCode("Ab12345")).isTrue();
		assertThat(userCriteria.existsByUserCode("ab12345")).isFalse();
		assertThat(userCriteria.existsByUserCode("AB12345")).isFalse();
		assertThat(userCriteria.existsByUserCode("Cd12345")).isFalse();
		assertThat(userCriteria.existsByUserCode("Zz99999")).isFalse();
	}

	@Test
	@DisplayName("listByUserCodes：渡したユーザIDの、削除されていないユーザだけを返す。大文字と小文字は区別する（I-01）")
	void listByUserCodes() {
		long first = user("山田", "yamada@example.com", null);
		long second = user("鈴木", "suzuki@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);
		long other = user("対象外", "other@example.com", null);
		change("UPDATE users SET user_code = 'Ls1' WHERE id = ?", first);
		change("UPDATE users SET user_code = 'Ls2' WHERE id = ?", second);
		change("UPDATE users SET user_code = 'Ls3' WHERE id = ?", deleted);
		change("UPDATE users SET user_code = 'Ls4' WHERE id = ?", other);

		assertThat(userCriteria.listByUserCodes(List.of("Ls1", "Ls2", "Ls3", "ls4", "Ls9"))).extracting(User::getId)
				.containsExactlyInAnyOrder(first, second);
		assertThat(userCriteria.listByUserCodes(List.of())).isEmpty();
	}

	@Test
	@DisplayName("listByEmails：渡したメールアドレスの、削除されていないユーザだけを返す（I-01）")
	void listByEmails() {
		long first = user("山田", "yamada@example.com", null);
		long second = user("鈴木", "suzuki@example.com", null);
		user("削除済み", "deleted@example.com", NOW);
		user("対象外", "other@example.com", null);

		assertThat(userCriteria.listByEmails(
				List.of("yamada@example.com", "suzuki@example.com", "deleted@example.com", "none@example.com")))
				.extracting(User::getId).containsExactlyInAnyOrder(first, second);
		assertThat(userCriteria.listByEmails(List.of())).isEmpty();
	}

	@Test
	@DisplayName("listIdsByIdsForShare：渡したIDのうち、削除されていないユーザのIDを、IDの順に返す。削除済み・ないIDは返さない。渡すIDが空なら空（B-02・C-07・I-03・D-02。criteria.md 4.1）")
	void listIdsByIdsForShare() {
		long first = user("山田", "yamada@example.com", null);
		long second = user("鈴木", "suzuki@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.listIdsByIdsForShare(List.of(second, deleted, 999_999_999L, first)))
				.containsExactly(first, second);
		assertThat(userCriteria.listIdsByIdsForShare(List.of(deleted))).isEmpty();
		assertThat(userCriteria.listIdsByIdsForShare(List.of())).isEmpty();
	}

	@Test
	@DisplayName("existsByUserCode：同じユーザIDの削除済みの行と、削除されていない行が両方あっても、削除されていない行を見て true（削除したユーザのIDを使い直したあとの状態）")
	void existsByUserCodeWithReusedCode() {
		long deleted = user("削除済み", "old@example.com", NOW);
		long active = user("山田", "new@example.com", null);
		change("UPDATE users SET user_code = 'Re12345' WHERE id = ?", deleted);
		change("UPDATE users SET user_code = 'Re12345' WHERE id = ?", active);

		assertThat(userCriteria.existsByUserCode("Re12345")).isTrue();

		change("UPDATE users SET deleted_at = ? WHERE id = ?", NOW, active);

		assertThat(userCriteria.existsByUserCode("Re12345")).isFalse();
	}

	@Test
	@DisplayName("findById：削除されていないユーザを返す。削除済み・ないユーザは null（criteria.md 9章 No.3・4）")
	void findById() {
		long active = user("山田", "yamada@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.findById(active).getEmail()).isEqualTo("yamada@example.com");
		assertThat(userCriteria.findById(deleted)).isNull();
		assertThat(userCriteria.findById(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("listByIdsIncludingDeleted：削除済みのユーザも返す。ないIDは出ない。空なら空")
	void listByIdsIncludingDeleted() {
		long active = user("山田", "yamada@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);
		user("対象外", "other@example.com", null);

		List<User> rows = userCriteria.listByIdsIncludingDeleted(List.of(active, deleted, 999_999_999L));

		assertThat(rows).extracting(User::getId).containsExactlyInAnyOrder(active, deleted);
		assertThat(userCriteria.listByIdsIncludingDeleted(List.of())).isEmpty();
	}

	@Test
	@DisplayName("findIdByIdForUpdateIncludingDeleted：削除済みの行も押さえてIDを返す。ない行は null")
	void findIdByIdForUpdateIncludingDeleted() {
		long active = user("山田", "yamada@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.findIdByIdForUpdateIncludingDeleted(active)).isEqualTo(active);
		assertThat(userCriteria.findIdByIdForUpdateIncludingDeleted(deleted)).isEqualTo(deleted);
		assertThat(userCriteria.findIdByIdForUpdateIncludingDeleted(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("incrementFailedLoginCount：1回数える。ロック済み・削除済み・ない行は 0 を返し、変えない")
	void incrementFailedLoginCount() {
		long active = user("山田", "yamada@example.com", null);
		long locked = user("ロック", "locked@example.com", null);
		jdbc.update("UPDATE users SET locked_at = ? WHERE id = ?", NOW, locked);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.incrementFailedLoginCount(active, LATER)).isEqualTo(1);
		assertThat(userCriteria.incrementFailedLoginCount(active, LATER)).isEqualTo(1);
		assertThat(failedCount(active)).isEqualTo(2);
		assertThat(userCriteria.incrementFailedLoginCount(locked, LATER)).isEqualTo(0);
		assertThat(failedCount(locked)).isEqualTo(0);
		assertThat(userCriteria.incrementFailedLoginCount(deleted, LATER)).isEqualTo(0);
		assertThat(failedCount(deleted)).isEqualTo(0);
		assertThat(userCriteria.incrementFailedLoginCount(999_999_999L, LATER)).isEqualTo(0);
	}

	@Test
	@DisplayName("lockAccount：locked_at が空の行だけロックして 1 を返す。すでにロック済みなら 0（例外にしない）")
	void lockAccount() {
		long id = user("山田", "yamada@example.com", null);

		assertThat(userCriteria.lockAccount(id, LATER)).isEqualTo(1);
		assertThat(lockedAt(id)).isEqualTo(LATER);
		assertThat(userCriteria.lockAccount(id, LATER.plusMinutes(1))).isEqualTo(0);
		assertThat(lockedAt(id)).isEqualTo(LATER);
	}

	@Test
	@DisplayName("lockAccount：今の SQL は deleted_at を条件にしないので、削除済みの行もロックできる（criteria.md 3章の例外の表）")
	void lockAccountDoesNotLookAtDeletedAt() {
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.lockAccount(deleted, LATER)).isEqualTo(1);
	}

	@Test
	@DisplayName("resetFailedLoginCount：失敗の回数を 0 に戻す。削除済みの行も条件にしない（criteria.md 3章の例外の表）")
	void resetFailedLoginCount() {
		long active = user("山田", "yamada@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);
		jdbc.update("UPDATE users SET failed_login_count = 3 WHERE id IN (?, ?)", active, deleted);

		assertThat(userCriteria.resetFailedLoginCount(active, LATER)).isEqualTo(1);
		assertThat(userCriteria.resetFailedLoginCount(deleted, LATER)).isEqualTo(1);
		assertThat(failedCount(active)).isEqualTo(0);
		assertThat(failedCount(deleted)).isEqualTo(0);
		assertThat(userCriteria.resetFailedLoginCount(999_999_999L, LATER)).isEqualTo(0);
	}

	@Test
	@DisplayName("updatePassword：パスワード・失敗の回数・ロックを決め直して 1 を返す。削除済み・ない行は 0")
	void updatePassword() {
		long active = user("山田", "yamada@example.com", null);
		jdbc.update("UPDATE users SET failed_login_count = 3, locked_at = ? WHERE id = ?", NOW, active);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.updatePassword(active, "new-hash", LATER, LATER)).isEqualTo(1);
		assertThat(passwordHash(active)).isEqualTo("new-hash");
		assertThat(failedCount(active)).isEqualTo(0);
		assertThat(lockedAt(active)).isNull();
		assertThat(userCriteria.updatePassword(deleted, "new-hash", LATER, LATER)).isEqualTo(0);
		assertThat(passwordHash(deleted)).isEqualTo("hash-deleted@example.com");
		assertThat(userCriteria.updatePassword(999_999_999L, "new-hash", LATER, LATER)).isEqualTo(0);
	}

	@Test
	@DisplayName("changePassword：読んだハッシュと同じときだけ書き換えて 1 を返す。違えば 0 で変えない。削除済みも 0")
	void changePassword() {
		long active = user("山田", "yamada@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.changePassword(active, "other-hash", "new-hash", LATER, LATER)).isEqualTo(0);
		assertThat(passwordHash(active)).isEqualTo("hash-yamada@example.com");
		assertThat(userCriteria.changePassword(active, "hash-yamada@example.com", "new-hash", LATER, LATER)).isEqualTo(1);
		assertThat(passwordHash(active)).isEqualTo("new-hash");
		assertThat(userCriteria.changePassword(deleted, "hash-deleted@example.com", "new-hash", LATER, LATER)).isEqualTo(0);
	}

	@Test
	@DisplayName("changePassword：ロック済みの行は、パスワードを変えても、ロックと失敗の回数を変えない")
	void changePasswordKeepsLock() {
		long id = user("山田", "yamada@example.com", null);
		jdbc.update("UPDATE users SET failed_login_count = 5, locked_at = ? WHERE id = ?", NOW, id);

		assertThat(userCriteria.changePassword(id, "hash-yamada@example.com", "new-hash", LATER, LATER)).isEqualTo(1);

		assertThat(lockedAt(id)).isEqualTo(NOW);
		assertThat(failedCount(id)).isEqualTo(5);
	}

	@Test
	@DisplayName("changePassword：ロックされていない行は、失敗の回数を 0 に戻す（A-07 の処理 6）")
	void changePasswordResetsFailedCountWhenNotLocked() {
		long id = user("山田", "yamada@example.com", null);
		jdbc.update("UPDATE users SET failed_login_count = 3 WHERE id = ?", id);

		assertThat(userCriteria.changePassword(id, "hash-yamada@example.com", "new-hash", LATER, LATER)).isEqualTo(1);

		assertThat(lockedAt(id)).isNull();
		assertThat(failedCount(id)).isEqualTo(0);
	}

	@Test
	@DisplayName("countBySearch・listBySearch：削除済みのユーザを数えず、出さない。氏名の順で、同じ氏名なら ID の順")
	void search() {
		long sameFirst = user("並び確認", "same1@example.com", null);
		long sameSecond = user("並び確認", "same2@example.com", null);
		long longer = user("並び確認ア", "longer@example.com", null);
		user("並び確認削除済み", "deleted@example.com", NOW);
		UserSearchCondition condition = new UserSearchCondition();
		condition.setKeywordPattern("%並び確認%");
		condition.setLimit(100);

		assertThat(userCriteria.countBySearch(condition)).isEqualTo(3);
		assertThat(userCriteria.listBySearch(condition)).extracting(User::getId)
				.containsExactly(sameFirst, sameSecond, longer);
	}

	@Test
	@DisplayName("countBySearch・listBySearch：ロックされている人だけ・権限で絞れる。limit と offset で区切れる")
	void searchFilters() {
		long locked = user("絞り込み確認Ａ", "filter-a@example.com", null);
		jdbc.update("UPDATE users SET locked_at = ? WHERE id = ?", NOW, locked);
		long unlocked = user("絞り込み確認Ｂ", "filter-b@example.com", null);
		UserSearchCondition lockedOnly = new UserSearchCondition();
		lockedOnly.setKeywordPattern("%絞り込み確認%");
		lockedOnly.setLockedOnly(true);
		lockedOnly.setLimit(100);
		UserSearchCondition otherRole = new UserSearchCondition();
		otherRole.setKeywordPattern("%絞り込み確認%");
		otherRole.setRoleId(1L);
		otherRole.setLimit(100);
		UserSearchCondition paged = new UserSearchCondition();
		paged.setKeywordPattern("%絞り込み確認%");
		paged.setLimit(1);
		paged.setOffset(1);

		assertThat(userCriteria.listBySearch(lockedOnly)).extracting(User::getId).containsExactly(locked);
		assertThat(userCriteria.countBySearch(otherRole)).isEqualTo(0);
		assertThat(userCriteria.countBySearch(paged)).isEqualTo(2);
		assertThat(userCriteria.listBySearch(paged)).extracting(User::getId).containsExactly(unlocked);
	}

	@Test
	@DisplayName("listIdsByNameContainingIncludingDeleted：氏名にキーワードを含むユーザを、削除済みも含めて返す")
	void listIdsByNameContainingIncludingDeleted() {
		long active = user("検索対象Ａ", "a@example.com", null);
		long deleted = user("検索対象Ｂ", "b@example.com", NOW);
		user("別の人", "c@example.com", null);

		assertThat(userCriteria.listIdsByNameContainingIncludingDeleted("%検索対象%")).containsExactlyInAnyOrder(active, deleted);
	}

	@Test
	@DisplayName("listOptionsByKeyword：削除済みのユーザは候補に出さない。氏名の順で、同じ氏名なら ID の順。件数の上限を守る")
	void listOptionsByKeyword() {
		user("候補確認", "option-1@example.com", null);
		user("候補確認", "option-2@example.com", null);
		user("候補確認ア", "option-3@example.com", null);
		user("候補確認削除済み", "option-deleted@example.com", NOW);

		List<UserOption> rows = userCriteria.listOptionsByKeyword("%候補確認%", 10);
		List<UserOption> limited = userCriteria.listOptionsByKeyword("%候補確認%", 2);

		assertThat(rows).extracting(UserOption::getEmail)
				.containsExactly("option-1@example.com", "option-2@example.com", "option-3@example.com");
		assertThat(limited).extracting(UserOption::getEmail).containsExactly("option-1@example.com", "option-2@example.com");
	}

	int failedCount(long id) {
		return jdbc.queryForObject("SELECT failed_login_count FROM users WHERE id = ?", Integer.class, id);
	}

	LocalDateTime lockedAt(long id) {
		java.sql.Timestamp value = jdbc.queryForObject("SELECT locked_at FROM users WHERE id = ?", java.sql.Timestamp.class, id);
		return value == null ? null : value.toLocalDateTime();
	}

	String passwordHash(long id) {
		return jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, id);
	}

	@Test
	@DisplayName("insert：ユーザを1行足して 1 を返し、row に id が入る。パスワード・ロック・削除は空、失敗の回数と version は 0。生成列（user_code_active・email_active）に値が入る（G-03。criteria.md 4.1）")
	void insert() {
		User row = newUser("A12345", "山田太郎", "yamada@example.com");

		assertThat(userCriteria.insert(row)).isEqualTo(1);

		assertThat(row.getId()).isNotNull();
		Map<String, Object> saved = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", row.getId());
		assertThat(saved.get("user_code")).isEqualTo("A12345");
		assertThat(saved.get("name")).isEqualTo("山田太郎");
		assertThat(saved.get("email")).isEqualTo("yamada@example.com");
		assertThat(saved.get("role_id")).isEqualTo(ROLE_EMPLOYEE);
		assertThat(saved.get("password_hash")).isNull();
		assertThat(saved.get("failed_login_count")).isEqualTo(0);
		assertThat(saved.get("locked_at")).isNull();
		assertThat(saved.get("session_valid_after")).isNull();
		assertThat(saved.get("deleted_at")).isNull();
		assertThat(saved.get("version")).isEqualTo(0);
		assertThat(saved.get("created_at")).isEqualTo(NOW);
		assertThat(saved.get("created_by")).isEqualTo(1L);
		assertThat(saved.get("updated_at")).isEqualTo(NOW);
		assertThat(saved.get("updated_by")).isEqualTo(1L);
		assertThat(saved.get("user_code_active")).isEqualTo("A12345");
		assertThat(saved.get("email_active")).isEqualTo("yamada@example.com");
	}

	@Test
	@DisplayName("insert：削除されていないユーザと同じユーザIDは DuplicateKeyException（uk_users_user_code_active）。大文字と小文字が違えば足せる")
	void insertDuplicateUserCode() {
		userCriteria.insert(newUser("A12345", "山田", "a@example.com"));

		assertThatThrownBy(() -> userCriteria.insert(newUser("A12345", "山本", "b@example.com")))
				.isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_users_user_code_active");
		assertThat(userCriteria.insert(newUser("a12345", "山本", "b@example.com"))).isEqualTo(1);
	}

	@Test
	@DisplayName("insert：削除されていないユーザと同じメールアドレスは DuplicateKeyException（uk_users_email_active）")
	void insertDuplicateEmail() {
		userCriteria.insert(newUser("A1", "山田", "same@example.com"));

		assertThatThrownBy(() -> userCriteria.insert(newUser("B1", "山本", "same@example.com")))
				.isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_users_email_active");
	}

	@Test
	@DisplayName("insert：削除済みのユーザのユーザID・メールアドレスは、使い直せる")
	void insertReusesDeletedUserCodeAndEmail() {
		long deleted = user("削除済み", "reuse@example.com", NOW);
		change("UPDATE users SET user_code = 'Reuse1' WHERE id = ?", deleted);

		assertThat(userCriteria.insert(newUser("Reuse1", "山田", "reuse@example.com"))).isEqualTo(1);
	}

	@Test
	@DisplayName("countGroupByRoleId：権限ごとに、削除されていないユーザを数える（ロック中も数える）。人のいない権限は出ない（H-01）")
	void countGroupByRoleId() {
		long locked = user("ロック中", "locked@example.com", null);
		jdbc.update("UPDATE users SET locked_at = ? WHERE id = ?", NOW, locked);
		user("在籍", "active@example.com", null);
		user("削除済み", "gone@example.com", NOW);
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, ?, ?)", "人なし",
				NOW, NOW);

		// 総務は最初の2人（最初の総務の担当者と、開発用のユーザ）。一般社員は開発用のユーザ1人と「ロック中」「在籍」の3人
		assertThat(userCriteria.countGroupByRoleId())
				.extracting(RoleUserCount::getRoleId, RoleUserCount::getUserCount)
				.containsExactlyInAnyOrder(tuple(1L, 2L), tuple(ROLE_EMPLOYEE, 3L));
	}

	@Test
	@DisplayName("countByRoleId：その権限の、削除されていないユーザを数える（ロック中も数える）。いない権限・ない権限は 0（H-05）")
	void countByRoleId() {
		long locked = user("ロック中", "locked@example.com", null);
		jdbc.update("UPDATE users SET locked_at = ? WHERE id = ?", NOW, locked);
		user("在籍", "active@example.com", null);
		user("削除済み", "gone@example.com", NOW);
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, ?, ?)", "人なし",
				NOW, NOW);
		long unused = jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", Long.class, "人なし");

		// 総務は最初の2人（最初の総務の担当者と、開発用のユーザ）。一般社員は開発用のユーザ1人と「ロック中」「在籍」の3人
		assertThat(userCriteria.countByRoleId(unused)).isZero();
		assertThat(userCriteria.countByRoleId(1L)).isEqualTo(2);
		assertThat(userCriteria.countByRoleId(ROLE_EMPLOYEE)).isEqualTo(3);
		assertThat(userCriteria.countByRoleId(999_999_999L)).isZero();
	}

	@Test
	@DisplayName("markDeleted：削除されていない人だけ、deleted_at・updated_at・updated_by・version を書き換えて 1。削除済み・ないIDは 0 で変えない（G-05）")
	void markDeleted() {
		long active = user("山田", "yamada@example.com", null);
		long other = user("鈴木", "suzuki@example.com", null);
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(userCriteria.markDeleted(active, 1L, 4, LATER)).isEqualTo(1);
		assertThat(userCriteria.markDeleted(deleted, 1L, 4, LATER)).isEqualTo(0);
		assertThat(userCriteria.markDeleted(999_999_999L, 1L, 4, LATER)).isEqualTo(0);

		assertThat(jdbc.queryForMap(
				"SELECT name, email, deleted_at, updated_at, updated_by, version FROM users WHERE id = ?", active))
				.containsEntry("name", "山田").containsEntry("email", "yamada@example.com")
				.containsEntry("deleted_at", LATER).containsEntry("updated_at", LATER)
				.containsEntry("updated_by", 1L).containsEntry("version", 4);
		assertThat(jdbc.queryForMap("SELECT deleted_at, version FROM users WHERE id = ?", other))
				.containsEntry("deleted_at", null).containsEntry("version", 0);
		assertThat(jdbc.queryForMap("SELECT deleted_at, version FROM users WHERE id = ?", deleted))
				.containsEntry("deleted_at", NOW).containsEntry("version", 0);
	}

	private User newUser(String userCode, String name, String email) {
		User row = new User();
		row.setUserCode(userCode);
		row.setName(name);
		row.setEmail(email);
		row.setRoleId(ROLE_EMPLOYEE);
		row.setCreatedAt(NOW);
		row.setCreatedBy(1L);
		row.setUpdatedAt(NOW);
		row.setUpdatedBy(1L);
		return row;
	}
}

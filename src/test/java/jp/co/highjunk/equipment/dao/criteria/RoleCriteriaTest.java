package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * RoleCriteria（roles の DB の読み書き）のテスト（詳細設計 criteria.md 4.6・6章 No.2・3）。
 * 最初のデータ（権限 id 1＝総務、2＝一般社員）を使う。
 */
@DisplayName("RoleCriteria")
class RoleCriteriaTest extends CriteriaTestBase {

	@Autowired
	RoleCriteria roleCriteria;

	long deletedRole() {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at, deleted_at) VALUES (?, FALSE, ?, ?, ?)",
				"削除済みの権限", NOW, NOW, NOW);
		return lastInsertId();
	}

	@Test
	@DisplayName("findByIdIncludingDeleted：削除済みの権限も返す。ない行は null")
	void findByIdIncludingDeleted() {
		long deleted = deletedRole();

		assertThat(roleCriteria.findByIdIncludingDeleted(ROLE_EMPLOYEE).getName()).isEqualTo("一般社員");
		assertThat(roleCriteria.findByIdIncludingDeleted(deleted).getName()).isEqualTo("削除済みの権限");
		assertThat(roleCriteria.findByIdIncludingDeleted(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("findById：削除されていない権限だけ返す。削除済み・ないIDは null（H-04）")
	void findById() {
		long deleted = deletedRole();

		assertThat(roleCriteria.findById(ROLE_EMPLOYEE).getName()).isEqualTo("一般社員");
		assertThat(roleCriteria.findById(deleted)).isNull();
		assertThat(roleCriteria.findById(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("existsById：削除されていない権限だけ true。削除済み・ないIDは false")
	void existsById() {
		long deleted = deletedRole();

		assertThat(roleCriteria.existsById(ROLE_EMPLOYEE)).isTrue();
		assertThat(roleCriteria.existsById(deleted)).isFalse();
		assertThat(roleCriteria.existsById(999_999_999L)).isFalse();
	}

	@Test
	@DisplayName("findIdByIdForUpdate：削除されていない権限は ID を返す。削除済み・ないIDは null（H-04）")
	void findIdByIdForUpdate() {
		long deleted = deletedRole();

		assertThat(roleCriteria.findIdByIdForUpdate(ROLE_EMPLOYEE)).isEqualTo(ROLE_EMPLOYEE);
		assertThat(roleCriteria.findIdByIdForUpdate(deleted)).isNull();
		assertThat(roleCriteria.findIdByIdForUpdate(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("updateByIdAndVersion：version が同じ、削除されていない行だけを変えて 1 を返す。違えば 0 で変えない（H-04）")
	void updateByIdAndVersion() {
		long deleted = deletedRole();
		Role role = roleCriteria.findById(ROLE_EMPLOYEE);
		role.setName("社員");
		role.setVersion(1);

		assertThat(roleCriteria.updateByIdAndVersion(ROLE_EMPLOYEE, 9, role)).isZero();
		assertThat(jdbc.queryForObject("SELECT name FROM roles WHERE id = ?", String.class, ROLE_EMPLOYEE))
				.isEqualTo("一般社員");

		assertThat(roleCriteria.updateByIdAndVersion(ROLE_EMPLOYEE, 0, role)).isEqualTo(1);
		assertThat(jdbc.queryForMap("SELECT name, version, is_default FROM roles WHERE id = ?", ROLE_EMPLOYEE))
				.containsEntry("name", "社員").containsEntry("version", 1).containsEntry("is_default", true);

		assertThat(roleCriteria.updateByIdAndVersion(deleted, 0, role)).isZero();
	}

	@Test
	@DisplayName("markDeleted：1 を返して論理削除する（deleted_at・updated_at・version・更新者）。名前は変えない。すでに削除済み・ないIDは 0 で変えない（H-05。criteria.md 4.6）")
	void markDeleted() {
		long deleted = deletedRole();

		assertThat(roleCriteria.markDeleted(ROLE_EMPLOYEE, 1L, 1, NOW)).isEqualTo(1);
		assertThat(jdbc.queryForMap("SELECT name, is_default, version, updated_by, deleted_at, updated_at FROM roles "
				+ "WHERE id = ?", ROLE_EMPLOYEE))
				.containsEntry("name", "一般社員").containsEntry("is_default", true).containsEntry("version", 1)
				.containsEntry("deleted_at", NOW).containsEntry("updated_at", NOW)
				.hasEntrySatisfying("updated_by", id -> assertThat(((Number) id).longValue()).isEqualTo(1L));

		assertThat(roleCriteria.markDeleted(ROLE_EMPLOYEE, 1L, 2, NOW)).isZero();
		assertThat(roleCriteria.markDeleted(deleted, 1L, 1, NOW)).isZero();
		assertThat(roleCriteria.markDeleted(999_999_999L, 1L, 1, NOW)).isZero();
		assertThat(jdbc.queryForObject("SELECT version FROM roles WHERE id = ?", Integer.class, ROLE_EMPLOYEE))
				.isEqualTo(1);
	}

	@Test
	@DisplayName("findIdByIdForShare：削除されていない権限は ID を返す。削除済み・ないIDは null（G-03。ZPOP-471）")
	void findIdByIdForShare() {
		long deleted = deletedRole();

		assertThat(roleCriteria.findIdByIdForShare(ROLE_EMPLOYEE)).isEqualTo(ROLE_EMPLOYEE);
		assertThat(roleCriteria.findIdByIdForShare(deleted)).isNull();
		assertThat(roleCriteria.findIdByIdForShare(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("listByIdsIncludingDeleted：削除済みも返す。ないIDは出ない。空なら空")
	void listByIdsIncludingDeleted() {
		long deleted = deletedRole();

		assertThat(roleCriteria.listByIdsIncludingDeleted(List.of(1L, deleted, 999_999_999L))).extracting(Role::getId)
				.containsExactlyInAnyOrder(1L, deleted);
		assertThat(roleCriteria.listByIdsIncludingDeleted(List.of())).isEmpty();
	}

	@Test
	@DisplayName("findDefault：一般社員の権限（is_default が true で、削除されていないもの）を返す（G-03。criteria.md 4.6）")
	void findDefault() {
		Role role = roleCriteria.findDefault();

		assertThat(role.getId()).isEqualTo(ROLE_EMPLOYEE);
		assertThat(role.getName()).isEqualTo("一般社員");
		assertThat(role.getIsDefault()).isTrue();
	}

	@Test
	@DisplayName("findDefault：その権限が削除済みなら null。is_default の権限がなくても null（例外にしない）")
	void findDefaultWhenNone() {
		change("UPDATE roles SET deleted_at = ? WHERE id = ?", NOW, ROLE_EMPLOYEE);
		assertThat(roleCriteria.findDefault()).isNull();

		change("UPDATE roles SET deleted_at = NULL, is_default = FALSE WHERE id = ?", ROLE_EMPLOYEE);
		assertThat(roleCriteria.findDefault()).isNull();
	}

	@Test
	@DisplayName("listAllOrdered：削除されていない権限だけを、ID の小さい順に返す（H-01）")
	void listAllOrdered() {
		long deleted = deletedRole();
		jdbc.update("INSERT INTO roles (id, name, is_default, created_at, updated_at) VALUES (200, ?, FALSE, ?, ?)",
				"あ", NOW, NOW);
		jdbc.update("INSERT INTO roles (id, name, is_default, created_at, updated_at) VALUES (100, ?, FALSE, ?, ?)",
				"ん", NOW, NOW);

		assertThat(roleCriteria.listAllOrdered()).extracting(Role::getId)
				.containsExactly(1L, ROLE_EMPLOYEE, 100L, 200L)
				.doesNotContain(deleted);
	}

	@Test
	@DisplayName("existsByName：削除されていない権限に同じ名前があれば true。削除済みは数えない。excludeId の権限は数えない（H-03）")
	void existsByName() {
		deletedRole();

		assertThat(roleCriteria.existsByName("一般社員", null)).isTrue();
		assertThat(roleCriteria.existsByName("一般社員", ROLE_EMPLOYEE)).isFalse();
		assertThat(roleCriteria.existsByName("一般社員", 1L)).isTrue();
		assertThat(roleCriteria.existsByName("削除済みの権限", null)).isFalse();
		assertThat(roleCriteria.existsByName("ない権限", null)).isFalse();
	}

	@Test
	@DisplayName("insert：1行足し、row に id が入る。version は初期値の 0。入れていない列は NULL（H-03）")
	void insert() {
		Role row = new Role();
		row.setName("経理");
		row.setIsDefault(false);
		row.setCreatedAt(NOW);
		row.setUpdatedAt(NOW);

		assertThat(roleCriteria.insert(row)).isEqualTo(1);

		Role saved = roleCriteria.findByIdIncludingDeleted(row.getId());
		assertThat(saved.getName()).isEqualTo("経理");
		assertThat(saved.getIsDefault()).isFalse();
		assertThat(saved.getVersion()).isZero();
		assertThat(saved.getCreatedBy()).isNull();
		assertThat(saved.getUpdatedBy()).isNull();
		assertThat(saved.getDeletedAt()).isNull();
	}

	@Test
	@DisplayName("insert：削除されていない権限と同じ名前は、DuplicateKeyException のまま通す（H-03）")
	void insertDuplicatedName() {
		Role row = new Role();
		row.setName("一般社員");
		row.setIsDefault(false);
		row.setCreatedAt(NOW);
		row.setUpdatedAt(NOW);

		assertThatThrownBy(() -> roleCriteria.insert(row)).isInstanceOf(DuplicateKeyException.class);
	}
}

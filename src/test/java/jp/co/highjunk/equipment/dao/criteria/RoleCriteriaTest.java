package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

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
	@DisplayName("existsById：削除されていない権限だけ true。削除済み・ないIDは false")
	void existsById() {
		long deleted = deletedRole();

		assertThat(roleCriteria.existsById(ROLE_EMPLOYEE)).isTrue();
		assertThat(roleCriteria.existsById(deleted)).isFalse();
		assertThat(roleCriteria.existsById(999_999_999L)).isFalse();
	}

	@Test
	@DisplayName("listByIdsIncludingDeleted：削除済みも返す。ないIDは出ない。空なら空")
	void listByIdsIncludingDeleted() {
		long deleted = deletedRole();

		assertThat(roleCriteria.listByIdsIncludingDeleted(List.of(1L, deleted, 999_999_999L))).extracting(Role::getId)
				.containsExactlyInAnyOrder(1L, deleted);
		assertThat(roleCriteria.listByIdsIncludingDeleted(List.of())).isEmpty();
	}
}

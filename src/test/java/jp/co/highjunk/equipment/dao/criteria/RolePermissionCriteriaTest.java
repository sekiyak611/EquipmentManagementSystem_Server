package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import jp.co.highjunk.equipment.dao.entity.RolePermission;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * RolePermissionCriteria（role_permissions の DB の読み書き）のテスト（詳細設計 criteria.md 4.6）。
 * 最初のデータ（総務は権限項目 18、一般社員は LOAN_SELF・CONFIRM_SELF の2つ。データ設計 5.3）を使う。
 */
@DisplayName("RolePermissionCriteria")
class RolePermissionCriteriaTest extends CriteriaTestBase {

	@Autowired
	RolePermissionCriteria rolePermissionCriteria;

	@Test
	@DisplayName("listPermissionCodesByRoleId：その権限が持つ権限項目のコード（一般社員は2つ、総務は18）")
	void listPermissionCodesByRoleId() {
		assertThat(rolePermissionCriteria.listPermissionCodesByRoleId(ROLE_EMPLOYEE))
				.containsExactlyInAnyOrder("LOAN_SELF", "CONFIRM_SELF");
		assertThat(rolePermissionCriteria.listPermissionCodesByRoleId(1L)).hasSize(18);
	}

	@Test
	@DisplayName("listPermissionCodesByRoleId：ない権限なら空")
	void missingRole() {
		assertThat(rolePermissionCriteria.listPermissionCodesByRoleId(999_999_999L)).isEmpty();
	}

	@Test
	@DisplayName("listRoleIdsByPermissionCode：その権限項目を持つ権限のIDだけを返す（H-04）")
	void listRoleIdsByPermissionCode() {
		assertThat(rolePermissionCriteria.listRoleIdsByPermissionCode("PERMISSION_MANAGE")).containsExactly(1L);
		assertThat(rolePermissionCriteria.listRoleIdsByPermissionCode("LOAN_SELF"))
				.containsExactlyInAnyOrder(1L, ROLE_EMPLOYEE);
		assertThat(rolePermissionCriteria.listRoleIdsByPermissionCode("NO_SUCH_CODE")).isEmpty();
	}

	@Test
	@DisplayName("listByRoleIds：指定した権限の行だけをまとめて返す。ないIDは出ない（H-01）")
	void listByRoleIds() {
		assertThat(rolePermissionCriteria.listByRoleIds(List.of(ROLE_EMPLOYEE, 999_999_999L)))
				.extracting(RolePermission::getRoleId, RolePermission::getPermissionCode)
				.containsExactlyInAnyOrder(tuple(ROLE_EMPLOYEE, "LOAN_SELF"), tuple(ROLE_EMPLOYEE, "CONFIRM_SELF"));
		assertThat(rolePermissionCriteria.listByRoleIds(List.of(1L, ROLE_EMPLOYEE))).hasSize(20);
	}

	@Test
	@DisplayName("listByRoleIds：空なら空（条件のない読み込みにしない）")
	void listByRoleIdsEmpty() {
		assertThat(rolePermissionCriteria.listByRoleIds(List.of())).isEmpty();
	}

	@Test
	@DisplayName("insertAll：まとめて足し、足した件数を返す（H-03）")
	void insertAll() {
		change("INSERT INTO roles (id, name, is_default, created_at, updated_at) VALUES (100, '経理', FALSE, ?, ?)", NOW,
				NOW);

		int count = rolePermissionCriteria
				.insertAll(List.of(row(100L, "LOAN_SELF"), row(100L, "EQUIPMENT_VIEW")));

		assertThat(count).isEqualTo(2);
		assertThat(rolePermissionCriteria.listPermissionCodesByRoleId(100L))
				.containsExactlyInAnyOrder("LOAN_SELF", "EQUIPMENT_VIEW");
	}

	@Test
	@DisplayName("insertAll：空なら 0（SQL を出して失敗しない）")
	void insertAllEmpty() {
		assertThat(rolePermissionCriteria.insertAll(List.of())).isZero();
	}

	@Test
	@DisplayName("deleteByRoleIdAndCodes：その権限の、指定したコードの行だけを消して、件数を返す。ほかの権限の行は残る（H-04）")
	void deleteByRoleIdAndCodes() {
		assertThat(rolePermissionCriteria.deleteByRoleIdAndCodes(ROLE_EMPLOYEE, List.of("LOAN_SELF", "USER_VIEW")))
				.isEqualTo(1);

		assertThat(rolePermissionCriteria.listPermissionCodesByRoleId(ROLE_EMPLOYEE)).containsExactly("CONFIRM_SELF");
		assertThat(rolePermissionCriteria.listPermissionCodesByRoleId(1L)).hasSize(18);
	}

	@Test
	@DisplayName("deleteByRoleIdAndCodes：空なら 0 で、何も消さない（条件のない DELETE にしない）")
	void deleteByRoleIdAndCodesEmpty() {
		assertThat(rolePermissionCriteria.deleteByRoleIdAndCodes(ROLE_EMPLOYEE, List.of())).isZero();

		assertThat(rolePermissionCriteria.listPermissionCodesByRoleId(ROLE_EMPLOYEE)).hasSize(2);
	}

	private static RolePermission row(long roleId, String code) {
		RolePermission row = new RolePermission();
		row.setRoleId(roleId);
		row.setPermissionCode(code);
		return row;
	}
}

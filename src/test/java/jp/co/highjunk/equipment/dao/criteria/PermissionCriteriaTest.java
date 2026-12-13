package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import jp.co.highjunk.equipment.dao.entity.Permission;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * PermissionCriteria（permissions の DB の読み書き）のテスト（詳細設計 criteria.md 4.6・6章 No.3）。
 * 最初のデータ（権限項目 18件。並び順 sort_order は EQUIPMENT_VIEW=1、LOAN_SELF=6、CONFIRM_SELF=9。データ設計 5.3）を使う。
 */
@DisplayName("PermissionCriteria")
class PermissionCriteriaTest extends CriteriaTestBase {

	@Autowired
	PermissionCriteria permissionCriteria;

	@Test
	@DisplayName("listByCodesOrdered：送ったコードの権限項目を、並び順（sort_order）で返す。ないコードは出ない")
	void listByCodesOrdered() {
		List<Permission> rows = permissionCriteria
				.listByCodesOrdered(List.of("CONFIRM_SELF", "EQUIPMENT_VIEW", "NO_SUCH_CODE", "LOAN_SELF"));

		assertThat(rows).extracting(Permission::getCode).containsExactly("EQUIPMENT_VIEW", "LOAN_SELF", "CONFIRM_SELF");
	}

	@Test
	@DisplayName("listByCodesOrdered：コードが空なら、SQL を出さず空を返す（criteria.md 2章 No.9）")
	void emptyCodes() {
		assertThat(permissionCriteria.listByCodesOrdered(List.of())).isEmpty();
	}

	@Test
	@DisplayName("listAllOrdered：権限項目を全件（18件）、並び順（sort_order）で返す。データ設計 5.3 の表の上から順")
	void listAllOrdered() {
		List<Permission> rows = permissionCriteria.listAllOrdered();

		assertThat(rows).hasSize(18);
		assertThat(rows).extracting(Permission::getCode).containsExactly("EQUIPMENT_VIEW", "EQUIPMENT_CREATE",
				"EQUIPMENT_UPDATE", "EQUIPMENT_DELETE", "CATEGORY_MANAGE", "LOAN_SELF", "LOAN_MANAGE",
				"LOAN_HISTORY_VIEW", "CONFIRM_SELF", "CONFIRM_ALL", "CONFIRM_CSV", "REMINDER_LOG_VIEW", "USER_VIEW",
				"USER_CREATE", "USER_UPDATE", "USER_DELETE", "PERMISSION_VIEW", "PERMISSION_MANAGE");
		assertThat(rows).extracting(Permission::getSortOrder).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12,
				13, 14, 15, 16, 17, 18);
	}

	@Test
	@DisplayName("listAllOrdered：1件の中身（コード・名前・区分）が、データ設計 5.3 のとおり")
	void listAllOrderedFields() {
		List<Permission> rows = permissionCriteria.listAllOrdered();

		Permission first = rows.get(0);
		assertThat(first.getCode()).isEqualTo("EQUIPMENT_VIEW");
		assertThat(first.getName()).isEqualTo("備品一覧を見る");
		assertThat(first.getGroupName()).isEqualTo("備品");
		Permission last = rows.get(17);
		assertThat(last.getCode()).isEqualTo("PERMISSION_MANAGE");
		assertThat(last.getName()).isEqualTo("権限を管理する");
		assertThat(last.getGroupName()).isEqualTo("ユーザ・権限");
	}

	@Test
	@DisplayName("listAllOrdered：並び順（sort_order）を入れ替えると、返す順も変わる（コードの順・入れた順ではない）")
	void listAllOrderedFollowsSortOrder() {
		change("UPDATE permissions SET sort_order = 100 WHERE code = 'EQUIPMENT_VIEW'");
		change("UPDATE permissions SET sort_order = 0 WHERE code = 'PERMISSION_MANAGE'");

		List<Permission> rows = permissionCriteria.listAllOrdered();

		assertThat(rows).hasSize(18);
		assertThat(rows.get(0).getCode()).isEqualTo("PERMISSION_MANAGE");
		assertThat(rows.get(1).getCode()).isEqualTo("EQUIPMENT_CREATE");
		assertThat(rows.get(17).getCode()).isEqualTo("EQUIPMENT_VIEW");
	}
}

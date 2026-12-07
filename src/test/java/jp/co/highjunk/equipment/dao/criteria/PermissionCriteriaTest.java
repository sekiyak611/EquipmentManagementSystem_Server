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
}

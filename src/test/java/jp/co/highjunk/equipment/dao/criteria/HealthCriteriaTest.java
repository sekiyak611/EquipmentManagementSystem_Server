package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * HealthCriteria（テーブルを使わない、A-08 のデータベースの確かめ）のテスト（詳細設計 criteria.md 4.7）。
 */
@DisplayName("HealthCriteria")
class HealthCriteriaTest extends CriteriaTestBase {

	@Autowired
	HealthCriteria healthCriteria;

	@Test
	@DisplayName("ping：データベースにつながれば 1 を返す（SELECT 1）")
	void ping() {
		assertThat(healthCriteria.ping()).isEqualTo(1);
	}
}

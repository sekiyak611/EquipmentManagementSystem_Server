package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * HolidayCriteria（holidays の DB の読み書き）のテスト（詳細設計 criteria.md 4.7）。
 * 最初のデータの祝日（V3 の 2026-11-23＝勤労感謝の日）を使う。
 */
@DisplayName("HolidayCriteria")
class HolidayCriteriaTest extends CriteriaTestBase {

	@Autowired
	HolidayCriteria holidayCriteria;

	@Test
	@DisplayName("existsByDate：祝日なら true、そうでない日は false")
	void existsByDate() {
		assertThat(holidayCriteria.existsByDate(LocalDate.of(2026, 11, 23))).isTrue();
		assertThat(holidayCriteria.existsByDate(LocalDate.of(2026, 11, 22))).isFalse();
		assertThat(holidayCriteria.existsByDate(LocalDate.of(2026, 11, 24))).isFalse();
	}
}

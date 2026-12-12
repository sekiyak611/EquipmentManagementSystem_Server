package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;

/**
 * EquipmentNotLentCheck（備品が貸出中でないか。C-05 の400。詳細設計 equipment/management/C-05_備品を削除する.md の5章 No.4）の中身のテスト。
 * DB は使わず、LoanCriteria を偽物にする。DB を使った確かめ（返却済み・取り消し済みは貸出中でない）は EquipmentManagementDeleteItemApiTest と LoanCriteriaTest。
 */
@DisplayName("EquipmentNotLentCheck（備品が貸出中でないか）")
class EquipmentNotLentCheckTest {

	LoanCriteria loanCriteria = mock(LoanCriteria.class);

	EquipmentNotLentCheck check = new EquipmentNotLentCheck(loanCriteria);

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

	@Test
	@DisplayName("貸出中の履歴が0件：守れている（その備品の ID で数える）")
	void notLent() {
		when(loanCriteria.countLentByEquipmentId(7L)).thenReturn(0L);
		assertThat(check.isValid(7L, context)).isTrue();
		verify(loanCriteria).countLentByEquipmentId(7L);
	}

	@ParameterizedTest(name = "貸出中の履歴が {0} 件")
	@ValueSource(longs = { 1, 2, 100 })
	@DisplayName("貸出中の履歴が1件以上：守れていない")
	void lent(long count) {
		when(loanCriteria.countLentByEquipmentId(7L)).thenReturn(count);
		assertThat(check.isValid(7L, context)).isFalse();
	}

	@Test
	@DisplayName("ID が null：数えずに、守れている扱い（対象があるかは別のチェックが見る）")
	void nullId() {
		assertThat(check.isValid(null, context)).isTrue();
		verifyNoInteractions(loanCriteria);
	}

	@Test
	@DisplayName("アノテーションの message の最初の値は E00022（貸出中の備品は削除できません。のコード）")
	void defaultMessageIsCode() throws Exception {
		assertThat(EquipmentNotLent.class.getMethod("message").getDefaultValue()).isEqualTo("E00022");
	}
}

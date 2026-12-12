package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;

/**
 * EquipmentNotLentWhenDisposedCheck（貸出中の備品は廃棄にできない。C-04 の400）の中身のテスト。
 * DB は使わず、LoanCriteria を偽物にする。DB を使った確かめは EquipmentManagementUpdateItemApiTest。
 */
@DisplayName("EquipmentNotLentWhenDisposedCheck（貸出中の備品は廃棄にできない）")
class EquipmentNotLentWhenDisposedCheckTest {

	LoanCriteria loanCriteria = mock(LoanCriteria.class);

	EquipmentNotLentWhenDisposedCheck check = new EquipmentNotLentWhenDisposedCheck(loanCriteria);

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

	ConstraintValidatorContext.ConstraintViolationBuilder builder = mock(ConstraintValidatorContext.ConstraintViolationBuilder.class);

	ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext nodeBuilder = mock(
			ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext.class);

	@Test
	@DisplayName("廃棄にする・貸出中：守れていない。誤りは status の欄に付ける（デフォルトの誤りは消す）")
	void disposedWhileLent() {
		when(loanCriteria.countLentByEquipmentId(7L)).thenReturn(1L);
		when(context.getDefaultConstraintMessageTemplate()).thenReturn(EquipmentNotLentWhenDisposed.MESSAGE);
		when(context.buildConstraintViolationWithTemplate(EquipmentNotLentWhenDisposed.MESSAGE)).thenReturn(builder);
		when(builder.addPropertyNode("status")).thenReturn(nodeBuilder);
		assertThat(check.isValid(target(7L, EquipmentStatus.DISPOSED), context)).isFalse();
		verify(context).disableDefaultConstraintViolation();
		verify(builder).addPropertyNode("status");
		verify(nodeBuilder).addConstraintViolation();
	}

	@Test
	@DisplayName("廃棄にする・貸出中でない（返却済み・取り消しだけ。数が 0）：守れている")
	void disposedWhileNotLent() {
		when(loanCriteria.countLentByEquipmentId(7L)).thenReturn(0L);
		assertThat(check.isValid(target(7L, EquipmentStatus.DISPOSED), context)).isTrue();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = EquipmentStatus.class, names = "DISPOSED", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("廃棄以外の管理状態（管理中・不明）：貸出中でも守れている。貸出を数えもしない")
	void notDisposed(EquipmentStatus status) {
		assertThat(check.isValid(target(7L, status), context)).isTrue();
		verifyNoInteractions(loanCriteria);
	}

	@Test
	@DisplayName("対象・ID・管理状態が null：数えずに、守れている扱い")
	void nulls() {
		assertThat(check.isValid(null, context)).isTrue();
		assertThat(check.isValid(target(null, EquipmentStatus.DISPOSED), context)).isTrue();
		assertThat(check.isValid(target(7L, null), context)).isTrue();
		verifyNoInteractions(loanCriteria);
	}

	static EquipmentNotLentWhenDisposed.Target target(Long id, EquipmentStatus status) {
		return new EquipmentNotLentWhenDisposed.Target() {
			@Override
			public Long getId() {
				return id;
			}

			@Override
			public EquipmentStatus getStatus() {
				return status;
			}
		};
	}
}

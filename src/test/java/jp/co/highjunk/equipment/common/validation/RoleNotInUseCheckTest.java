package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.ResourceBundleMessageSource;

import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;

/**
 * RoleNotInUseCheck（権限を使っている人がいないか。H-05 の400）の中身のテスト。DB は使わず、UserCriteria を偽物にする。
 * 期待する結果の根拠は、画面設計 20章の文と、H-05 の6章・12章の No.4（1000人以上は「1,000人」）。
 */
@DisplayName("RoleNotInUseCheck（権限を使っている人がいないか）")
class RoleNotInUseCheckTest {

	UserCriteria userCriteria = mock(UserCriteria.class);

	RoleNotInUseCheck check = new RoleNotInUseCheck(userCriteria, errorMessages());

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class, RETURNS_DEEP_STUBS);

	@Test
	@DisplayName("使っている人が0人：守れている")
	void notUsed() {
		when(userCriteria.countByRoleId(7L)).thenReturn(0L);
		assertThat(check.isValid(7L, context)).isTrue();
		verifyNoInteractions(context);
	}

	@Test
	@DisplayName("使っている人が1人：守れていない。文に人数が入る")
	void used() {
		when(userCriteria.countByRoleId(7L)).thenReturn(1L);
		assertThat(check.isValid(7L, context)).isFalse();
		assertThat(violationMessage()).isEqualTo("この権限を使っている人がいるため削除できません（1人）");
	}

	@Test
	@DisplayName("使っている人が1000人：人数は3桁ごとにカンマで区切る")
	void thousand() {
		when(userCriteria.countByRoleId(7L)).thenReturn(1000L);
		assertThat(check.isValid(7L, context)).isFalse();
		assertThat(violationMessage()).isEqualTo("この権限を使っている人がいるため削除できません（1,000人）");
	}

	@Test
	@DisplayName("ID が null：読まずに、守れている扱い")
	void nullId() {
		assertThat(check.isValid(null, context)).isTrue();
		verifyNoInteractions(userCriteria);
	}

	private String violationMessage() {
		ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
		verify(context).disableDefaultConstraintViolation();
		verify(context).buildConstraintViolationWithTemplate(message.capture());
		verify(context.buildConstraintViolationWithTemplate(anyString())).addConstraintViolation();
		return message.getValue();
	}

	private static ErrorMessages errorMessages() {
		ResourceBundleMessageSource source = new ResourceBundleMessageSource();
		source.setBasename("errormessage");
		source.setDefaultEncoding("UTF-8");
		return new ErrorMessages(source);
	}
}

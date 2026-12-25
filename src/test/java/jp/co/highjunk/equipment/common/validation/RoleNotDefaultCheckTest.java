package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;

/**
 * RoleNotDefaultCheck（一般社員の権限でないか。H-05 の400）の中身のテスト。DB は使わず、RoleCriteria を偽物にする。
 */
@DisplayName("RoleNotDefaultCheck（一般社員の権限でないか）")
class RoleNotDefaultCheckTest {

	RoleCriteria roleCriteria = mock(RoleCriteria.class);

	RoleNotDefaultCheck check = new RoleNotDefaultCheck(roleCriteria);

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

	@Test
	@DisplayName("一般社員の権限でない：守れている")
	void notDefault() {
		when(roleCriteria.findById(7L)).thenReturn(role(false));
		assertThat(check.isValid(7L, context)).isTrue();
	}

	@Test
	@DisplayName("一般社員の権限：守れていない")
	void defaultRole() {
		when(roleCriteria.findById(2L)).thenReturn(role(true));
		assertThat(check.isValid(2L, context)).isFalse();
	}

	@Test
	@DisplayName("権限がない・削除済み（findById が null）：このチェックでは見ない（対象があるかは、別のチェックが404にする）")
	void roleMissing() {
		when(roleCriteria.findById(7L)).thenReturn(null);
		assertThat(check.isValid(7L, context)).isTrue();
	}

	@Test
	@DisplayName("ID が null：読まずに、守れている扱い")
	void nullId() {
		assertThat(check.isValid(null, context)).isTrue();
		verifyNoInteractions(roleCriteria);
	}

	@Test
	@DisplayName("文のコード E00073 は、errormessage.properties で、メッセージ一覧の文になる")
	void message() throws IOException {
		Properties messages = new Properties();
		try (Reader reader = new InputStreamReader(
				getClass().getResourceAsStream("/errormessage.properties"), StandardCharsets.UTF_8)) {
			messages.load(reader);
		}
		assertThat(messages.getProperty(RoleNotDefault.MESSAGE)).isEqualTo("一般社員の権限は削除できません");
	}

	private static Role role(boolean isDefault) {
		Role role = new Role();
		role.setIsDefault(isDefault);
		return role;
	}
}

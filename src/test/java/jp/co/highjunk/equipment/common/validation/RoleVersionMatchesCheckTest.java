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
 * RoleVersionMatchesCheck（権限の version が、画面を開いたときと同じか。H-04 の409）の中身のテスト。
 * DB は使わず、RoleCriteria を偽物にする。
 */
@DisplayName("RoleVersionMatchesCheck（権限の version が同じか）")
class RoleVersionMatchesCheckTest {

	RoleCriteria roleCriteria = mock(RoleCriteria.class);

	RoleVersionMatchesCheck check = new RoleVersionMatchesCheck(roleCriteria);

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

	@Test
	@DisplayName("今の version と、受け取った version が同じ：守れている")
	void same() {
		when(roleCriteria.findById(7L)).thenReturn(role(3));
		assertThat(check.isValid(target(7L, 3), context)).isTrue();
	}

	@Test
	@DisplayName("受け取った version が、今より小さい（先に保存された）・大きい：守れていない")
	void different() {
		when(roleCriteria.findById(7L)).thenReturn(role(3));
		assertThat(check.isValid(target(7L, 2), context)).isFalse();
		assertThat(check.isValid(target(7L, 4), context)).isFalse();
	}

	@Test
	@DisplayName("version が送られていない（null）：守れていない（今の version は null ではない）")
	void versionNull() {
		when(roleCriteria.findById(7L)).thenReturn(role(0));
		assertThat(check.isValid(target(7L, null), context)).isFalse();
	}

	@Test
	@DisplayName("権限がない・削除済み（findById が null）：このチェックでは見ない（対象があるかは、別のチェックが404にする）")
	void roleMissing() {
		when(roleCriteria.findById(7L)).thenReturn(null);
		assertThat(check.isValid(target(7L, 3), context)).isTrue();
	}

	@Test
	@DisplayName("対象や ID が null：読まずに、守れている扱い")
	void nullTarget() {
		assertThat(check.isValid(null, context)).isTrue();
		assertThat(check.isValid(target(null, 3), context)).isTrue();
		verifyNoInteractions(roleCriteria);
	}

	@Test
	@DisplayName("文のコード E00075 は、errormessage.properties で、メッセージ一覧の文になる")
	void message() throws IOException {
		Properties messages = new Properties();
		try (Reader reader = new InputStreamReader(
				getClass().getResourceAsStream("/errormessage.properties"), StandardCharsets.UTF_8)) {
			messages.load(reader);
		}
		assertThat(messages.getProperty(RoleVersionMatches.MESSAGE))
				.isEqualTo("ほかの人が先にこの権限を更新しました。画面を開き直して、最新の内容を確かめてください。");
	}

	static Role role(int version) {
		Role role = new Role();
		role.setVersion(version);
		return role;
	}

	static RoleVersionMatches.Target target(Long id, Integer version) {
		return new RoleVersionMatches.Target() {
			@Override
			public Long getId() {
				return id;
			}

			@Override
			public Integer getVersion() {
				return version;
			}
		};
	}
}

package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.ConstraintValidatorContext.ConstraintViolationBuilder;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.User;

/**
 * UserDeletableCheck（ユーザを削除できるか。G-05 の400）の中身のテスト。
 * DB は使わず、Criteria と数える部品を偽物にする。ユーザ 5 を削除する、操作する人はユーザ 9、という形で確かめる。
 */
@DisplayName("UserDeletableCheck（ユーザを削除できるか）")
class UserDeletableCheckTest {

	static final long TARGET = 5L;

	static final long OPERATOR = 9L;

	static final long ROLE = 1L;

	static final String MANAGE = "PERMISSION_MANAGE";

	LoanCriteria loanCriteria = mock(LoanCriteria.class);

	UserCriteria userCriteria = mock(UserCriteria.class);

	RolePermissionCriteria rolePermissionCriteria = mock(RolePermissionCriteria.class);

	PermissionManagerCounter counter = mock(PermissionManagerCounter.class);

	UserDeletableCheck check = new UserDeletableCheck(loanCriteria, userCriteria, rolePermissionCriteria, counter);

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

	ConstraintViolationBuilder builder = mock(ConstraintViolationBuilder.class);

	@BeforeEach
	void setUp() {
		when(context.buildConstraintViolationWithTemplate(anyString())).thenReturn(builder);
	}

	@Test
	@DisplayName("自分自身：E00063。借りている備品があり、権限を管理する最後の1人でも、この文だけ（読まない）")
	void self() {
		assertThat(check.isValid(target(TARGET, TARGET), context)).isFalse();
		verifyOnlyViolation("E00063");
		verifyNoInteractions(loanCriteria, userCriteria, rolePermissionCriteria, counter);
	}

	@Test
	@DisplayName("借りている備品がある：E00062。権限を管理する最後の1人でも、この文だけ（権限は読まない）")
	void hasLoan() {
		when(loanCriteria.listLentByUserId(TARGET)).thenReturn(List.of(new Loan()));

		assertThat(check.isValid(target(TARGET, OPERATOR), context)).isFalse();
		verifyOnlyViolation("E00062");
		verifyNoInteractions(userCriteria, rolePermissionCriteria, counter);
	}

	@Test
	@DisplayName("「権限を管理する」を持たない人：削除しても減らないので、削除できる（数えない）")
	void notManager() {
		user("LOAN_SELF");

		assertThat(check.isValid(target(TARGET, OPERATOR), context)).isTrue();
		verifyNoInteractions(counter, context);
	}

	@Test
	@DisplayName("「権限を管理する」を持つ人が、本人を入れて2人以上（同じ権限・別の権限）：削除できる")
	void anotherManagerRemains() {
		user(MANAGE);
		when(counter.countByRole()).thenReturn(Map.of(ROLE, 2L));
		assertThat(check.isValid(target(TARGET, OPERATOR), context)).isTrue();

		when(counter.countByRole()).thenReturn(Map.of(ROLE, 1L, 3L, 1L));
		assertThat(check.isValid(target(TARGET, OPERATOR), context)).isTrue();
		verifyNoInteractions(context);
	}

	@Test
	@DisplayName("「権限を管理する」を持つのが本人だけ：E00064")
	void lastManager() {
		user(MANAGE);
		when(counter.countByRole()).thenReturn(Map.of(ROLE, 1L));

		assertThat(check.isValid(target(TARGET, OPERATOR), context)).isFalse();
		verifyOnlyViolation("E00064");
	}

	@Test
	@DisplayName("対象・ID が null、ユーザがいない：守れている扱い（@UserExists が扱う）")
	void noTarget() {
		assertThat(check.isValid(null, context)).isTrue();
		assertThat(check.isValid(target(null, OPERATOR), context)).isTrue();
		verifyNoInteractions(loanCriteria, userCriteria, rolePermissionCriteria, counter);

		assertThat(check.isValid(target(TARGET, OPERATOR), context)).isTrue();
		verifyNoInteractions(rolePermissionCriteria, counter, context);
	}

	@Test
	@DisplayName("文のコード E00062〜E00064 は、errormessage.properties で、メッセージ一覧の文になる")
	void messages() throws IOException {
		Properties messages = new Properties();
		try (Reader reader = new InputStreamReader(
				getClass().getResourceAsStream("/errormessage.properties"), StandardCharsets.UTF_8)) {
			messages.load(reader);
		}
		assertThat(messages.getProperty(UserDeletable.HAS_LOAN))
				.isEqualTo("借りている備品があるため削除できません。先に返却を登録してください");
		assertThat(messages.getProperty(UserDeletable.SELF)).isEqualTo("自分自身は削除できません");
		assertThat(messages.getProperty(UserDeletable.NO_MANAGER)).isEqualTo("権限を管理できる人がいなくなるため削除できません");
	}

	/** 誤りは、そのコードの1つだけ（既定の文は出さない） */
	void verifyOnlyViolation(String code) {
		verify(context).disableDefaultConstraintViolation();
		verify(context).buildConstraintViolationWithTemplate(code);
		verify(builder).addConstraintViolation();
	}

	void user(String... codes) {
		User user = new User();
		user.setRoleId(ROLE);
		when(userCriteria.findById(TARGET)).thenReturn(user);
		when(rolePermissionCriteria.listPermissionCodesByRoleId(ROLE)).thenReturn(List.of(codes));
	}

	static UserDeletable.Target target(Long id, Long loginUserId) {
		return new UserDeletable.Target() {
			@Override
			public Long getId() {
				return id;
			}

			@Override
			public Long getLoginUserId() {
				return loginUserId;
			}
		};
	}
}

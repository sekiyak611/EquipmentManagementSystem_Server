package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.custom.RoleUserCount;

/**
 * PermissionManagerRemainsCheck（「権限を管理する」を持つ人が残るか。H-04 の400）の中身のテスト。
 * DB は使わず、Criteria を偽物にする。権限 1・3 が PERMISSION_MANAGE を持つ、という形で確かめる。
 */
@DisplayName("PermissionManagerRemainsCheck（権限を管理できる人が残るか）")
class PermissionManagerRemainsCheckTest {

	static final String MANAGE = "PERMISSION_MANAGE";

	RolePermissionCriteria rolePermissionCriteria = mock(RolePermissionCriteria.class);

	UserCriteria userCriteria = mock(UserCriteria.class);

	PermissionManagerRemainsCheck check = new PermissionManagerRemainsCheck(rolePermissionCriteria,
			new PermissionManagerCounter(rolePermissionCriteria, userCriteria));

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

	@Test
	@DisplayName("変えたあとも「権限を管理する」がある：読まずに、守れている")
	void keepsPermission() {
		assertThat(check.isValid(target(1L, PermissionCode.PERMISSION_MANAGE, PermissionCode.LOAN_SELF), context))
				.isTrue();
		verifyNoInteractions(rolePermissionCriteria, userCriteria);
	}

	@Test
	@DisplayName("変える権限が、今「権限を管理する」を持っていない：この保存では減らないので、守れている")
	void roleDoesNotHaveItNow() {
		when(rolePermissionCriteria.listPermissionCodesByRoleId(2L)).thenReturn(List.of("LOAN_SELF"));
		assertThat(check.isValid(target(2L, PermissionCode.LOAN_SELF), context)).isTrue();
		verifyNoInteractions(userCriteria);
	}

	@Test
	@DisplayName("外すが、ほかの「権限を管理する」の権限に人がいる：守れている")
	void anotherManagerRemains() {
		holders(1L, 3L);
		users(count(1L, 1L), count(3L, 1L));
		assertThat(check.isValid(target(1L, PermissionCode.LOAN_SELF), context)).isTrue();
	}

	@Test
	@DisplayName("ほかの「権限を管理する」の権限が2つあり、人がいるのは片方だけ：どちらでも守れている")
	void oneOfOtherRolesHasUser() {
		holders(1L, 3L, 4L);
		users(count(1L, 1L), count(3L, 1L));
		assertThat(check.isValid(target(1L, PermissionCode.LOAN_SELF), context)).isTrue();
		users(count(1L, 1L), count(4L, 1L));
		assertThat(check.isValid(target(1L, PermissionCode.LOAN_SELF), context)).isTrue();
	}

	@Test
	@DisplayName("外すと、ほかの「権限を管理する」の権限に人がいない：守れていない")
	void otherRoleHasNoUser() {
		holders(1L, 3L);
		users(count(1L, 2L), count(2L, 5L));
		assertThat(check.isValid(target(1L, PermissionCode.LOAN_SELF), context)).isFalse();
	}

	@Test
	@DisplayName("「権限を管理する」を持つのが、変える権限だけ：ほかの権限に人がいても守れていない")
	void onlyThisRole() {
		holders(1L);
		users(count(1L, 1L), count(2L, 5L));
		assertThat(check.isValid(target(1L, PermissionCode.LOAN_SELF), context)).isFalse();
	}

	@Test
	@DisplayName("対象・ID・権限項目が null：読まずに、守れている扱い（ほかのチェックが扱う）")
	void nullTarget() {
		assertThat(check.isValid(null, context)).isTrue();
		assertThat(check.isValid(target(null, PermissionCode.LOAN_SELF), context)).isTrue();
		assertThat(check.isValid(target(1L, (PermissionCode[]) null), context)).isTrue();
		verifyNoInteractions(rolePermissionCriteria, userCriteria);
	}

	@Test
	@DisplayName("文のコード E00074 は、errormessage.properties で、メッセージ一覧の文になる")
	void message() throws IOException {
		Properties messages = new Properties();
		try (Reader reader = new InputStreamReader(
				getClass().getResourceAsStream("/errormessage.properties"), StandardCharsets.UTF_8)) {
			messages.load(reader);
		}
		assertThat(messages.getProperty(PermissionManagerRemains.MESSAGE)).isEqualTo("権限を管理できる人がいなくなるため保存できません");
	}

	void holders(Long... roleIds) {
		when(rolePermissionCriteria.listPermissionCodesByRoleId(1L)).thenReturn(List.of(MANAGE, "LOAN_SELF"));
		when(rolePermissionCriteria.listRoleIdsByPermissionCode(MANAGE)).thenReturn(List.of(roleIds));
	}

	void users(RoleUserCount... counts) {
		when(userCriteria.countGroupByRoleId()).thenReturn(List.of(counts));
	}

	static RoleUserCount count(long roleId, long userCount) {
		RoleUserCount count = new RoleUserCount();
		count.setRoleId(roleId);
		count.setUserCount(userCount);
		return count;
	}

	static PermissionManagerRemains.Target target(Long id, PermissionCode... codes) {
		return new PermissionManagerRemains.Target() {
			@Override
			public Long getId() {
				return id;
			}

			@Override
			public List<PermissionCode> getPermissionCodes() {
				return codes == null ? null : Arrays.asList(codes);
			}
		};
	}
}

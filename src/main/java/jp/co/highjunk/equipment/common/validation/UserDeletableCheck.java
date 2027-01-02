package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * {@link UserDeletable} の中身。読むだけ（CLAUDE.md 5章）。
 * 当たった決まりの文のコードに差し替えて返す（{@link NewPasswordFormatCheck} と同じ、文を差し替える作り）。
 */
@RequiredArgsConstructor
public class UserDeletableCheck implements ConstraintValidator<UserDeletable, UserDeletable.Target> {

	private final LoanCriteria loanCriteria;

	private final UserCriteria userCriteria;

	private final RolePermissionCriteria rolePermissionCriteria;

	private final PermissionManagerCounter permissionManagerCounter;

	@Override
	public boolean isValid(UserDeletable.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getId() == null) {
			return true;
		}
		String code = violation(target);
		if (code == null) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(code).addConstraintViolation();
		return false;
	}

	/** 最初に当たった決まりの文のコード。削除できれば null。 */
	private String violation(UserDeletable.Target target) {
		if (target.getId().equals(target.getLoginUserId())) {
			return UserDeletable.SELF;
		}
		if (!loanCriteria.listLentByUserId(target.getId()).isEmpty()) {
			return UserDeletable.HAS_LOAN;
		}
		return leavesNoManager(target.getId()) ? UserDeletable.NO_MANAGER : null;
	}

	/** この人を削除すると、「権限を管理する」を持つ人がいなくなるか。 */
	private boolean leavesNoManager(long userId) {
		User user = userCriteria.findById(userId);
		// いないユーザは @UserExists が扱う
		if (user == null || !rolePermissionCriteria.listPermissionCodesByRoleId(user.getRoleId())
				.contains(PermissionCode.PERMISSION_MANAGE.name())) {
			return false;
		}
		// 持っている人の合計が2人以上なら残る（1人は、削除する本人）
		long managers = permissionManagerCounter.countByRole().values().stream().mapToLong(Long::longValue).sum();
		return managers < 2;
	}
}

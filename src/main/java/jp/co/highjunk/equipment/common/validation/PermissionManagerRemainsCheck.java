package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link PermissionManagerRemains} の中身。読むだけ（CLAUDE.md 5章）。
 * ユーザの数は、削除されていない全員（ロック中・パスワードをまだ決めていない人も）で数える。
 */
@RequiredArgsConstructor
public class PermissionManagerRemainsCheck
		implements ConstraintValidator<PermissionManagerRemains, PermissionManagerRemains.Target> {

	private final RolePermissionCriteria rolePermissionCriteria;

	private final PermissionManagerCounter permissionManagerCounter;

	@Override
	public boolean isValid(PermissionManagerRemains.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getId() == null || target.getPermissionCodes() == null
				|| target.getPermissionCodes().contains(PermissionCode.PERMISSION_MANAGE)) {
			return true;
		}
		String manage = PermissionCode.PERMISSION_MANAGE.name();
		// 今その権限が持っていなければ、この保存では減らない
		if (!rolePermissionCriteria.listPermissionCodesByRoleId(target.getId()).contains(manage)) {
			return true;
		}
		// ほかの「権限を管理する」の権限に、人がいれば残る
		return permissionManagerCounter.countByRole().keySet().stream()
				.anyMatch(roleId -> !roleId.equals(target.getId()));
	}
}

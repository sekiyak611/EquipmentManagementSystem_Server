package jp.co.highjunk.equipment.common.validation;

import java.util.List;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link PermissionManagerRemains} の中身。読むだけ（CLAUDE.md 5章）。
 * ユーザの数は、削除されていない全員（ロック中・パスワードをまだ決めていない人も）で数える。
 */
@RequiredArgsConstructor
public class PermissionManagerRemainsCheck
		implements ConstraintValidator<PermissionManagerRemains, PermissionManagerRemains.Target> {

	private final RolePermissionCriteria rolePermissionCriteria;

	private final UserCriteria userCriteria;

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
		List<Long> otherRoleIds = rolePermissionCriteria.listRoleIdsByPermissionCode(manage).stream()
				.filter(roleId -> !roleId.equals(target.getId()))
				.toList();
		// countGroupByRoleId には、人のいる権限だけが出る
		return userCriteria.countGroupByRoleId().stream()
				.anyMatch(count -> otherRoleIds.contains(count.getRoleId()));
	}
}

package jp.co.highjunk.equipment.common.security;

import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.HomePage;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.PermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.entity.Permission;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * ユーザの行から、ログインしている人の情報と権限項目（LoginUserInfo）を作る（詳細設計 common.md 3.10）。
 * A-01（ログインできた人を返す）と A-03（ログインしている人を返す）の2つの API で使うので、common に置く（CLAUDE.md 4.1。2026-11-15 に決めた）。
 * 読むだけ。JOIN を使わず、テーブルごとに読む（CLAUDE.md 5章）。
 */
@Component
@RequiredArgsConstructor
public class LoginUserInfoAssembler {

	private final RoleCriteria roleCriteria;

	private final RolePermissionCriteria rolePermissionCriteria;

	private final PermissionCriteria permissionCriteria;

	public LoginUserInfo assemble(User user) {
		List<String> permissions = permissionCodes(user.getRoleId());
		HomePage homePage = permissions.contains(PermissionCode.EQUIPMENT_VIEW.name())
				? HomePage.EQUIPMENT_LIST
				: HomePage.MY_EQUIPMENT;
		Role role = roleCriteria.findByIdIncludingDeleted(user.getRoleId());
		return new LoginUserInfo(user.getId(), user.getName(), user.getEmail(), role == null ? null : role.getName(),
				permissions, homePage);
	}

	/** 権限に含まれる権限項目のコードを、権限項目の並び順（sort_order）で返す。 */
	private List<String> permissionCodes(long roleId) {
		List<String> codes = rolePermissionCriteria.listPermissionCodesByRoleId(roleId);
		if (codes.isEmpty()) {
			return List.of();
		}
		return permissionCriteria.listByCodesOrdered(codes).stream().map(Permission::getCode).toList();
	}
}

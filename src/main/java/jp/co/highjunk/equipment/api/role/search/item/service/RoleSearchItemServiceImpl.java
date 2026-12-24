package jp.co.highjunk.equipment.api.role.search.item.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.role.search.item.model.RoleSearchItemRestOutDto;
import jp.co.highjunk.equipment.dao.criteria.PermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Permission;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.RolePermission;
import jp.co.highjunk.equipment.dao.entity.custom.RoleUserCount;
import lombok.RequiredArgsConstructor;

/**
 * H-01 権限の一覧の業務の処理の中身（詳細設計 role/H-01_権限一覧.md の4章）。
 * テーブルごとに読み、ここでつなぐ（JOIN を使わない。CLAUDE.md 5章）。権限ごとに SQL を出さない（N+1 を防ぐ）。
 * 読むだけだが、4つの読み込みを同じ時点の内容にそろえるため、読み取り専用の {@code @Transactional} を付ける（H-01 の8章）。
 */
@Service
@RequiredArgsConstructor
public class RoleSearchItemServiceImpl implements RoleSearchItemService {

	private final RoleCriteria roleCriteria;

	private final RolePermissionCriteria rolePermissionCriteria;

	private final PermissionCriteria permissionCriteria;

	private final UserCriteria userCriteria;

	@Override
	@Transactional(readOnly = true)
	public List<RoleSearchItemRestOutDto> search() {
		List<Role> roles = roleCriteria.listAllOrdered();
		if (roles.isEmpty()) {
			return List.of();
		}

		List<Long> roleIds = roles.stream().map(Role::getId).toList();
		Map<Long, Set<String>> codesByRoleId = rolePermissionCriteria.listByRoleIds(roleIds).stream()
				.collect(Collectors.groupingBy(RolePermission::getRoleId,
						Collectors.mapping(RolePermission::getPermissionCode, Collectors.toSet())));
		// 権限項目の並び順（sort_order）で全件読み、権限ごとに、持っているものだけを選ぶ（H-01 の5章 No.2）
		List<Permission> permissions = permissionCriteria.listAllOrdered();
		Map<Long, Long> userCounts = userCriteria.countGroupByRoleId().stream()
				.collect(Collectors.toMap(RoleUserCount::getRoleId, RoleUserCount::getUserCount));

		return roles.stream()
				.map(role -> {
					Set<String> codes = codesByRoleId.getOrDefault(role.getId(), Set.of());
					List<RoleSearchItemRestOutDto.PermissionItem> items = permissions.stream()
							.filter(permission -> codes.contains(permission.getCode()))
							.map(permission -> new RoleSearchItemRestOutDto.PermissionItem(permission.getCode(),
									permission.getName()))
							.toList();
					return new RoleSearchItemRestOutDto(role.getId(), role.getName(), items,
							userCounts.getOrDefault(role.getId(), 0L));
				})
				.toList();
	}
}

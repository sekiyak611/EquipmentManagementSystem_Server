package jp.co.highjunk.equipment.dao.criteria;

import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.RolePermission;
import jp.co.highjunk.equipment.dao.entity.RolePermissionExample;
import jp.co.highjunk.equipment.dao.mapper.RolePermissionMapper;
import lombok.RequiredArgsConstructor;

/**
 * role_permissions（権限が持つ権限項目）の DB の読み書き（詳細設計 criteria.md 4.6、common.md 3.22）。
 * deleted_at がない表。@Transactional は付けない。
 */
@Component
@RequiredArgsConstructor
public class RolePermissionCriteria {

	private final RolePermissionMapper rolePermissionMapper;

	/** その権限（role）が持つ、権限項目のコード。 */
	public List<String> listPermissionCodesByRoleId(long roleId) {
		RolePermissionExample example = new RolePermissionExample();
		example.createCriteria().andRoleIdEqualTo(roleId);
		return rolePermissionMapper.selectByExample(example).stream().map(RolePermission::getPermissionCode).toList();
	}
}

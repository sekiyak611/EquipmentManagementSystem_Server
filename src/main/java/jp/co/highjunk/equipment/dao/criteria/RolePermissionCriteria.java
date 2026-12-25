package jp.co.highjunk.equipment.dao.criteria;

import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.RolePermission;
import jp.co.highjunk.equipment.dao.entity.RolePermissionExample;
import jp.co.highjunk.equipment.dao.mapper.custom.RolePermissionCustomMapper;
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

	private final RolePermissionCustomMapper rolePermissionCustomMapper;

	/** その権限（role）が持つ、権限項目のコード。 */
	public List<String> listPermissionCodesByRoleId(long roleId) {
		RolePermissionExample example = new RolePermissionExample();
		example.createCriteria().andRoleIdEqualTo(roleId);
		return rolePermissionMapper.selectByExample(example).stream().map(RolePermission::getPermissionCode).toList();
	}

	/** その権限項目を持つ、権限のID。 */
	public List<Long> listRoleIdsByPermissionCode(String code) {
		RolePermissionExample example = new RolePermissionExample();
		example.createCriteria().andPermissionCodeEqualTo(code);
		return rolePermissionMapper.selectByExample(example).stream().map(RolePermission::getRoleId).toList();
	}

	/** ID の一覧の権限が持つ権限項目を、まとめて読む（H-01）。roleIds が空なら、SQL を出さず空を返す。 */
	public List<RolePermission> listByRoleIds(Collection<Long> roleIds) {
		if (roleIds.isEmpty()) {
			return List.of();
		}
		RolePermissionExample example = new RolePermissionExample();
		example.createCriteria().andRoleIdIn(List.copyOf(roleIds));
		return rolePermissionMapper.selectByExample(example);
	}

	/**
	 * 権限と権限項目の対応を、まとめて足す（H-03）。1行ずつ SQL を出さない。rows が空なら、SQL を出さず 0。
	 *
	 * @return 足した件数
	 */
	public int insertAll(List<RolePermission> rows) {
		if (rows.isEmpty()) {
			return 0;
		}
		return rolePermissionCustomMapper.insertList(rows);
	}

	/**
	 * その権限の、指定した権限項目の対応を消す（H-04。主キーを指定して消す）。codes が空なら、SQL を出さず 0。
	 *
	 * @return 消した件数
	 */
	public int deleteByRoleIdAndCodes(long roleId, Collection<String> codes) {
		if (codes.isEmpty()) {
			return 0;
		}
		RolePermissionExample example = new RolePermissionExample();
		example.createCriteria().andRoleIdEqualTo(roleId).andPermissionCodeIn(List.copyOf(codes));
		return rolePermissionMapper.deleteByExample(example);
	}
}

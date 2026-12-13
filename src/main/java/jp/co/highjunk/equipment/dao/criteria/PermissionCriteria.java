package jp.co.highjunk.equipment.dao.criteria;

import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.Permission;
import jp.co.highjunk.equipment.dao.entity.PermissionExample;
import jp.co.highjunk.equipment.dao.mapper.PermissionMapper;
import lombok.RequiredArgsConstructor;

/**
 * permissions（権限項目）の DB の読み書き（詳細設計 criteria.md 4.6、common.md 3.22）。
 * deleted_at がない表。@Transactional は付けない。
 */
@Component
@RequiredArgsConstructor
public class PermissionCriteria {

	/** 権限項目の並び順（sort_order）。 */
	private static final String ORDER_BY = "`sort_order`";

	private final PermissionMapper permissionMapper;

	/** コードで、権限項目をまとめて、並び順（sort_order）で読む。codes が空なら、SQL を出さず空を返す。 */
	public List<Permission> listByCodesOrdered(Collection<String> codes) {
		if (codes.isEmpty()) {
			return List.of();
		}
		PermissionExample example = new PermissionExample();
		example.createCriteria().andCodeIn(List.copyOf(codes));
		example.setOrderByClause(ORDER_BY);
		return permissionMapper.selectByExample(example);
	}

	/** 権限項目を全件（18件）、並び順（sort_order）で読む。条件はない（permissions に deleted_at はない）。 */
	public List<Permission> listAllOrdered() {
		PermissionExample example = new PermissionExample();
		example.setOrderByClause(ORDER_BY);
		return permissionMapper.selectByExample(example);
	}
}

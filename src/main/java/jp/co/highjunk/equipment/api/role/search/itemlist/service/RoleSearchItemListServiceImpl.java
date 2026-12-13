package jp.co.highjunk.equipment.api.role.search.itemlist.service;

import java.util.List;

import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.role.search.itemlist.model.RoleSearchItemListRestOutDto;
import jp.co.highjunk.equipment.dao.criteria.PermissionCriteria;
import lombok.RequiredArgsConstructor;

/**
 * H-06 権限項目の一覧の業務の処理の中身（詳細設計 role/H-06_権限項目の一覧.md の4章）。
 * SELECT が1回だけで、ServiceInDto のチェックもないので、@Transactional は付けない（12章 No.3）。
 */
@Service
@RequiredArgsConstructor
public class RoleSearchItemListServiceImpl implements RoleSearchItemListService {

	private final PermissionCriteria permissionCriteria;

	@Override
	public List<RoleSearchItemListRestOutDto> searchList() {
		return permissionCriteria.listAllOrdered().stream()
				.map(permission -> new RoleSearchItemListRestOutDto(permission.getCode(), permission.getName(),
						permission.getGroupName()))
				.toList();
	}
}

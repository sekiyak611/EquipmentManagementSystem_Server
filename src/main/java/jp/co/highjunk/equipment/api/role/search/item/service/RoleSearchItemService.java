package jp.co.highjunk.equipment.api.role.search.item.service;

import java.util.List;

import jp.co.highjunk.equipment.api.role.search.item.model.RoleSearchItemRestOutDto;

/**
 * H-01 権限の一覧の業務の処理。
 */
public interface RoleSearchItemService {

	/** 削除されていない権限を、ID の順に、含む権限項目と割り当てている人数を付けて返す。 */
	List<RoleSearchItemRestOutDto> search();
}

package jp.co.highjunk.equipment.api.role.search.itemlist.service;

import java.util.List;

import jp.co.highjunk.equipment.api.role.search.itemlist.model.RoleSearchItemListRestOutDto;

/**
 * H-06 権限項目の一覧の業務の処理（中身は RoleSearchItemListServiceImpl。詳細設計 role/H-06_権限項目の一覧.md）。
 */
public interface RoleSearchItemListService {

	/**
	 * 権限項目を全件（18件）、並び順（permissions.sort_order）で返す。ページ分けはしない（H-06 の12章 No.2・6）。
	 */
	List<RoleSearchItemListRestOutDto> searchList();
}

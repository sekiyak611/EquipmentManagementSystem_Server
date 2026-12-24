package jp.co.highjunk.equipment.api.role.entry.item.service;

import jp.co.highjunk.equipment.api.role.entry.item.model.RoleEntryItemRestOutDto;

/**
 * H-03 権限を作るの業務の処理（中身は RoleEntryItemServiceImpl。詳細設計 role/H-03_権限を作る.md）。
 */
public interface RoleEntryItemService {

	/**
	 * 権限と、その権限項目を足し、作った権限を返す（H-01 の1件と同じ形）。
	 *
	 * @throws jp.co.highjunk.equipment.common.error.FieldErrorException 名前が、ほかの権限と重なるとき（400）
	 */
	RoleEntryItemRestOutDto entry(RoleEntryItemServiceInDto serviceInDto);
}

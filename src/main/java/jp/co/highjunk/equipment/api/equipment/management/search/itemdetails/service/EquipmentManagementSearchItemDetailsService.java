package jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.service;

import jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.model.EquipmentManagementSearchItemDetailsRestOutDto;

/**
 * C-02 備品1件と貸出履歴を返すの業務の処理（中身は EquipmentManagementSearchItemDetailsServiceImpl。
 * 詳細設計 equipment/management/C-02_備品1件を返す.md）。
 */
public interface EquipmentManagementSearchItemDetailsService {

	/**
	 * 削除されていない備品1件と、その備品の貸出履歴（取り消されていないもの。貸出日の新しい順に最大5件）を返す。
	 * 備品がない・削除済みなら、404（NotFoundException）。
	 */
	EquipmentManagementSearchItemDetailsRestOutDto searchDetails(EquipmentManagementSearchItemDetailsServiceInDto serviceInDto);
}

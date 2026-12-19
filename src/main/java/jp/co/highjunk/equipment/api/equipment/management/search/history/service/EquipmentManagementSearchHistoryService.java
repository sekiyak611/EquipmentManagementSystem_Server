package jp.co.highjunk.equipment.api.equipment.management.search.history.service;

import jp.co.highjunk.equipment.api.equipment.management.search.history.model.EquipmentManagementSearchHistoryRestOutDto;

/**
 * D-01 貸出履歴を探すの業務の処理（詳細設計 equipment/management/D-01_貸出履歴を探す.md）。
 */
public interface EquipmentManagementSearchHistoryService {

	/**
	 * 取り消されていない貸出履歴を、条件で絞り込んで、貸出日の新しい順に、50件ずつ返す。
	 * 条件に合うものがなければ、items は空（誤りにしない）。
	 */
	EquipmentManagementSearchHistoryRestOutDto search(EquipmentManagementSearchHistoryServiceInDto serviceInDto);
}

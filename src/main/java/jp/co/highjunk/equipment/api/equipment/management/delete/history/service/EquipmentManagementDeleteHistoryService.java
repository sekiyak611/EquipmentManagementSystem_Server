package jp.co.highjunk.equipment.api.equipment.management.delete.history.service;

import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * D-03 貸出履歴を取り消すの業務の処理（中身は EquipmentManagementDeleteHistoryServiceImpl。詳細設計 equipment/management/D-03_貸出履歴を取り消す.md）。
 */
public interface EquipmentManagementDeleteHistoryService {

	/**
	 * 貸出履歴を取り消す（論理削除）。備品の行は書き換えない（最終確認日・version はそのまま）。
	 *
	 * @throws NotFoundException 貸出履歴がない・すでに取り消されているとき（404）
	 */
	void delete(EquipmentManagementDeleteHistoryServiceInDto serviceInDto);
}

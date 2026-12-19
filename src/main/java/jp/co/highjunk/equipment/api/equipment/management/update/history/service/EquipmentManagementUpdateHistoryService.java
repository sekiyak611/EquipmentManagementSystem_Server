package jp.co.highjunk.equipment.api.equipment.management.update.history.service;

import jp.co.highjunk.equipment.api.equipment.management.update.history.model.EquipmentManagementUpdateHistoryRestOutDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * D-02 貸出履歴を直すの業務の処理（中身は EquipmentManagementUpdateHistoryServiceImpl。詳細設計 equipment/management/D-02_貸出履歴を直す.md）。
 */
public interface EquipmentManagementUpdateHistoryService {

	/**
	 * 貸出履歴の、借用者・貸出日・返却予定日・返却日・メモを直す（備品は変えない。備品の行も書き換えない）。
	 *
	 * @throws NotFoundException     貸出履歴がない・取り消されているとき（404）
	 * @throws ConflictException     ほかの人が先に保存していたとき（409）
	 * @throws FieldErrorException   借用者・貸出日・返却予定日・返却日の誤り（400）
	 * @throws BusinessRuleException 同じ備品のほかの履歴と、期間が重なるとき（400）
	 */
	EquipmentManagementUpdateHistoryRestOutDto update(EquipmentManagementUpdateHistoryServiceInDto serviceInDto);
}

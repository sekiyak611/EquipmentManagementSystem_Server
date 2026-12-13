package jp.co.highjunk.equipment.api.equipment.mine.entry.item.service;

import jp.co.highjunk.equipment.api.equipment.mine.entry.item.model.EquipmentMineEntryItemRestOutDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * B-02 備品を借りるの業務の処理（中身は EquipmentMineEntryItemServiceImpl。詳細設計 equipment/mine/B-02_備品を借りる.md）。
 */
public interface EquipmentMineEntryItemService {

	/**
	 * ログインしている人が、備品を借りる。作った貸出履歴を、B-01 の items の1件と同じ形で返す。
	 *
	 * @throws BusinessRuleException 備品が管理中でない・削除された・ない（400）
	 * @throws ConflictException     すでに貸し出されている（409）
	 * @throws FieldErrorException   返却予定日が今日より前（400）
	 */
	EquipmentMineEntryItemRestOutDto entry(EquipmentMineEntryItemServiceInDto serviceInDto);
}

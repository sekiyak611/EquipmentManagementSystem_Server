package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service;

import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.model.EquipmentManagementEntryItemForManagerRestOutDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * C-07 総務が、ほかの人の貸出を登録するの業務の処理（中身は EquipmentManagementEntryItemForManagerServiceImpl。
 * 詳細設計 equipment/management/C-07_総務の貸出登録.md）。
 */
public interface EquipmentManagementEntryItemForManagerService {

	/**
	 * 総務が、指定した人の貸出を登録する。作った貸出履歴の1件を返す。
	 *
	 * @throws NotFoundException     備品がない・削除された（404）
	 * @throws BusinessRuleException 備品が管理中でない（400）
	 * @throws ConflictException     すでに貸し出されている（409）
	 * @throws FieldErrorException   借用者・貸出日・返却予定日の誤り（400）
	 */
	EquipmentManagementEntryItemForManagerRestOutDto entry(
			EquipmentManagementEntryItemForManagerServiceInDto serviceInDto);
}

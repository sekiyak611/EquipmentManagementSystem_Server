package jp.co.highjunk.equipment.api.equipment.management.delete.item.service;

import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.error.WarningException;

/**
 * C-05 備品を削除するの業務の処理（中身は EquipmentManagementDeleteItemServiceImpl。詳細設計 equipment/management/C-05_備品を削除する.md）。
 */
public interface EquipmentManagementDeleteItemService {

	/**
	 * 備品を論理削除する。
	 *
	 * @throws NotFoundException     備品がない・削除済みのとき（404）
	 * @throws BusinessRuleException 貸出中のとき（400）
	 * @throws WarningException      管理状態が「廃棄」「不明」で、警告を見ていないとき（削除しない。200 と警告の形で返す）
	 */
	void delete(EquipmentManagementDeleteItemServiceInDto serviceInDto);
}

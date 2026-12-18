package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service;

import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.model.EquipmentManagementUpdateItemForManagerRestOutDto;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * C-08 総務が、返却を登録するの業務の処理（中身は EquipmentManagementUpdateItemForManagerServiceImpl。
 * 詳細設計 equipment/management/C-08_総務の返却登録.md）。
 */
public interface EquipmentManagementUpdateItemForManagerService {

	/**
	 * 総務が、備品の今の貸出の返却を登録する。返却を登録した貸出履歴の1件を返す。
	 *
	 * @throws NotFoundException   備品がない・削除された（404）
	 * @throws ConflictException   貸出中でない（すでに返却された・取り消された。409）
	 * @throws FieldErrorException 返却日の誤り（400）
	 */
	EquipmentManagementUpdateItemForManagerRestOutDto returnItem(
			EquipmentManagementUpdateItemForManagerServiceInDto serviceInDto);
}

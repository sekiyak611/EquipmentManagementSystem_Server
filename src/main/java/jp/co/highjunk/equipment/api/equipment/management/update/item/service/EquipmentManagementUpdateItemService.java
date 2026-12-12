package jp.co.highjunk.equipment.api.equipment.management.update.item.service;

import jp.co.highjunk.equipment.api.equipment.management.update.item.model.EquipmentManagementUpdateItemRestOutDto;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * C-04 備品を変えるの業務の処理（中身は EquipmentManagementUpdateItemServiceImpl。詳細設計 equipment/management/C-04_備品を変える.md）。
 */
public interface EquipmentManagementUpdateItemService {

	/**
	 * 備品を変え、変えたあとの備品を C-01 の1件と同じ形で返す。
	 *
	 * @throws NotFoundException   備品がない・削除済みのとき（404）
	 * @throws ConflictException   ほかの人が先に保存していたとき（409）
	 * @throws FieldErrorException 種別がない・貸出中の備品を廃棄にする（ServiceInDto）、日付の決まりに合わない（Validator）とき（400）
	 */
	EquipmentManagementUpdateItemRestOutDto update(EquipmentManagementUpdateItemServiceInDto serviceInDto);
}

package jp.co.highjunk.equipment.api.role.update.item.service;

import jp.co.highjunk.equipment.api.role.update.item.model.RoleUpdateItemRestOutDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * H-04 権限を変えるの業務の処理（中身は RoleUpdateItemServiceImpl。詳細設計 role/H-04_権限を変える.md）。
 */
public interface RoleUpdateItemService {

	/**
	 * 権限の名前と権限項目を変え、変えた権限を返す（H-02 と同じ形）。
	 *
	 * @throws NotFoundException     権限がない・削除済みのとき（404）
	 * @throws ConflictException     ほかの人が先に保存していたとき（409）
	 * @throws BusinessRuleException 「権限を管理する」を持つ人が0人になるとき（400）
	 * @throws FieldErrorException   名前が、ほかの権限と重なるとき（400）
	 */
	RoleUpdateItemRestOutDto update(RoleUpdateItemServiceInDto serviceInDto);
}

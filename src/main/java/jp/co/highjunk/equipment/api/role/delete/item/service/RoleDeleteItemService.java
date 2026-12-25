package jp.co.highjunk.equipment.api.role.delete.item.service;

import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * H-05 権限を消すの業務の処理（中身は RoleDeleteItemServiceImpl。詳細設計 role/H-05_権限を消す.md）。
 */
public interface RoleDeleteItemService {

	/**
	 * 権限を論理削除する。
	 *
	 * @throws NotFoundException     権限がない・削除済みのとき（404）
	 * @throws BusinessRuleException 一般社員の権限か、使っている人がいるとき（400）
	 */
	void delete(RoleDeleteItemServiceInDto serviceInDto);
}

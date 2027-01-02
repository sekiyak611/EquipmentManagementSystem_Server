package jp.co.highjunk.equipment.api.user.delete.item.service;

import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.NotFoundException;

/**
 * G-05 ユーザを削除するの業務の処理（中身は UserDeleteItemServiceImpl。詳細設計 user/G-05_ユーザを削除する.md）。
 */
public interface UserDeleteItemService {

	/**
	 * ユーザを論理削除し、その人の「ログインしたまま」の行を消す。
	 *
	 * @throws NotFoundException     ユーザがない・削除済みのとき（404）
	 * @throws BusinessRuleException 自分自身か、借りている備品があるか、権限を管理できる人がいなくなるとき（400）
	 */
	void delete(UserDeleteItemServiceInDto serviceInDto);
}

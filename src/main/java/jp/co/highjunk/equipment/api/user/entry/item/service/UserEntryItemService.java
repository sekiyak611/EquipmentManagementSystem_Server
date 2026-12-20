package jp.co.highjunk.equipment.api.user.entry.item.service;

import jp.co.highjunk.equipment.api.user.entry.item.model.UserEntryItemRestOutDto;

/**
 * G-03 ユーザを登録するの業務の処理（中身は UserEntryItemServiceImpl。詳細設計 user/G-03_ユーザを登録する.md）。
 */
public interface UserEntryItemService {

	/**
	 * ユーザを登録し、パスワード設定用のリンクをDMで送る。DMを送れなくても、登録は取り消さない（dmSent を false にして返す）。
	 *
	 * @throws jp.co.highjunk.equipment.common.error.FieldErrorException ユーザID・メールアドレスが重なる、権限がない（ServiceInDto）、
	 *         権限を選ぶ人が roleId を入れていない（Validator）とき（400）
	 */
	UserEntryItemRestOutDto entry(UserEntryItemServiceInDto serviceInDto);
}

package jp.co.highjunk.equipment.api.user.update.itempassword.service;

import jp.co.highjunk.equipment.api.user.update.itempassword.model.UserUpdateItemPasswordRestOutDto;

/**
 * G-06 パスワード設定用のリンクを送り直すの業務の処理（中身は UserUpdateItemPasswordServiceImpl。
 * 詳細設計 user/G-06_パスワード設定用のリンクを送り直す.md）。
 */
public interface UserUpdateItemPasswordService {

	/**
	 * パスワード設定用のリンクを作り直して、本人に DM で送る。前のリンクは無効になる。
	 * DM を送れなくても、作ったリンクは取り消さない（dmSent を false にして返す）。
	 *
	 * @throws jp.co.highjunk.equipment.common.error.NotFoundException ユーザがいない・削除されているとき（404）
	 */
	UserUpdateItemPasswordRestOutDto update(UserUpdateItemPasswordServiceInDto serviceInDto);
}

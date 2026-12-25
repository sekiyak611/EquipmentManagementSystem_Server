package jp.co.highjunk.equipment.api.user.update.itempassword.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import jp.co.highjunk.equipment.common.validation.UserExists;
import lombok.Getter;

/**
 * G-06 で Service に渡す値と、DB との整合性のチェック（詳細設計の2.5・6章）。
 * Controller が、パスのユーザのID とログインしている人から作る。loginUserId は、ログに残すだけ。警告は使わないので false。
 */
@Getter
public class UserUpdateItemPasswordServiceInDto extends BaseServiceInDto {

	/** ユーザの ID（パスの値。users.id）。いない・削除済みなら 404 */
	@UserExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long id;

	public UserUpdateItemPasswordServiceInDto(Long id, long loginUserId) {
		super(loginUserId, false);
		this.id = id;
	}
}

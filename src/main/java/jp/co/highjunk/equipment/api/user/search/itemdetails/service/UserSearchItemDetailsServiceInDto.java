package jp.co.highjunk.equipment.api.user.search.itemdetails.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import jp.co.highjunk.equipment.common.validation.UserExists;
import lombok.Getter;

/**
 * G-02 で Service に渡す値と、DB との整合性のチェック（詳細設計 user/G-02_ユーザ1人を返す.md の2.5・6章）。
 * Controller が、パスのユーザのID から作る（CLAUDE.md 5章）。読むだけなので、ログインしている人の ID は処理では使わない
 * （親の BaseServiceInDto の決まりで渡すだけ。警告は使わないので false）。
 */
@Getter
public class UserSearchItemDetailsServiceInDto extends BaseServiceInDto {

	/** ユーザの ID（パスの値。users.id）。いない・削除済みなら 404 */
	@UserExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long id;

	public UserSearchItemDetailsServiceInDto(Long id, long loginUserId) {
		super(loginUserId, false);
		this.id = id;
	}
}

package jp.co.highjunk.equipment.api.user.delete.item.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import jp.co.highjunk.equipment.common.validation.UserDeletable;
import jp.co.highjunk.equipment.common.validation.UserExists;
import lombok.Getter;

/**
 * G-05 で Service に渡す値と、DB との整合性のチェック（詳細設計 user/G-05_ユーザを削除する.md の2.5・6章）。
 * Controller が、パスのユーザのIDとログインしている人のユーザIDから作る（CLAUDE.md 5章）。
 * 確かめる順番：ユーザがいる（404）→ 自分自身でない → 借りている備品がない → 権限を管理できる人が残る（400）。
 */
@Getter
@UserDeletable(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.BusinessRule.class)
public class UserDeleteItemServiceInDto extends BaseServiceInDto implements UserDeletable.Target {

	/** 削除するユーザのID（パスの値） */
	@UserExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long id;

	public UserDeleteItemServiceInDto(long id, long loginUserId) {
		super(loginUserId, false);
		this.id = id;
	}
}

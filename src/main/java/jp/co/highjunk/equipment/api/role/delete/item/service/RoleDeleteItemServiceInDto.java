package jp.co.highjunk.equipment.api.role.delete.item.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.RoleExists;
import jp.co.highjunk.equipment.common.validation.RoleNotDefault;
import jp.co.highjunk.equipment.common.validation.RoleNotInUse;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.Getter;

/**
 * H-05 で Service に渡す値と、DB との整合性のチェック（詳細設計 role/H-05_権限を消す.md の2.5・6章）。
 * Controller が、パスの権限のIDとログインしている人のユーザIDから作る（CLAUDE.md 5章）。
 * 確かめる順番：権限がある（404）→ 一般社員の権限でない（400）→ 使っている人がいない（400）。
 */
@Getter
public class RoleDeleteItemServiceInDto extends BaseServiceInDto {

	/** 権限のID（パスの値） */
	@RoleExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	@RoleNotDefault(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.BusinessRule.class)
	@RoleNotInUse(payload = ServiceErrorType.BusinessRule.class)
	private final Long id;

	public RoleDeleteItemServiceInDto(long id, long loginUserId) {
		super(loginUserId, false);
		this.id = id;
	}
}

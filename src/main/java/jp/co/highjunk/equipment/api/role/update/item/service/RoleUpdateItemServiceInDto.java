package jp.co.highjunk.equipment.api.role.update.item.service;

import java.util.List;

import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.PermissionManagerRemains;
import jp.co.highjunk.equipment.common.validation.RoleExists;
import jp.co.highjunk.equipment.common.validation.RoleNameNotDuplicated;
import jp.co.highjunk.equipment.common.validation.RoleVersionMatches;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.Getter;

/**
 * H-04 で Service に渡す値と、DB との整合性のチェック（詳細設計 role/H-04_権限を変える.md の2.5・6章）。
 * Controller が、パスの権限のID・RestInDto・ログインしている人のユーザIDから作る（CLAUDE.md 5章）。
 * 確かめる順番：権限がある（404）→ version が同じ（409）→ 権限を管理できる人が残る・名前が重ならない（400）。
 */
@Getter
@RoleVersionMatches(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.Conflict.class)
@PermissionManagerRemains(payload = ServiceErrorType.BusinessRule.class)
@RoleNameNotDuplicated
public class RoleUpdateItemServiceInDto extends BaseServiceInDto implements RoleVersionMatches.Target,
		PermissionManagerRemains.Target, RoleNameNotDuplicated.Target {

	/** 権限のID（パスの値） */
	@RoleExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long id;

	/** 名前（前後の空白を取り除いたもの） */
	private final String name;

	/** 変えたあとの権限項目（重なりなし） */
	private final List<PermissionCode> permissionCodes;

	/** 画面を開いたときに受け取った version */
	private final Integer version;

	public RoleUpdateItemServiceInDto(long id, String name, List<PermissionCode> permissionCodes, Integer version,
			long loginUserId) {
		super(loginUserId, false);
		this.id = id;
		this.name = name;
		this.permissionCodes = permissionCodes;
		this.version = version;
	}
}

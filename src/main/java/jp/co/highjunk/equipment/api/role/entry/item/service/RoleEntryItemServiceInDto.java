package jp.co.highjunk.equipment.api.role.entry.item.service;

import java.util.List;

import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.RoleNameNotDuplicated;
import lombok.Getter;

/**
 * H-03 で Service に渡す値と、DB との整合性のチェック（詳細設計 role/H-03_権限を作る.md の2.5・6章）。
 * Controller が、RestInDto とログインしている人のユーザIDから作る（CLAUDE.md 5章）。
 */
@Getter
@RoleNameNotDuplicated
public class RoleEntryItemServiceInDto extends BaseServiceInDto implements RoleNameNotDuplicated.Target {

	/** 名前（前後の空白を取り除いたもの） */
	private final String name;

	/** 含める権限項目（重なりなし） */
	private final List<PermissionCode> permissionCodes;

	public RoleEntryItemServiceInDto(String name, List<PermissionCode> permissionCodes, long loginUserId) {
		super(loginUserId, false);
		this.name = name;
		this.permissionCodes = permissionCodes;
	}

	/** 作るときは、重なりを数えるときに除く権限がないので null（名前のチェックが使う） */
	@Override
	public Long getId() {
		return null;
	}
}

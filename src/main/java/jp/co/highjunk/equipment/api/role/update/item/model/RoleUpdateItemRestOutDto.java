package jp.co.highjunk.equipment.api.role.update.item.model;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * H-04 で返す、変えた権限（H-02 と同じ形。詳細設計 role/H-04_権限を変える.md の3章）。
 */
@Getter
@AllArgsConstructor
public class RoleUpdateItemRestOutDto {

	/** 権限のID */
	private final long id;

	/** 権限の名前 */
	private final String name;

	/** 含めた権限項目のコード。権限項目の並び順（permissions.sort_order） */
	private final List<String> permissionCodes;

	/** 次に変えるときに送り返す番号（API設計 2.7 の楽観ロック） */
	private final int version;
}

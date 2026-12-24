package jp.co.highjunk.equipment.api.role.entry.item.model;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * H-03 で返す、作った権限（H-01 の1件と同じ形。詳細設計 role/H-03_権限を作る.md の3章）。
 */
@Getter
@AllArgsConstructor
public class RoleEntryItemRestOutDto {

	/** 権限のID */
	private final long id;

	/** 権限の名前 */
	private final String name;

	/** 含めた権限項目。権限項目の並び順（permissions.sort_order） */
	private final List<PermissionItem> permissions;

	/** 割り当てている人数（作ったばかりなので 0） */
	private final long userCount;

	/** 権限が含む権限項目1件。 */
	@Getter
	@AllArgsConstructor
	public static class PermissionItem {

		/** 権限項目のコード（データ設計 5.3） */
		private final String code;

		/** 権限項目の名前（画面に出す） */
		private final String name;
	}
}

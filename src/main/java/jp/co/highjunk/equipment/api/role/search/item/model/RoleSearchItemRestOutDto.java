package jp.co.highjunk.equipment.api.role.search.item.model;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * H-01 で返す、権限1件（詳細設計 role/H-01_権限一覧.md の3章）。data には、この配列を入れる。
 */
@Getter
@AllArgsConstructor
public class RoleSearchItemRestOutDto {

	/** 権限のID */
	private final long id;

	/** 権限の名前 */
	private final String name;

	/** 含んでいる権限項目。権限項目の並び順（permissions.sort_order）。0件なら空 */
	private final List<PermissionItem> permissions;

	/** 割り当てている人数（削除されていないユーザ。いなければ 0） */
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

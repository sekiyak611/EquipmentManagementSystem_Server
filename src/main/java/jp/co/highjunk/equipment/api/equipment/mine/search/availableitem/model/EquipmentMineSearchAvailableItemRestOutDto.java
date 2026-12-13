package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.model;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * B-05 の返す値（API設計 2.5 のページ分けの形。詳細設計 equipment/mine/B-05_借りられる備品を探す.md の3章）。
 */
@Getter
@AllArgsConstructor
public class EquipmentMineSearchAvailableItemRestOutDto {

	/** このページの備品。0件なら空 */
	private final List<Item> items;

	/** 何ページ目か */
	private final int page;

	/** 1ページの件数（20） */
	private final int size;

	/** 条件に合う、借りられる備品の数 */
	private final long totalCount;

	/** ページの数（0件なら 0） */
	private final int totalPages;

	/** items の1件。借りる画面で選ぶのに要る項目だけで、借用者・シリアルNo・購入日などは返さない（10章） */
	@Getter
	@AllArgsConstructor
	public static class Item {

		/** 備品のID（B-02 で送る） */
		private final long equipmentId;

		/** 管理番号 */
		private final String managementNo;

		/** 種別の名前 */
		private final String categoryName;

		/** メーカー（なければ null） */
		private final String maker;

		/** モデル（なければ null） */
		private final String model;

		/** サイズ（なければ null） */
		private final String size;

		/** 解像度（なければ null） */
		private final String resolution;

		/** 昇降。true＝あり、false＝なし、null＝未設定 */
		private final Boolean heightAdjustable;

		/** ピボット。true＝あり、false＝なし、null＝未設定 */
		private final Boolean pivot;
	}
}

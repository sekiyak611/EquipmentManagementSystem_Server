package jp.co.highjunk.equipment.api.equipment.management.search.history.model;

import java.time.LocalDate;
import java.util.List;

import jp.co.highjunk.equipment.common.constant.LoanRegisteredBy;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * D-01 の返す値（API設計 2.5 のページ分けの形。詳細設計 equipment/management/D-01_貸出履歴を探す.md の3章）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementSearchHistoryRestOutDto {

	/** このページの貸出履歴。0件なら空の配列 */
	private final List<Item> items;

	/** 何ページ目か */
	private final int page;

	/** 1ページの件数（50） */
	private final int size;

	/** 条件に合う貸出履歴の数 */
	private final long totalCount;

	/** ページの数（0件なら 0） */
	private final int totalPages;

	/** items の1件 */
	@Getter
	@AllArgsConstructor
	public static class Item {

		/** 貸出履歴のID（D-02・D-03 のパスに使う） */
		private final long id;

		/** 備品のID（S-08 に移るときに使う） */
		private final long equipmentId;

		/** 削除済みの備品の履歴か */
		private final boolean equipmentDeleted;

		/** 管理番号（削除済みの備品も読む） */
		private final String managementNo;

		/** 種別の名前（削除済みの種別も読む） */
		private final String categoryName;

		/** メーカー（なければ null） */
		private final String maker;

		/** モデル（なければ null） */
		private final String model;

		/** 借用者の内部ID（修正のダイアログの最初の値） */
		private final long userId;

		/** 借用者の氏名（削除済みのユーザも読む） */
		private final String borrowerName;

		/** 貸出日 */
		private final LocalDate lentOn;

		/** 返却予定日（なければ null） */
		private final LocalDate dueOn;

		/** 返却日（貸出中なら null） */
		private final LocalDate returnedOn;

		/** メモ（なければ null） */
		private final String memo;

		/** 返却予定日を過ぎても返却されていないか */
		private final boolean overdue;

		/** 登録した人（SELF＝借用者本人、ADMIN＝総務） */
		private final LoanRegisteredBy registeredBy;

		/** 修正（D-02）に送り返す楽観ロックの番号 */
		private final int version;
	}
}

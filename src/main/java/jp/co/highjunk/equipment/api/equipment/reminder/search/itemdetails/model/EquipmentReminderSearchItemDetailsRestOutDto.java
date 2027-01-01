package jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.model;

import java.time.OffsetDateTime;
import java.util.List;

import jp.co.highjunk.equipment.common.constant.ReminderResult;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * E-04 の返す値（API設計 2.5 のページ分けの形。詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md の3章）。
 */
@Getter
@AllArgsConstructor
public class EquipmentReminderSearchItemDetailsRestOutDto {

	/** このページの記録。0件なら空の配列 */
	private final List<Item> items;

	/** 何ページ目か */
	private final int page;

	/** 1ページの件数（50） */
	private final int size;

	/** 条件に合う記録の数 */
	private final long totalCount;

	/** ページの数（0件なら 0） */
	private final int totalPages;

	/** items の1件 */
	@Getter
	@AllArgsConstructor
	public static class Item {

		/** 記録のID（画面で行を見分ける） */
		private final long id;

		/** 送った日時（日本時間） */
		private final OffsetDateTime sentAt;

		/** 宛先の氏名（削除済みのユーザも読む。今の値） */
		private final String recipientName;

		/** 対象の備品の管理番号（管理番号の順。削除済みの備品も読む。今の値） */
		private final List<String> managementNos;

		/** 結果 */
		private final ReminderResult result;

		/** 失敗の理由（成功なら null） */
		private final String failureReason;
	}
}

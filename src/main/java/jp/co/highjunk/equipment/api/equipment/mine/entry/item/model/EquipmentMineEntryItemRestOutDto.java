package jp.co.highjunk.equipment.api.equipment.mine.entry.item.model;

import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * B-02 で返す、作った貸出履歴の1件（詳細設計 equipment/mine/B-02_備品を借りる.md の3章）。
 * B-01 の items の1件と同じ形（API のパッケージどうしは使い合わないので、同じ形を、ここにも書く）。
 */
@Getter
@AllArgsConstructor
public class EquipmentMineEntryItemRestOutDto {

	/** 貸出履歴のID */
	private final long loanId;

	/** 備品のID */
	private final long equipmentId;

	/** 管理番号 */
	private final String managementNo;

	/** 種別の名前 */
	private final String categoryName;

	/** メーカー（なければ null） */
	private final String maker;

	/** モデル（なければ null） */
	private final String model;

	/** 貸出日（今日） */
	private final LocalDate lentOn;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 返却予定日を過ぎているか（作ったばかりなので、いつも false） */
	private final boolean overdue;

	/** 最終確認日（今日） */
	private final LocalDate lastConfirmedOn;

	/** 今月確認済みか（作ったばかりなので、いつも true） */
	private final boolean confirmedThisMonth;
}

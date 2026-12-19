package jp.co.highjunk.equipment.api.equipment.management.update.history.model;

import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * D-02 で返す、直した貸出履歴の1件（詳細設計 equipment/management/D-02_貸出履歴を直す.md の3章）。C-07・C-08 が返す形と同じ（version は含めない）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementUpdateHistoryRestOutDto {

	/** 貸出履歴のID */
	private final long id;

	/** 備品のID（変わらない） */
	private final long equipmentId;

	/** 管理番号（削除済みの備品も読む） */
	private final String managementNo;

	/** 借用者の内部ID（直したあと） */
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
}

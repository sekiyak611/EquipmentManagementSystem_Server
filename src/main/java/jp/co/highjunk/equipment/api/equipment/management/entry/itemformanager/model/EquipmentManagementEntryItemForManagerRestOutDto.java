package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.model;

import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-07 で返す、作った貸出履歴の1件（詳細設計 equipment/management/C-07_総務の貸出登録.md の3章）。C-08 が返す形と同じ。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementEntryItemForManagerRestOutDto {

	/** 作った貸出履歴のID */
	private final long id;

	/** 備品のID */
	private final long equipmentId;

	/** 管理番号 */
	private final String managementNo;

	/** 借用者の内部ID */
	private final long userId;

	/** 借用者の氏名 */
	private final String borrowerName;

	/** 貸出日 */
	private final LocalDate lentOn;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 返却日（C-07 では、いつも null。C-08 と同じ形にするため） */
	private final LocalDate returnedOn;

	/** メモ（C-07 では、いつも null。同上） */
	private final String memo;
}

package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.model;

import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-08 で返す、返却を登録した貸出履歴の1件（詳細設計 equipment/management/C-08_総務の返却登録.md の3章）。C-07 が返す形と同じ。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementUpdateItemForManagerRestOutDto {

	/** 貸出履歴のID */
	private final long id;

	/** 備品のID */
	private final long equipmentId;

	/** 管理番号 */
	private final String managementNo;

	/** 借用者の内部ID */
	private final long userId;

	/** 借用者の氏名（削除済みのユーザも読む） */
	private final String borrowerName;

	/** 貸出日 */
	private final LocalDate lentOn;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 登録した返却日 */
	private final LocalDate returnedOn;

	/** 更新後の行のメモ（返却時のメモが空なら、すでにあるメモ。なければ null） */
	private final String memo;
}

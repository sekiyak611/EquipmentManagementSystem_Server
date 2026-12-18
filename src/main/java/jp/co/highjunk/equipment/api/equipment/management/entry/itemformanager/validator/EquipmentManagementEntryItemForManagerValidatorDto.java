package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.validator;

import java.time.LocalDate;

import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-07 の業務チェック（EquipmentManagementEntryItemForManagerValidator）に渡す値。ServiceImpl が、読んだ値と受け取った値、今日の日付を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementEntryItemForManagerValidatorDto {

	/** 備品（押さえたあとに読んだもの。なければ null） */
	private final Equipment equipment;

	/** 今、貸し出されているか（返却日が空の貸出履歴があるか） */
	private final boolean lent;

	/** 前回の貸出履歴の返却日（前回の貸出履歴がない・返却日が空なら null） */
	private final LocalDate previousReturnedOn;

	/** 借用者がいるか（登録されている、削除されていないユーザか） */
	private final boolean borrowerExists;

	/** 貸出日 */
	private final LocalDate lentOn;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 今日（ServiceImpl が Clock から取った日付） */
	private final LocalDate today;
}

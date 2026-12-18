package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.validator;

import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-08 の業務チェック（EquipmentManagementUpdateItemForManagerValidator）に渡す値。ServiceImpl が、押さえて読んだ値と受け取った値、今日の日付を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementUpdateItemForManagerValidatorDto {

	/** 貸出日（押さえて読み直した貸出履歴の値） */
	private final LocalDate lentOn;

	/** 返却日（受け取った値） */
	private final LocalDate returnedOn;

	/** 今日（ServiceImpl が Clock から取った日付） */
	private final LocalDate today;
}

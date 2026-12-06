package jp.co.highjunk.equipment.api.equipment.management.delete.item.validator;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-05 の業務チェック（EquipmentManagementDeleteItemValidator）に渡す値。ServiceImpl が、読んだ備品の管理状態と、警告を見たかを入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementDeleteItemValidatorDto {

	/** 今の管理状態（ServiceImpl が、押さえた備品の行から読んだ値） */
	private final EquipmentStatus status;

	/** 警告を見たうえでの呼び出しか */
	private final boolean warningConfirmed;
}

package jp.co.highjunk.equipment.api.equipment.management.update.item.validator;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-04 の業務チェック（EquipmentManagementUpdateItemValidator）に渡す値。ServiceImpl が、受け取った日付・管理状態と今日の日付を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementUpdateItemValidatorDto {

	/** 購入日（なければ null） */
	private final LocalDate purchasedOn;

	/** 保証期日（なければ null） */
	private final LocalDate warrantyUntil;

	/** 変えたあとの管理状態 */
	private final EquipmentStatus status;

	/** 廃棄日（なければ null） */
	private final LocalDate disposedOn;

	/** 今日（ServiceImpl が Clock から取った日付） */
	private final LocalDate today;
}

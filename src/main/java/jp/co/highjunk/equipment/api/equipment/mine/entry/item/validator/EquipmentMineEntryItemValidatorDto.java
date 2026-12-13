package jp.co.highjunk.equipment.api.equipment.mine.entry.item.validator;

import java.time.LocalDate;

import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * B-02 の業務チェック（EquipmentMineEntryItemValidator）に渡す値。ServiceImpl が、読んだ備品・貸出中かどうか・返却予定日・今日を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentMineEntryItemValidatorDto {

	/** ServiceImpl が FOR UPDATE で押さえて読んだ備品（ない・削除済みなら null） */
	private final Equipment equipment;

	/** 今借りている貸出履歴があるか（備品を押さえたあとの、普通の SELECT で読んだ結果） */
	private final boolean lent;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 今日（ServiceImpl が Clock から取った日付） */
	private final LocalDate today;
}

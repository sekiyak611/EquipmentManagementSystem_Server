package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.validator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * E-02 の業務チェックに渡す値。ServiceImpl が、直した行と、押さえて読んだ備品を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementImporterConfirmationValidatorDto {

	/** 確認日が空でない行（行番号の順） */
	private final List<Row> rows;

	/** FOR UPDATE で押さえて読んだ、削除されていない備品（管理番号ごと） */
	private final Map<String, Equipment> equipments;

	/** 今日（日本時間） */
	private final LocalDate today;

	/** CSV の1行（使う列だけ。値は直したあと） */
	@Getter
	@AllArgsConstructor
	public static class Row {

		/** 見出しを1行目として数えた行番号 */
		private final int rowNumber;

		/** 管理番号（空なら空の文字） */
		private final String managementNo;

		/** 確認日。日付の形でなければ null */
		private final LocalDate confirmedOn;
	}
}

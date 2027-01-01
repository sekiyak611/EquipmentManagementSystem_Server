package jp.co.highjunk.equipment.api.equipment.management.importer.item.validator;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/**
 * I-02 の業務チェックに渡す値。ServiceImpl が、直した行と、読んだ値を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementImporterItemValidatorDto {

	/** 読み飛ばす行を除いた行（行番号の順） */
	private final List<Row> rows;

	/** 行の管理番号のうち、削除されていない備品が使っているもの */
	private final Set<String> usedManagementNos;

	/** 削除されていない種別の頭文字 */
	private final Set<String> categoryInitials;

	private final LocalDate today;

	/**
	 * CSV の1行。文字は前後の空白を取ったもので、列がなければ空の文字。
	 * 名前が Text で終わるものは書いてあるとおりの文字、その下は読んだ値（空・読めない文字は null）。
	 * 形のチェックの印と文は、C-03 の RestInDto と同じ（6.2）。
	 */
	@Getter
	@Builder
	public static class Row {

		/** 見出しを1行目として数えた行番号 */
		private final int rowNumber;

		@NotBlank(message = "管理番号を入力してください")
		@Size(max = 30, message = "管理番号は30文字以内で入力してください")
		private final String managementNo;

		@Size(max = 50, message = "メーカーは50文字以内で入力してください")
		private final String maker;

		@Size(max = 100, message = "モデルは100文字以内で入力してください")
		private final String model;

		@Size(max = 100, message = "シリアルNoは100文字以内で入力してください")
		private final String serialNo;

		@Size(max = 20, message = "サイズは20文字以内で入力してください")
		private final String size;

		@Size(max = 20, message = "解像度は20文字以内で入力してください")
		private final String resolution;

		private final String heightAdjustableText;

		private final Boolean heightAdjustable;

		private final String pivotText;

		private final Boolean pivot;

		private final String purchasedOnText;

		private final LocalDate purchasedOn;

		private final String warrantyUntilText;

		private final LocalDate warrantyUntil;

		private final String disposedOnText;

		private final LocalDate disposedOn;

		private final String statusText;

		private final EquipmentStatus status;

		private final String lastConfirmedOnText;

		private final LocalDate lastConfirmedOn;

		@Size(max = 500, message = "備考は500文字以内で入力してください")
		private final String note;
	}
}

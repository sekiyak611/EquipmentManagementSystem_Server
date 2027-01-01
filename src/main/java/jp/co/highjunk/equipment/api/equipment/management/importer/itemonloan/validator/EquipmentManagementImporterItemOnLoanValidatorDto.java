package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.validator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/**
 * I-03 の業務チェックに渡す値。ServiceImpl が、直した行と、読んだ値を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementImporterItemOnLoanValidatorDto {

	/** 読み飛ばす行を除いた行（行番号の順） */
	private final List<Row> rows;

	/** 行の管理番号の備品（削除されていないもの。押さえて読んだもの）。管理番号から引く */
	private final Map<String, Equipment> equipments;

	/** そのうち、貸出中の備品の ID */
	private final Set<Long> lentEquipmentIds;

	/** 備品の ID ごとの、前回の返却日（返却した貸出がない備品は入らない） */
	private final Map<Long, LocalDate> previousReturnedOns;

	/** 削除されていないユーザの ID を、空白を除いた氏名ごとにまとめたもの */
	private final Map<String, List<Long>> userIdsByName;

	private final LocalDate today;

	/**
	 * CSV の1行。文字は前後の空白を取ったもので、列がなければ空の文字。
	 * 名前が Text で終わるものは書いてあるとおりの文字、その下は読んだ値（空・読めない文字は null）。
	 */
	@Getter
	@Builder
	public static class Row {

		/** 見出しを1行目として数えた行番号 */
		private final int rowNumber;

		private final String managementNo;

		/** 借用者の氏名から、空白をすべて取り除いたもの */
		private final String borrowerKey;

		private final String lentOnText;

		private final LocalDate lentOn;

		private final String dueOnText;

		private final LocalDate dueOn;
	}
}

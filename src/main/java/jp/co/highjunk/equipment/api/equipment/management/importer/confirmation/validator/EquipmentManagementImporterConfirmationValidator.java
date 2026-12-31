package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.validator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.dao.entity.Equipment;

/**
 * E-02 の行ごとのチェック（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md の6.2）。
 * ServiceImpl が押さえて読んだ備品を見て確かめるので、ServiceInDto のチェックではなく Validator で行う。読むだけ。
 */
@Component
public class EquipmentManagementImporterConfirmationValidator {

	/**
	 * 全部の行を確かめ、誤りのある行は、行ごとに最初の1件だけを集めて返す。
	 *
	 * @throws CsvErrorException 1行でも誤りがある（400）
	 */
	public void validateError(EquipmentManagementImporterConfirmationValidatorDto validatorDto) {
		Map<String, Long> rowCounts = validatorDto.getRows().stream()
				.map(EquipmentManagementImporterConfirmationValidatorDto.Row::getManagementNo)
				.collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

		List<ErrorItem> errors = new ArrayList<>();
		for (EquipmentManagementImporterConfirmationValidatorDto.Row row : validatorDto.getRows()) {
			String code = errorCode(row, validatorDto.getEquipments().get(row.getManagementNo()),
					rowCounts.get(row.getManagementNo()) > 1, validatorDto.getToday());
			if (code != null) {
				errors.add(ErrorItem.ofCsvRow(row.getRowNumber(), row.getManagementNo(), code));
			}
		}
		if (!errors.isEmpty()) {
			throw new CsvErrorException(errors);
		}
	}

	/** 上から見て最初に当てはまる誤りのコード。なければ null。 */
	private String errorCode(EquipmentManagementImporterConfirmationValidatorDto.Row row, Equipment equipment, boolean duplicated, LocalDate today) {
		if (equipment == null) {
			return "E00049";
		}
		if (EquipmentStatus.DISPOSED.name().equals(equipment.getStatus())) {
			return "E00050";
		}
		if (EquipmentStatus.MISSING.name().equals(equipment.getStatus())) {
			return "E00051";
		}
		if (duplicated) {
			return "E00054";
		}
		if (row.getConfirmedOn() == null) {
			return "E00052";
		}
		if (row.getConfirmedOn().isAfter(today)) {
			return "E00053";
		}
		return null;
	}
}

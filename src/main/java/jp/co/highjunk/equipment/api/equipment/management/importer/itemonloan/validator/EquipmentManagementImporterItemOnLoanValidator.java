package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.validator;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.RequiredArgsConstructor;

/**
 * I-03 の行ごとのチェック（詳細設計 equipment/management/I-03_貸出中のCSV取り込み.md の6.2）。
 * ServiceImpl が備品の行を押さえて読んだ値を見て確かめるので、ServiceInDto のチェックではなく Validator で行う。読むだけ。
 */
@Component
@RequiredArgsConstructor
public class EquipmentManagementImporterItemOnLoanValidator {

	private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");

	private final ErrorMessages errorMessages;

	/**
	 * 全部の行を確かめ、誤りを、行番号の順（同じ行は 6.2 の表の順）にすべて集めて返す。
	 *
	 * @throws CsvErrorException 1件でも誤りがある（400）
	 */
	public void validateError(EquipmentManagementImporterItemOnLoanValidatorDto validatorDto) {
		Map<String, Long> managementNoCounts = validatorDto.getRows().stream()
				.map(EquipmentManagementImporterItemOnLoanValidatorDto.Row::getManagementNo)
				.collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

		List<ErrorItem> errors = new ArrayList<>();
		for (EquipmentManagementImporterItemOnLoanValidatorDto.Row row : validatorDto.getRows()) {
			List<String> messages = new ArrayList<>();
			Equipment equipment = validatorDto.getEquipments().get(row.getManagementNo());
			addManagementNoErrors(messages, row, equipment, managementNoCounts, validatorDto);
			addBorrowerErrors(messages, row, validatorDto);
			addLentOnErrors(messages, row, equipment, validatorDto);
			addDueOnErrors(messages, row);
			String managementNo = row.getManagementNo().isEmpty() ? null : row.getManagementNo();
			messages.forEach(message -> errors.add(ErrorItem.ofCsvRow(row.getRowNumber(), managementNo, message)));
		}
		if (!errors.isEmpty()) {
			throw new CsvErrorException(ApiMessages.CSV_ENTRY_ERROR, errors);
		}
	}

	/** 管理番号（6.2 の 1〜5）。equipment は、その番号の備品がなければ null。 */
	private static void addManagementNoErrors(List<String> messages, EquipmentManagementImporterItemOnLoanValidatorDto.Row row, Equipment equipment,
			Map<String, Long> managementNoCounts, EquipmentManagementImporterItemOnLoanValidatorDto validatorDto) {
		if (row.getManagementNo().isEmpty()) {
			messages.add("E00029");
			return;
		}
		if (managementNoCounts.get(row.getManagementNo()) > 1) {
			messages.add("E00079");
		}
		if (equipment == null) {
			messages.add("E00049");
			return;
		}
		if (!EquipmentStatus.MANAGED.name().equals(equipment.getStatus())) {
			messages.add("E00096");
		}
		if (validatorDto.getLentEquipmentIds().contains(equipment.getId())) {
			messages.add("E00021");
		}
	}

	/** 借用者（6.2 の 6〜8）。 */
	private static void addBorrowerErrors(List<String> messages, EquipmentManagementImporterItemOnLoanValidatorDto.Row row,
			EquipmentManagementImporterItemOnLoanValidatorDto validatorDto) {
		if (row.getBorrowerKey().isEmpty()) {
			messages.add("E00116");
			return;
		}
		List<Long> userIds = validatorDto.getUserIdsByName().get(row.getBorrowerKey());
		if (userIds == null) {
			messages.add("E00117");
		} else if (userIds.size() > 1) {
			messages.add("E00118");
		}
	}

	/** 貸出日（6.2 の 9〜12）。1つの行に1つの文だけ。 */
	private void addLentOnErrors(List<String> messages, EquipmentManagementImporterItemOnLoanValidatorDto.Row row, Equipment equipment,
			EquipmentManagementImporterItemOnLoanValidatorDto validatorDto) {
		if (row.getLentOnText().isEmpty()) {
			messages.add("E00119");
			return;
		}
		LocalDate lentOn = row.getLentOn();
		if (lentOn == null) {
			messages.add("E00120");
			return;
		}
		if (lentOn.isAfter(validatorDto.getToday())) {
			messages.add("E00024");
			return;
		}
		if (equipment == null) {
			return;
		}
		LocalDate previousReturnedOn = validatorDto.getPreviousReturnedOns().get(equipment.getId());
		if (previousReturnedOn != null && lentOn.isBefore(previousReturnedOn)) {
			messages.add(errorMessages.get("E00025", previousReturnedOn.format(DISPLAY_DATE)));
		}
	}

	/** 返却予定日（6.2 の 13・14）。任意。貸出日が読めない行は、前後を確かめない。 */
	private static void addDueOnErrors(List<String> messages, EquipmentManagementImporterItemOnLoanValidatorDto.Row row) {
		if (row.getDueOnText().isEmpty()) {
			return;
		}
		if (row.getDueOn() == null) {
			messages.add("E00121");
		} else if (row.getLentOn() != null && row.getDueOn().isBefore(row.getLentOn())) {
			messages.add("E00026");
		}
	}
}

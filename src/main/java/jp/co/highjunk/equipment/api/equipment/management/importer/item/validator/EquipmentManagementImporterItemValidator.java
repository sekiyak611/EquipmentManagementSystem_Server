package jp.co.highjunk.equipment.api.equipment.management.importer.item.validator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import lombok.RequiredArgsConstructor;

/**
 * I-02 の行ごとのチェック（詳細設計 equipment/management/I-02_備品のCSV取り込み.md の6.2）。
 * ServiceImpl が種別の行を押さえて読んだ値を見て確かめるので、ServiceInDto のチェックではなく Validator で行う。読むだけ。
 */
@Component
@RequiredArgsConstructor
public class EquipmentManagementImporterItemValidator {

	private final Validator beanValidator;

	/**
	 * 全部の行を確かめ、誤りを、行番号の順（同じ行は 6.2 の表の順）にすべて集めて返す。
	 *
	 * @throws CsvErrorException 1件でも誤りがある（400）
	 */
	public void validateError(EquipmentManagementImporterItemValidatorDto validatorDto) {
		Map<String, Long> managementNoCounts = validatorDto.getRows().stream()
				.map(EquipmentManagementImporterItemValidatorDto.Row::getManagementNo)
				.collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

		List<ErrorItem> errors = new ArrayList<>();
		for (EquipmentManagementImporterItemValidatorDto.Row row : validatorDto.getRows()) {
			List<String> messages = rowErrors(row, managementNoCounts, validatorDto);
			String managementNo = row.getManagementNo().isEmpty() ? null : row.getManagementNo();
			messages.forEach(message -> errors.add(ErrorItem.ofCsvRow(row.getRowNumber(), managementNo, message)));
		}
		if (!errors.isEmpty()) {
			throw new CsvErrorException(ApiMessages.CSV_ENTRY_ERROR, errors);
		}
	}

	/** 1行の誤り（コードか文）を、6.2 の表の順に集める。 */
	private List<String> rowErrors(EquipmentManagementImporterItemValidatorDto.Row row,
			Map<String, Long> managementNoCounts, EquipmentManagementImporterItemValidatorDto validatorDto) {
		List<String> messages = new ArrayList<>();
		addManagementNoErrors(messages, row, managementNoCounts, validatorDto);
		addFormErrors(messages, row, "maker");
		addFormErrors(messages, row, "model");
		addFormErrors(messages, row, "serialNo");
		addFormErrors(messages, row, "size");
		addFormErrors(messages, row, "resolution");
		if (!row.getHeightAdjustableText().isEmpty() && row.getHeightAdjustable() == null) {
			messages.add("E00078");
		}
		if (!row.getPivotText().isEmpty() && row.getPivot() == null) {
			messages.add("E00115");
		}
		addDateErrors(messages, row, validatorDto.getToday());
		addFormErrors(messages, row, "note");
		return messages;
	}

	/** 管理番号（6.2 の 1〜5）。空か30文字を超える行は、種別と重なりを確かめない。 */
	private void addManagementNoErrors(List<String> messages, EquipmentManagementImporterItemValidatorDto.Row row,
			Map<String, Long> managementNoCounts, EquipmentManagementImporterItemValidatorDto validatorDto) {
		int before = messages.size();
		addFormErrors(messages, row, "managementNo");
		if (messages.size() > before) {
			return;
		}
		String managementNo = row.getManagementNo();
		// 大文字と小文字は区別する（12章の No.8）
		if (!validatorDto.getCategoryInitials().contains(managementNo.substring(0, 1))) {
			messages.add("E00076");
		}
		if (managementNoCounts.get(managementNo) > 1) {
			messages.add("E00054");
		}
		if (validatorDto.getUsedManagementNos().contains(managementNo)) {
			messages.add("E00077");
		}
	}

	/** 購入日・保証期日・廃棄日・管理状態・最終確認日（6.2 の 13〜25）。 */
	private static void addDateErrors(List<String> messages, EquipmentManagementImporterItemValidatorDto.Row row,
			LocalDate today) {
		LocalDate purchasedOn = row.getPurchasedOn();
		if (!row.getPurchasedOnText().isEmpty() && purchasedOn == null) {
			messages.add("E00109");
		}
		if (purchasedOn != null && purchasedOn.isAfter(today)) {
			messages.add("E00034");
		}

		if (!row.getWarrantyUntilText().isEmpty() && row.getWarrantyUntil() == null) {
			messages.add("E00110");
		}
		if (purchasedOn != null && row.getWarrantyUntil() != null && row.getWarrantyUntil().isBefore(purchasedOn)) {
			messages.add("E00035");
		}

		addDisposedOnErrors(messages, row, today);

		if (row.getStatusText().isEmpty()) {
			messages.add("E00107");
		} else if (row.getStatus() == null) {
			messages.add("E00108");
		}

		if (!row.getLastConfirmedOnText().isEmpty() && row.getLastConfirmedOn() == null) {
			messages.add("E00112");
		}
		if (row.getLastConfirmedOn() != null && row.getLastConfirmedOn().isAfter(today)) {
			messages.add("E00114");
		}
	}

	/** 廃棄日（6.2 の 17〜21）。管理状態が空か、3つ以外の行は、形だけを確かめる。 */
	private static void addDisposedOnErrors(List<String> messages, EquipmentManagementImporterItemValidatorDto.Row row,
			LocalDate today) {
		boolean empty = row.getDisposedOnText().isEmpty();
		// 管理中か不明の行は、廃棄日が入っていることだけを言う（形が違っても）
		if (row.getStatus() == EquipmentStatus.MANAGED || row.getStatus() == EquipmentStatus.MISSING) {
			if (!empty) {
				messages.add("E00113");
			}
			return;
		}
		LocalDate disposedOn = row.getDisposedOn();
		if (!empty && disposedOn == null) {
			messages.add("E00111");
		}
		if (row.getStatus() != EquipmentStatus.DISPOSED) {
			return;
		}
		if (empty) {
			messages.add("E00037");
		}
		if (disposedOn != null && disposedOn.isAfter(today)) {
			messages.add("E00038");
		}
		if (disposedOn != null && row.getPurchasedOn() != null && disposedOn.isBefore(row.getPurchasedOn())) {
			messages.add("E00094");
		}
	}

	/** 列の形の誤り（印を付けた列）。1つの列に当てはまる印は、1つだけ。 */
	private void addFormErrors(List<String> messages, EquipmentManagementImporterItemValidatorDto.Row row,
			String property) {
		beanValidator.validateProperty(row, property).stream()
				.map(ConstraintViolation::getMessage)
				.forEach(messages::add);
	}
}

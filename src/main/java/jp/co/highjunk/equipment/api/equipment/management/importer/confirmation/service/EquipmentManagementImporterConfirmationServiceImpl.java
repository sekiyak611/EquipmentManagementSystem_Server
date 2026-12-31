package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.model.EquipmentManagementImporterConfirmationRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.validator.EquipmentManagementImporterConfirmationValidator;
import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.validator.EquipmentManagementImporterConfirmationValidatorDto;
import jp.co.highjunk.equipment.common.csv.CsvFormatException;
import jp.co.highjunk.equipment.common.csv.CsvReader;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.RequiredArgsConstructor;

/**
 * E-02 の業務の処理の中身（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md の2.4・4・5・7・8章）。
 * CSV を行に分けて直し、確認日のある行の備品を、ID の小さい順に押さえて読み（FOR UPDATE）、
 * Validator で確かめてから、確認日ごとにまとめて更新する。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementImporterConfirmationServiceImpl implements EquipmentManagementImporterConfirmationService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementImporterConfirmationServiceImpl.class);

	/** 1行目の列の名前と順（画面設計 14章）。 */
	private static final List<String> HEADER = List.of("管理番号", "種別", "メーカー", "モデル", "前回の最終確認日", "確認日");

	private static final int MANAGEMENT_NO_COLUMN = 0;

	private static final int CONFIRMED_ON_COLUMN = 5;

	/** CSV を作るときに、数式の無害化で先頭に ' を足した形（E-01 の3章）。 */
	private static final Pattern NEUTRALIZED = Pattern.compile("^'+[=+\\-@]");

	/** 日付として受け付ける形。年は4桁、月と日は1〜2桁、区切りは2つとも同じ。\\d は半角の数字だけ。 */
	private static final Pattern DATE = Pattern.compile("^(\\d{4})([/-])(\\d{1,2})\\2(\\d{1,2})$");

	private final EquipmentCriteria equipmentCriteria;

	private final EquipmentManagementImporterConfirmationValidator validator;

	private final Clock clock;

	@Override
	@Transactional
	public EquipmentManagementImporterConfirmationRestOutDto importCsv(EquipmentManagementImporterConfirmationServiceInDto serviceInDto) {
		List<List<String>> table = readTable(serviceInDto.getContent());

		// 確認日が空の行は、数えるだけで、このあとのチェックをしない（5章の No.1）
		List<EquipmentManagementImporterConfirmationValidatorDto.Row> rows = new ArrayList<>();
		int blankCount = 0;
		for (int i = 1; i < table.size(); i++) {
			List<String> values = table.get(i);
			// すべての値が空の行は、件数にも数えない
			if (values.stream().allMatch(String::isBlank)) {
				continue;
			}
			String confirmedOn = column(values, CONFIRMED_ON_COLUMN).strip();
			if (confirmedOn.isEmpty()) {
				blankCount++;
				continue;
			}
			// 行番号は、見出しを1行目として数える
			rows.add(new EquipmentManagementImporterConfirmationValidatorDto.Row(i + 1,
					toManagementNo(column(values, MANAGEMENT_NO_COLUMN)), toDate(confirmedOn)));
		}

		Map<String, Equipment> equipments = lockEquipments(rows);

		// 守れなければ、ここで例外になり、何も書き換えない
		LocalDateTime now = LocalDateTime.now(clock);
		validator.validateError(new EquipmentManagementImporterConfirmationValidatorDto(rows, equipments, now.toLocalDate()));

		// 今の最終確認日より古い行は、更新しない。同じ日は更新する（5章の No.3）
		Map<LocalDate, List<Long>> idsByDate = new TreeMap<>();
		List<String> updatedManagementNos = new ArrayList<>();
		int olderCount = 0;
		for (EquipmentManagementImporterConfirmationValidatorDto.Row row : rows) {
			Equipment equipment = equipments.get(row.getManagementNo());
			if (equipment.getLastConfirmedOn() != null && row.getConfirmedOn().isBefore(equipment.getLastConfirmedOn())) {
				olderCount++;
				continue;
			}
			idsByDate.computeIfAbsent(row.getConfirmedOn(), date -> new ArrayList<>()).add(equipment.getId());
			updatedManagementNos.add(equipment.getManagementNo());
		}
		// 行ごとではなく、確認日ごとに1回で書き換える（7章の No.3）
		idsByDate.forEach((date, ids) -> equipmentCriteria.markConfirmedByIds(ids, date, now,
				serviceInDto.getLoginUserId()));

		log.info("確認日のCSVを取り込みました（managementNo={}、更新={}件、空={}件、古い={}件）",
				updatedManagementNos, updatedManagementNos.size(), blankCount, olderCount);

		return new EquipmentManagementImporterConfirmationRestOutDto(updatedManagementNos.size(), blankCount, olderCount);
	}

	/** ファイルを行と値に分け、1行目を確かめる。読めない・1行目が違うときは、file の欄の誤り（E00048）。 */
	private List<List<String>> readTable(byte[] content) {
		List<List<String>> table;
		try {
			table = CsvReader.read(content);
		} catch (CsvFormatException e) {
			throw wrongTemplate();
		}
		if (table.isEmpty() || !HEADER.equals(withoutTrailingEmpty(table.get(0)))) {
			throw wrongTemplate();
		}
		return table;
	}

	private static FieldErrorException wrongTemplate() {
		return new FieldErrorException("file", "E00048");
	}

	/** 右の空の値を除いた並び（Excel が保存すると、右に空の列が付くことがある）。 */
	private static List<String> withoutTrailingEmpty(List<String> values) {
		int end = values.size();
		while (end > 0 && values.get(end - 1).isEmpty()) {
			end--;
		}
		return values.subList(0, end);
	}

	/** 列が足りない行は、足りない列を空とみなす。 */
	private static String column(List<String> values, int index) {
		return index < values.size() ? values.get(index) : "";
	}

	/** 前後の空白を取り、数式の無害化で足した ' があれば、1つ外す（2.4）。 */
	private static String toManagementNo(String value) {
		String stripped = TextInputs.strip(value);
		return NEUTRALIZED.matcher(stripped).find() ? stripped.substring(1) : stripped;
	}

	/** 日付の形でない・暦にない日なら null（Validator が E00052 にする）。 */
	private static LocalDate toDate(String text) {
		Matcher matcher = DATE.matcher(text);
		if (!matcher.matches()) {
			return null;
		}
		try {
			return LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(3)),
					Integer.parseInt(matcher.group(4)));
		} catch (DateTimeException e) {
			return null;
		}
	}

	/**
	 * 行の管理番号の備品を、ID の小さい順にまとめて押さえて読み、管理番号で引けるようにする（4章の7・8）。
	 * 最初の普通の読みは、ID を知るためだけに使う。判断には、押さえて読んだ値だけを使う（8章）。
	 * 管理番号は、大文字・小文字も同じものだけが当てはまる（Map で、同じ文字かを見る）。
	 */
	private Map<String, Equipment> lockEquipments(List<EquipmentManagementImporterConfirmationValidatorDto.Row> rows) {
		List<String> managementNos = rows.stream().map(EquipmentManagementImporterConfirmationValidatorDto.Row::getManagementNo).distinct().toList();
		List<Long> ids = equipmentCriteria.listByManagementNos(managementNos).stream()
				.map(Equipment::getId)
				.sorted()
				.toList();
		return equipmentCriteria.listByIdsForUpdate(ids).stream()
				.collect(Collectors.toMap(Equipment::getManagementNo, Function.identity()));
	}
}

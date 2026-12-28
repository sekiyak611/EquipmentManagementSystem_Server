package jp.co.highjunk.equipment.api.equipment.management.create.template.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.equipment.management.create.template.model.EquipmentManagementCreateTemplateRestOutDto;
import jp.co.highjunk.equipment.common.csv.CsvWriter;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import lombok.RequiredArgsConstructor;

/**
 * E-01 の業務の処理の中身（詳細設計 equipment/management/E-01_テンプレートのダウンロード.md の4章）。
 * 貸出・備品・種別は、テーブルごとに読み、ID で突き合わせる（JOIN を使わない。CLAUDE.md 5章）。
 * 読むだけなので、@Transactional は付けない（E-01 の8章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementCreateTemplateServiceImpl implements EquipmentManagementCreateTemplateService {

	/** 1行目の列の名前と順（画面設計 14章）。 */
	private static final List<String> HEADER = List.of("管理番号", "種別", "メーカー", "モデル", "前回の最終確認日", "確認日");

	private static final DateTimeFormatter LAST_CONFIRMED_ON_FORMAT = DateTimeFormatter.ofPattern("uuuu/MM/dd");

	private static final DateTimeFormatter FILE_DATE_FORMAT = DateTimeFormatter.ofPattern("uuuuMMdd");

	private final LoanCriteria loanCriteria;

	private final EquipmentCriteria equipmentCriteria;

	private final CategoryCriteria categoryCriteria;

	private final Clock clock;

	@Override
	public EquipmentManagementCreateTemplateRestOutDto create() {
		Set<Long> lentEquipmentIds = loanCriteria.listLent().stream()
				.map(Loan::getEquipmentId)
				.collect(Collectors.toSet());
		List<Equipment> equipments = equipmentCriteria.listManagedExcludingIds(lentEquipmentIds);
		// 種別は、備品ごとに読まず、まとめて1回で読む（N+1 を防ぐ）
		Set<Long> categoryIds = equipments.stream().map(Equipment::getCategoryId).collect(Collectors.toSet());
		Map<Long, String> categoryNames = categoryCriteria.listByIdsIncludingDeleted(categoryIds).stream()
				.collect(Collectors.toMap(Category::getId, Category::getName));

		List<List<String>> rows = equipments.stream()
				.map(equipment -> toRow(equipment, categoryNames.get(equipment.getCategoryId())))
				.toList();
		String fileName = "確認用テンプレート_" + LocalDate.now(clock).format(FILE_DATE_FORMAT) + ".csv";
		return new EquipmentManagementCreateTemplateRestOutDto(fileName, CsvWriter.write(HEADER, rows));
	}

	/** 備品1件の行。最後の「確認日」は、総務が書き込むので空にする。null の値は、CsvWriter が空にする。 */
	private List<String> toRow(Equipment equipment, String categoryName) {
		String lastConfirmedOn = equipment.getLastConfirmedOn() == null ? null
				: equipment.getLastConfirmedOn().format(LAST_CONFIRMED_ON_FORMAT);
		// List.of は null を入れられないので、Arrays.asList を使う
		return Arrays.asList(equipment.getManagementNo(), categoryName, equipment.getMaker(), equipment.getModel(),
				lastConfirmedOn, "");
	}
}

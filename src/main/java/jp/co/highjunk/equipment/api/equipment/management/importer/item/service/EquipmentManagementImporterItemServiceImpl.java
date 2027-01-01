package jp.co.highjunk.equipment.api.equipment.management.importer.item.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.importer.item.model.EquipmentManagementImporterItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.importer.item.validator.EquipmentManagementImporterItemValidator;
import jp.co.highjunk.equipment.api.equipment.management.importer.item.validator.EquipmentManagementImporterItemValidatorDto;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.csv.CsvDates;
import jp.co.highjunk.equipment.common.csv.CsvFormatException;
import jp.co.highjunk.equipment.common.csv.CsvReader;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.RequiredArgsConstructor;

/**
 * I-02 の業務の処理の中身（詳細設計 equipment/management/I-02_備品のCSV取り込み.md の2.4・4・5・7・8章）。
 * CSV を行に分けて直し、種別の行を押さえてから、使われている管理番号を読み、
 * Validator で確かめてから、行の順に equipment に足す。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementImporterItemServiceImpl implements EquipmentManagementImporterItemService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementImporterItemServiceImpl.class);

	/** 1行目の列の名前と順（画面設計 21.2）。 */
	private static final List<String> HEADER = List.of("管理番号", "メーカー", "モデル", "シリアルNo", "サイズ", "解像度", "昇降",
			"ピボット", "購入日", "保証期日", "廃棄日", "管理状態", "最終確認日", "備考");

	/** ○ と、似た2文字（U+25CB・U+3007・U+25EF）。 */
	private static final Set<String> CIRCLES = Set.of("\u25CB", "\u3007", "\u25EF");

	/** × と、似た1文字（U+00D7・U+2715）。 */
	private static final Set<String> CROSSES = Set.of("\u00D7", "\u2715");

	private static final Map<String, EquipmentStatus> STATUSES = Map.of("管理中", EquipmentStatus.MANAGED, "廃棄",
			EquipmentStatus.DISPOSED, "不明", EquipmentStatus.MISSING);

	/** 管理番号の重複禁止の名前（V1__create_tables.sql） */
	private static final String MANAGEMENT_NO_UNIQUE_KEY = "uk_equipment_management_no_active";

	private final CategoryCriteria categoryCriteria;

	private final EquipmentCriteria equipmentCriteria;

	private final EquipmentManagementImporterItemValidator validator;

	private final Clock clock;

	/** READ_COMMITTED：種別の行を押さえるのを待つ間に、ほかの人が確定した備品を、あとの読みで見るため（8章）。 */
	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public EquipmentManagementImporterItemRestOutDto importCsv(
			EquipmentManagementImporterItemServiceInDto serviceInDto) {
		List<EquipmentManagementImporterItemValidatorDto.Row> rows = toRows(readTable(serviceInDto.getContent()));
		List<String> created = new ArrayList<>();
		// 取り込む行がなければ、何も読み書きしない（4章の6）
		if (!rows.isEmpty()) {
			insertAll(rows, serviceInDto.getLoginUserId());
			rows.forEach(row -> created.add(row.getManagementNo()));
		}

		// ファイルの中身は出さない（API設計 7章。12章の No.10）
		log.info("備品のCSVを取り込みました（managementNo {}、{}件）", created, created.size());

		return new EquipmentManagementImporterItemRestOutDto(created.size());
	}

	/** 種別の行を押さえ、全部の行を確かめてから、行の順に足す。 */
	private void insertAll(List<EquipmentManagementImporterItemValidatorDto.Row> rows, Long loginUserId) {
		Map<String, Long> categoryIds = lockCategories();

		Set<String> usedManagementNos = equipmentCriteria
				.listByManagementNos(rows.stream().map(EquipmentManagementImporterItemValidatorDto.Row::getManagementNo)
						.filter(managementNo -> !managementNo.isEmpty()).distinct().toList())
				.stream().map(Equipment::getManagementNo).collect(Collectors.toSet());

		LocalDateTime now = LocalDateTime.now(clock);
		// 守れなければ、ここで例外になり、何も登録しない
		validator.validateError(new EquipmentManagementImporterItemValidatorDto(rows, usedManagementNos,
				categoryIds.keySet(), now.toLocalDate()));

		for (EquipmentManagementImporterItemValidatorDto.Row row : rows) {
			// 種別は、管理番号の先頭の1文字で決める（5章の No.3）
			insert(row, categoryIds.get(row.getManagementNo().substring(0, 1)), now, loginUserId);
		}
	}

	/**
	 * 削除されていない種別の行を、ID の小さい順に FOR UPDATE で押さえ、頭文字から ID を引けるようにする
	 * （8章。common.md 3.23）。押さえるまでに削除された種別は、使わない。
	 * 順番の行を先に押さえてから一覧を読み直すので、待っている間に K-02 が足した種別も入る。
	 */
	private Map<String, Long> lockCategories() {
		lockOrderRow();
		Map<String, Long> categoryIds = new HashMap<>();
		for (Category listed : categoryCriteria.listAllOrderedById()) {
			Category category = categoryCriteria.findByIdForUpdate(listed.getId());
			if (category != null && category.getInitial() != null) {
				categoryIds.put(category.getInitial(), category.getId());
			}
		}
		return categoryIds;
	}

	/**
	 * 順番の行（削除されていない種別のうち、ID がいちばん小さい行）を押さえる。K-02 は、この行を持っている間だけ足せる。
	 * ここの読みを listAllOrderedById に変えない。あとの読み直しが、MyBatis の覚えた結果になってしまう。
	 */
	private void lockOrderRow() {
		for (long id : categoryCriteria.listAllOrdered().stream().mapToLong(Category::getId).sorted().toArray()) {
			if (categoryCriteria.findByIdForUpdate(id) != null) {
				return;
			}
		}
	}

	/** ファイルを行と値に分け、「＃」の列を除いて、1行目を確かめる。読めない・1行目が違うときは、file の欄の誤り（E00106）。 */
	private List<List<String>> readTable(byte[] content) {
		List<List<String>> table;
		try {
			table = CsvReader.read(content);
		} catch (CsvFormatException e) {
			throw wrongHeader();
		}
		if (table.isEmpty()) {
			throw wrongHeader();
		}
		List<String> header = table.get(0);
		int[] columns = IntStream.range(0, header.size())
				.filter(i -> !header.get(i).startsWith("＃") && !header.get(i).startsWith("#")).toArray();
		if (!HEADER.equals(withoutTrailingEmpty(pick(header, columns)))) {
			throw wrongHeader();
		}
		return table.stream().map(values -> pick(values, columns)).toList();
	}

	private static FieldErrorException wrongHeader() {
		return new FieldErrorException("file", "E00106");
	}

	/** columns の列だけを、順に取り出す。値が足りない列は、空の文字にする。 */
	private static List<String> pick(List<String> values, int[] columns) {
		return IntStream.of(columns).mapToObj(i -> i < values.size() ? values.get(i) : "").toList();
	}

	/** 右の空の値を除いた並び（Excel が保存すると、右に空の列が付くことがある）。 */
	private static List<String> withoutTrailingEmpty(List<String> values) {
		int end = values.size();
		while (end > 0 && values.get(end - 1).isEmpty()) {
			end--;
		}
		return values.subList(0, end);
	}

	/** 見出しのあとの行を、値を直して返す。すべての値が空の行は、読み飛ばす（2.4）。 */
	private static List<EquipmentManagementImporterItemValidatorDto.Row> toRows(List<List<String>> table) {
		List<EquipmentManagementImporterItemValidatorDto.Row> rows = new ArrayList<>();
		for (int i = 1; i < table.size(); i++) {
			List<String> values = table.get(i);
			// 14列より右の値は見ない
			List<String> stripped = IntStream.range(0, HEADER.size())
					.mapToObj(column -> column < values.size() ? TextInputs.strip(values.get(column)) : "").toList();
			if (stripped.stream().allMatch(String::isEmpty)) {
				continue;
			}
			// 行番号は、見出しを1行目として数える
			rows.add(toRow(i + 1, stripped));
		}
		return rows;
	}

	/** 前後の空白を取った14個の値（HEADER の順）を、1行の形にする。読めない値は、null にする（誤りは Validator が返す）。 */
	private static EquipmentManagementImporterItemValidatorDto.Row toRow(int rowNumber, List<String> values) {
		return EquipmentManagementImporterItemValidatorDto.Row.builder()
				.rowNumber(rowNumber)
				.managementNo(values.get(0))
				.maker(values.get(1))
				.model(values.get(2))
				.serialNo(values.get(3))
				.size(values.get(4))
				.resolution(values.get(5))
				.heightAdjustableText(values.get(6))
				.heightAdjustable(toMark(values.get(6)))
				.pivotText(values.get(7))
				.pivot(toMark(values.get(7)))
				.purchasedOnText(values.get(8))
				.purchasedOn(CsvDates.parse(values.get(8)))
				.warrantyUntilText(values.get(9))
				.warrantyUntil(CsvDates.parse(values.get(9)))
				.disposedOnText(values.get(10))
				.disposedOn(CsvDates.parse(values.get(10)))
				.statusText(values.get(11))
				.status(STATUSES.get(values.get(11)))
				.lastConfirmedOnText(values.get(12))
				.lastConfirmedOn(CsvDates.parse(values.get(12)))
				.note(values.get(13))
				.build();
	}

	/** ○ は true、× は false。空と、それ以外の文字は null（それ以外の誤りは Validator が返す）。 */
	private static Boolean toMark(String text) {
		if (CIRCLES.contains(text)) {
			return Boolean.TRUE;
		}
		return CROSSES.contains(text) ? Boolean.FALSE : null;
	}

	/** 1行を equipment に足す。version は入れず、テーブルの初期値（0）にする。 */
	private void insert(EquipmentManagementImporterItemValidatorDto.Row row, Long categoryId, LocalDateTime now,
			Long loginUserId) {
		Equipment equipment = new Equipment();
		equipment.setManagementNo(row.getManagementNo());
		equipment.setCategoryId(categoryId);
		equipment.setMaker(emptyToNull(row.getMaker()));
		equipment.setModel(emptyToNull(row.getModel()));
		equipment.setSerialNo(emptyToNull(row.getSerialNo()));
		equipment.setSize(emptyToNull(row.getSize()));
		equipment.setResolution(emptyToNull(row.getResolution()));
		equipment.setHeightAdjustable(row.getHeightAdjustable());
		equipment.setPivot(row.getPivot());
		equipment.setPurchasedOn(row.getPurchasedOn());
		equipment.setWarrantyUntil(row.getWarrantyUntil());
		equipment.setStatus(row.getStatus().name());
		equipment.setDisposedOn(row.getDisposedOn());
		// 最終確認日は、ファイルのとおり。空なら空のまま（5章の No.7）
		equipment.setLastConfirmedOn(row.getLastConfirmedOn());
		equipment.setNote(emptyToNull(row.getNote()));
		equipment.setCreatedAt(now);
		equipment.setCreatedBy(loginUserId);
		equipment.setUpdatedAt(now);
		equipment.setUpdatedBy(loginUserId);
		try {
			equipmentCriteria.insert(equipment);
		} catch (DuplicateKeyException e) {
			// 確かめたあとに、同じ管理番号の備品が足されていた（5章の No.8）
			if (String.valueOf(e.getMessage()).contains(MANAGEMENT_NO_UNIQUE_KEY)) {
				throw new CsvErrorException(ApiMessages.CSV_ENTRY_ERROR,
						List.of(ErrorItem.ofCsvRow(row.getRowNumber(), row.getManagementNo(), "E00077")));
			}
			throw e;
		}
	}

	private static String emptyToNull(String value) {
		return value.isEmpty() ? null : value;
	}
}

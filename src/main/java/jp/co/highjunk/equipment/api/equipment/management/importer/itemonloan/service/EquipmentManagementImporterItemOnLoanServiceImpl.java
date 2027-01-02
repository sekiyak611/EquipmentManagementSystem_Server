package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.model.EquipmentManagementImporterItemOnLoanRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.validator.EquipmentManagementImporterItemOnLoanValidator;
import jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.validator.EquipmentManagementImporterItemOnLoanValidatorDto;
import jp.co.highjunk.equipment.common.csv.CsvDates;
import jp.co.highjunk.equipment.common.csv.CsvFormatException;
import jp.co.highjunk.equipment.common.csv.CsvReader;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * I-03 の業務の処理の中身（詳細設計 equipment/management/I-03_貸出中のCSV取り込み.md の2.4・4・5・7・8章）。
 * CSV を行に分けて直し、取り込む備品の行を押さえてから、貸出履歴とユーザを読み、
 * Validator で確かめてから、備品の ID の小さい順に loans に足す。備品の行は書き換えない。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementImporterItemOnLoanServiceImpl implements EquipmentManagementImporterItemOnLoanService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementImporterItemOnLoanServiceImpl.class);

	/** 1行目の列の名前と順（画面設計 21.3）。 */
	private static final List<String> HEADER = List.of("管理番号", "借用者", "貸出日", "返却予定日");

	/** 貸出中の行の重複禁止の名前（V1__create_tables.sql） */
	private static final String ACTIVE_LOAN_UNIQUE_KEY = "uk_loans_active_equipment_id";

	private final EquipmentCriteria equipmentCriteria;

	private final LoanCriteria loanCriteria;

	private final UserCriteria userCriteria;

	private final EquipmentManagementImporterItemOnLoanValidator validator;

	private final Clock clock;

	/** READ_COMMITTED：備品の行を押さえるのを待つ間に、ほかの人が確定した貸出を、あとの読みで見るため（8章）。 */
	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public EquipmentManagementImporterItemOnLoanRestOutDto importCsv(EquipmentManagementImporterItemOnLoanServiceInDto serviceInDto) {
		List<EquipmentManagementImporterItemOnLoanValidatorDto.Row> rows = toRows(readTable(serviceInDto.getContent()));
		// 取り込む行がなければ、何も読み書きしない（4章の6）
		if (!rows.isEmpty()) {
			insertAll(rows, serviceInDto.getLoginUserId());
		}

		// 氏名とファイルの中身は出さない（API設計 7章。12章の No.11）
		log.info("今貸出中の情報のCSVを取り込みました（managementNo {}、{}件）",
				rows.stream().map(EquipmentManagementImporterItemOnLoanValidatorDto.Row::getManagementNo).toList(), rows.size());

		return new EquipmentManagementImporterItemOnLoanRestOutDto(rows.size());
	}

	/** 備品の行を押さえ、全部の行を確かめてから、備品の ID の小さい順に足す。 */
	private void insertAll(List<EquipmentManagementImporterItemOnLoanValidatorDto.Row> rows, Long loginUserId) {
		Map<String, Equipment> equipments = lockEquipments(rows);
		List<Loan> loans = loanCriteria.listByEquipmentIds(equipments.values().stream().map(Equipment::getId).toList());
		Set<Long> lentEquipmentIds = loans.stream().filter(loan -> loan.getReturnedOn() == null)
				.map(Loan::getEquipmentId).collect(Collectors.toSet());
		// 前回の返却日は、返却日のうち、いちばん新しい日（12章の No.8）
		Map<Long, LocalDate> previousReturnedOns = loans.stream().filter(loan -> loan.getReturnedOn() != null)
				.collect(Collectors.toMap(Loan::getEquipmentId, Loan::getReturnedOn,
						(left, right) -> left.isAfter(right) ? left : right));
		// 同じ氏名の人が複数いることがあるので、氏名ごとに ID をまとめる
		Map<String, List<Long>> userIdsByName = userCriteria.listAll().stream()
				.collect(Collectors.groupingBy(user -> toNameKey(user.getName()), HashMap::new,
						Collectors.mapping(User::getId, Collectors.toCollection(ArrayList::new))));
		// loans に足し始める前に、借用者の行を全部押さえる（8章）
		lockBorrowers(rows, userIdsByName);

		LocalDateTime now = LocalDateTime.now(clock);
		// 守れなければ、ここで例外になり、何も登録しない
		validator.validateError(new EquipmentManagementImporterItemOnLoanValidatorDto(rows, equipments, lentEquipmentIds,
				previousReturnedOns, userIdsByName, now.toLocalDate()));

		// CSV の行の順ではなく、備品の ID の小さい順に足す（4章の11、8章の「足す順」）。
		// 行の順だと、取り込み中の別の備品の貸出が、デッドロックになることがある（ZPOP-493）
		List<EquipmentManagementImporterItemOnLoanValidatorDto.Row> rowsByEquipmentId = rows.stream()
				.sorted(Comparator.comparing(row -> equipments.get(row.getManagementNo()).getId())).toList();
		for (EquipmentManagementImporterItemOnLoanValidatorDto.Row row : rowsByEquipmentId) {
			insert(row, equipments.get(row.getManagementNo()).getId(),
					userIdsByName.get(row.getBorrowerKey()).get(0), now, loginUserId);
		}
	}

	/**
	 * ファイルの借用者に氏名が当てはまったユーザの行を、ID の小さい順に共有ロックで押さえる。
	 * 読んだあとに削除された人は、氏名ごとのまとまりから除く（4章の9。障害 ZPOP-497）。当てはまる人がいなければ、何も読まない。
	 */
	private void lockBorrowers(List<EquipmentManagementImporterItemOnLoanValidatorDto.Row> rows,
			Map<String, List<Long>> userIdsByName) {
		List<Long> matchedIds = rows.stream().map(EquipmentManagementImporterItemOnLoanValidatorDto.Row::getBorrowerKey)
				.distinct().flatMap(key -> userIdsByName.getOrDefault(key, List.of()).stream()).sorted().toList();
		if (matchedIds.isEmpty()) {
			return;
		}
		Set<Long> deletedIds = new HashSet<>(matchedIds);
		deletedIds.removeAll(userCriteria.listIdsByIdsForShare(matchedIds));
		userIdsByName.values().forEach(ids -> ids.removeAll(deletedIds));
		userIdsByName.values().removeIf(List::isEmpty);
	}

	/**
	 * 行の管理番号の備品（削除されていないもの）を、ID の小さい順に FOR UPDATE で押さえ、管理番号で引けるようにする
	 * （4章の7、8章。common.md 3.23）。このあと使う値は、押さえて読んだもの。
	 */
	private Map<String, Equipment> lockEquipments(List<EquipmentManagementImporterItemOnLoanValidatorDto.Row> rows) {
		List<Long> ids = equipmentCriteria
				.listByManagementNos(rows.stream().map(EquipmentManagementImporterItemOnLoanValidatorDto.Row::getManagementNo)
						.filter(managementNo -> !managementNo.isEmpty()).distinct().toList())
				.stream().map(Equipment::getId).sorted().toList();
		if (ids.isEmpty()) {
			return Map.of();
		}
		return equipmentCriteria.listByIdsForUpdate(ids).stream()
				.collect(Collectors.toMap(Equipment::getManagementNo, Function.identity()));
	}

	/** ファイルを行と値に分け、1行目を確かめる。読めない・1行目が違うときは、file の欄の誤り（E00122）。 */
	private static List<List<String>> readTable(byte[] content) {
		List<List<String>> table;
		try {
			table = CsvReader.read(content);
		} catch (CsvFormatException e) {
			throw wrongHeader();
		}
		if (table.isEmpty() || !HEADER.equals(withoutTrailingEmpty(table.get(0)))) {
			throw wrongHeader();
		}
		return table;
	}

	private static FieldErrorException wrongHeader() {
		return new FieldErrorException("file", "E00122");
	}

	/** 右の空の値を除いた並び（Excel が保存すると、右に空の列が付くことがある）。 */
	private static List<String> withoutTrailingEmpty(List<String> values) {
		int end = values.size();
		while (end > 0 && values.get(end - 1).isEmpty()) {
			end--;
		}
		return values.subList(0, end);
	}

	/** 見出しのあとの行を、値を直して返す。4列の値がすべて空の行は、読み飛ばす（2.4）。 */
	private static List<EquipmentManagementImporterItemOnLoanValidatorDto.Row> toRows(List<List<String>> table) {
		List<EquipmentManagementImporterItemOnLoanValidatorDto.Row> rows = new ArrayList<>();
		for (int i = 1; i < table.size(); i++) {
			List<String> values = table.get(i);
			// 5列目より右の値は見ない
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

	/** 前後の空白を取った4個の値（HEADER の順）を、1行の形にする。読めない日付は、null にする（誤りは Validator が返す）。 */
	private static EquipmentManagementImporterItemOnLoanValidatorDto.Row toRow(int rowNumber, List<String> values) {
		return EquipmentManagementImporterItemOnLoanValidatorDto.Row.builder()
				.rowNumber(rowNumber)
				.managementNo(values.get(0))
				.borrowerKey(toNameKey(values.get(1)))
				.lentOnText(values.get(2))
				.lentOn(CsvDates.parse(values.get(2)))
				.dueOnText(values.get(3))
				.dueOn(CsvDates.parse(values.get(3)))
				.build();
	}

	/** 氏名を照らし合わせるための形：空白（半角・全角の空白、タブ、改行）をすべて取り除く（2.4・6.3）。 */
	private static String toNameKey(String name) {
		return name.codePoints().filter(c -> !Character.isWhitespace(c))
				.collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
	}

	/** 1行を loans に足す。返却日とメモは空、version はテーブルの初期値（0）。 */
	private void insert(EquipmentManagementImporterItemOnLoanValidatorDto.Row row, Long equipmentId, Long userId, LocalDateTime now,
			Long loginUserId) {
		Loan loan = new Loan();
		loan.setEquipmentId(equipmentId);
		loan.setUserId(userId);
		loan.setLentOn(row.getLentOn());
		loan.setDueOn(row.getDueOn());
		loan.setCreatedAt(now);
		loan.setCreatedBy(loginUserId);
		loan.setUpdatedAt(now);
		loan.setUpdatedBy(loginUserId);
		try {
			loanCriteria.insert(loan);
		} catch (DuplicateKeyException e) {
			// 備品の行を押さえているので起きないはず。想定していない経路への備え（5章の No.8）
			if (String.valueOf(e.getMessage()).contains(ACTIVE_LOAN_UNIQUE_KEY)) {
				throw new CsvErrorException(ApiMessages.CSV_ENTRY_ERROR,
						List.of(ErrorItem.ofCsvRow(row.getRowNumber(), row.getManagementNo(), "E00021")));
			}
			throw e;
		}
	}
}

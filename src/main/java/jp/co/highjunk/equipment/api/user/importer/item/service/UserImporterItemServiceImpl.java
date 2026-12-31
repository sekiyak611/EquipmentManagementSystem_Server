package jp.co.highjunk.equipment.api.user.importer.item.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.user.importer.item.model.UserImporterItemRestOutDto;
import jp.co.highjunk.equipment.api.user.importer.item.validator.UserImporterItemValidator;
import jp.co.highjunk.equipment.api.user.importer.item.validator.UserImporterItemValidatorDto;
import jp.co.highjunk.equipment.common.csv.CsvFormatException;
import jp.co.highjunk.equipment.common.csv.CsvReader;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import jp.co.highjunk.equipment.common.validation.UserChecks;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * I-01 の業務の処理の中身（詳細設計 user/I-01_ユーザのCSV取り込み.md の2.4・4・5・7・8章）。
 * CSV を行に分けて直し、権限の行を押さえてから、使われているユーザID・メールアドレスを読み、
 * Validator で確かめてから、行の順に users に足す。
 */
@Service
@RequiredArgsConstructor
public class UserImporterItemServiceImpl implements UserImporterItemService {

	private static final Logger log = LoggerFactory.getLogger(UserImporterItemServiceImpl.class);

	/** 1行目の列の名前と順（画面設計 21.1）。 */
	private static final List<String> HEADER = List.of("ユーザID", "氏名", "メールアドレス", "権限");

	private static final int USER_CODE_COLUMN = 0;

	private static final int NAME_COLUMN = 1;

	private static final int EMAIL_COLUMN = 2;

	private static final int ROLE_NAME_COLUMN = 3;

	private final UserCriteria userCriteria;

	private final RoleCriteria roleCriteria;

	private final UserImporterItemValidator validator;

	private final Clock clock;

	/** READ_COMMITTED：権限の行を押さえるのを待つ間に、ほかの人が確定した権限・ユーザを、あとの読みで見るため（8章）。 */
	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public UserImporterItemRestOutDto importCsv(UserImporterItemServiceInDto serviceInDto) {
		List<UserImporterItemValidatorDto.Row> rows = toRows(readTable(serviceInDto.getContent()));

		Role defaultRole = lockDefaultRole();
		Map<String, Long> roleIds = lockOtherRoles(defaultRole);

		Set<String> usedUserCodes = userCriteria
				.listByUserCodes(rows.stream().map(UserImporterItemValidatorDto.Row::getUserCode)
						.filter(userCode -> !userCode.isEmpty()).distinct().toList())
				.stream().map(User::getUserCode).collect(Collectors.toSet());
		Set<String> usedEmails = userCriteria
				.listByEmails(rows.stream().map(UserImporterItemValidatorDto.Row::getEmail)
						.filter(email -> !email.isEmpty()).distinct().toList())
				.stream().map(User::getEmail).collect(Collectors.toSet());

		// 守れなければ、ここで例外になり、何も登録しない
		validator.validateError(new UserImporterItemValidatorDto(rows, serviceInDto.isRoleManager(), usedUserCodes,
				usedEmails, roleIds.keySet()));

		LocalDateTime now = LocalDateTime.now(clock);
		List<String> created = new ArrayList<>();
		for (UserImporterItemValidatorDto.Row row : rows) {
			// 権限を選べない人の取り込みと、権限の列が空の行は、一般社員（5章の No.4）
			Long roleId = !serviceInDto.isRoleManager() || row.getRoleName().isEmpty() ? defaultRole.getId()
					: roleIds.get(row.getRoleName());
			insert(row, roleId, now, serviceInDto.getLoginUserId());
			created.add(row.getUserCode() + "=" + roleId);
		}

		// 氏名・メールアドレス・ファイルの中身は出さない（API設計 7章。12章の No.13）
		log.info("ユーザのCSVを取り込みました（userCode=roleId {}、{}件）", created, created.size());

		return new UserImporterItemRestOutDto(created.size());
	}

	/** ファイルを行と値に分け、1行目を確かめる。読めない・1行目が違うときは、file の欄の誤り（E00100）。 */
	private List<List<String>> readTable(byte[] content) {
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
		return new FieldErrorException("file", "E00100");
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
	private static List<UserImporterItemValidatorDto.Row> toRows(List<List<String>> table) {
		List<UserImporterItemValidatorDto.Row> rows = new ArrayList<>();
		for (int i = 1; i < table.size(); i++) {
			List<String> values = table.get(i);
			if (values.stream().allMatch(String::isBlank)) {
				continue;
			}
			// 行番号は、見出しを1行目として数える
			rows.add(new UserImporterItemValidatorDto.Row(i + 1, column(values, USER_CODE_COLUMN),
					column(values, NAME_COLUMN), column(values, EMAIL_COLUMN).toLowerCase(Locale.ROOT),
					column(values, ROLE_NAME_COLUMN)));
		}
		return rows;
	}

	/** 前後の空白を取った値。列が足りない行は、足りない列を空とみなす。 */
	private static String column(List<String> values, int index) {
		return index < values.size() ? TextInputs.strip(values.get(index)) : "";
	}

	/**
	 * 一般社員の権限の行（順番の行）を、FOR UPDATE で最初に押さえる（8章。H-04・H-05 と同じ順番の行）。
	 * 一般社員の権限がないのは、最初のデータが壊れているときだけ（500）。
	 */
	private Role lockDefaultRole() {
		Role defaultRole = roleCriteria.findDefault();
		if (defaultRole == null || roleCriteria.findIdByIdForUpdate(defaultRole.getId()) == null) {
			throw new IllegalStateException("一般社員の権限がありません");
		}
		return defaultRole;
	}

	/**
	 * ほかの削除されていない権限の行も、ID の小さい順に FOR UPDATE で押さえ、名前から ID を引けるようにする（8章）。
	 * 足している間に G-03 が同時に動いても、輪（デッドロック）にならないようにするため。
	 */
	private Map<String, Long> lockOtherRoles(Role defaultRole) {
		Map<String, Long> roleIds = new HashMap<>();
		for (Role role : roleCriteria.listAllOrdered()) {
			if (!role.getId().equals(defaultRole.getId()) && roleCriteria.findIdByIdForUpdate(role.getId()) == null) {
				continue;
			}
			roleIds.put(role.getName(), role.getId());
		}
		return roleIds;
	}

	/** 1行を users に足す。パスワードは入れない（5章の No.5・6）。 */
	private void insert(UserImporterItemValidatorDto.Row row, Long roleId, LocalDateTime now, Long loginUserId) {
		User user = new User();
		user.setUserCode(row.getUserCode());
		user.setName(row.getName());
		user.setEmail(row.getEmail());
		user.setRoleId(roleId);
		user.setCreatedAt(now);
		user.setCreatedBy(loginUserId);
		user.setUpdatedAt(now);
		user.setUpdatedBy(loginUserId);
		try {
			userCriteria.insert(user);
		} catch (DuplicateKeyException e) {
			// 確かめたあとに、ほかの人が同じユーザID・メールアドレスで先に登録していた（5章の No.7）
			throw toRowError(row.getRowNumber(), e);
		}
	}

	/** 重複禁止に当たった例外を、その行の行のエラーにする。どの重複禁止か見分けられなければ、そのまま返す（500）。 */
	private static RuntimeException toRowError(int rowNumber, DuplicateKeyException e) {
		RuntimeException converted = UserChecks.duplicateKeyToFieldError(e);
		if (!(converted instanceof FieldErrorException fieldError)) {
			return converted;
		}
		return new CsvErrorException(ApiMessages.CSV_ENTRY_ERROR, fieldError.getErrors().stream()
				.map(error -> ErrorItem.ofCsvRow(rowNumber, null, error.message())).toList());
	}
}

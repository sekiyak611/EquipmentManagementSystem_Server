package jp.co.highjunk.equipment.api.user.importer.item.validator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.CsvErrorException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.validation.UserCodeNotDuplicated;
import jp.co.highjunk.equipment.common.validation.UserEmailNotDuplicated;
import lombok.RequiredArgsConstructor;

/**
 * I-01 の行ごとのチェック（詳細設計 user/I-01_ユーザのCSV取り込み.md の6.2）。
 * ServiceImpl が権限の行を押さえて読んだ値を見て確かめるので、ServiceInDto のチェックではなく Validator で行う。読むだけ。
 */
@Component
@RequiredArgsConstructor
public class UserImporterItemValidator {

	/** 1つの列に誤りがいくつもあるときに、返す順（6.2 の表）。 */
	private static final List<String> FORM_ORDER = List.of(
			UserImporterItemValidatorDto.Row.USER_CODE_REQUIRED,
			UserImporterItemValidatorDto.Row.USER_CODE_TOO_LONG,
			UserImporterItemValidatorDto.Row.USER_CODE_NOT_ALNUM,
			UserImporterItemValidatorDto.Row.NAME_REQUIRED,
			UserImporterItemValidatorDto.Row.NAME_TOO_LONG,
			UserImporterItemValidatorDto.Row.EMAIL_REQUIRED,
			UserImporterItemValidatorDto.Row.EMAIL_WRONG_FORM);

	private final Validator beanValidator;

	/**
	 * 全部の行を確かめ、誤りを、行番号の順（同じ行は ユーザID → 氏名 → メールアドレス → 権限）にすべて集めて返す。
	 *
	 * @throws CsvErrorException 1件でも誤りがある（400）
	 */
	public void validateError(UserImporterItemValidatorDto validatorDto) {
		Map<String, Long> userCodeCounts = count(validatorDto, UserImporterItemValidatorDto.Row::getUserCode);
		Map<String, Long> emailCounts = count(validatorDto, UserImporterItemValidatorDto.Row::getEmail);

		List<ErrorItem> errors = new ArrayList<>();
		for (UserImporterItemValidatorDto.Row row : validatorDto.getRows()) {
			List<String> messages = new ArrayList<>();

			// ユーザID。形の誤り（空を含む）があれば、重なりは確かめない
			List<String> userCodeErrors = formErrors(row, "userCode");
			messages.addAll(userCodeErrors);
			if (userCodeErrors.isEmpty()) {
				addDuplicates(messages, row.getUserCode(), userCodeCounts, validatorDto.getUsedUserCodes(), "E00101",
						UserCodeNotDuplicated.MESSAGE);
			}

			messages.addAll(formErrors(row, "name"));

			List<String> emailErrors = formErrors(row, "email");
			messages.addAll(emailErrors);
			if (emailErrors.isEmpty()) {
				addDuplicates(messages, row.getEmail(), emailCounts, validatorDto.getUsedEmails(), "E00102",
						UserEmailNotDuplicated.MESSAGE);
			}

			// 権限を選べない人の取り込みは、権限の列を見ない
			if (validatorDto.isRoleManager() && !row.getRoleName().isEmpty()
					&& !validatorDto.getRoleNames().contains(row.getRoleName())) {
				messages.add("E00103");
			}

			messages.forEach(message -> errors.add(ErrorItem.ofCsvRow(row.getRowNumber(), null, message)));
		}
		if (!errors.isEmpty()) {
			throw new CsvErrorException(ApiMessages.CSV_ENTRY_ERROR, errors);
		}
	}

	private static Map<String, Long> count(UserImporterItemValidatorDto validatorDto,
			Function<UserImporterItemValidatorDto.Row, String> column) {
		return validatorDto.getRows().stream().map(column)
				.collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
	}

	/** 列の形の誤り。Bean Validation の結果は順番が決まらないので、表の順に並べる。同じ文は1件にまとめる。 */
	private List<String> formErrors(UserImporterItemValidatorDto.Row row, String property) {
		Set<String> messages = beanValidator.validateProperty(row, property).stream()
				.map(ConstraintViolation::getMessage)
				.collect(Collectors.toSet());
		return FORM_ORDER.stream().filter(messages::contains).distinct().toList();
	}

	/** ファイルの中の重なりと、削除されていないユーザとの重なり。両方当てはまれば、両方出す。 */
	private static void addDuplicates(List<String> messages, String value, Map<String, Long> counts, Set<String> used,
			String duplicatedInFile, String alreadyUsed) {
		if (counts.get(value) > 1) {
			messages.add(duplicatedInFile);
		}
		if (used.contains(value)) {
			messages.add(alreadyUsed);
		}
	}
}

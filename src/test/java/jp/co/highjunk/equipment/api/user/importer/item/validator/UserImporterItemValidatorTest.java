package jp.co.highjunk.equipment.api.user.importer.item.validator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import jp.co.highjunk.equipment.common.error.CsvErrorException;

/**
 * I-01 の CSV の行のチェック（詳細設計 user/I-01_ユーザのCSV取り込み.md の5章・6.2）のテスト（テスト方針 3章）。
 * データベースは使わない。E001xx はエラーのコードで、返すときに errormessage.properties の文になる（文は API のテストで確かめる）。
 */
@DisplayName("UserImporterItemValidator")
class UserImporterItemValidatorTest {

	private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();

	UserImporterItemValidator validator = new UserImporterItemValidator(FACTORY.getValidator());

	@AfterAll
	static void close() {
		FACTORY.close();
	}

	@Test
	@DisplayName("誤りのない行（境目：ユーザID 30文字・氏名 50文字・メールアドレス 254文字、権限が空・ある名前）：何も起きない")
	void valid() {
		String email254 = "a".repeat(64) + "@" + ("b".repeat(60) + ".").repeat(3) + "cc.com";
		assertThat(email254).hasSize(254);

		assertThatCode(() -> validator.validateError(dto(true, Set.of(), Set.of(),
				row(2, "A".repeat(30), "あ".repeat(50), email254, ""),
				row(3, "a1", "鈴木", "b@example.com", "総務")))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("行がない：何も起きない")
	void noRows() {
		assertThatCode(() -> validator.validateError(dto(true, Set.of(), Set.of()))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("空：ユーザID・氏名・メールアドレスは「入力してください」。空どうしは重なりにしない")
	void required() {
		assertThat(errors(dto(true, Set.of(), Set.of(), row(2, "", "", "", ""), row(3, "", "", "", ""))))
				.containsExactly(
						"2:ユーザIDを入力してください", "2:氏名を入力してください", "2:メールアドレスを入力してください",
						"3:ユーザIDを入力してください", "3:氏名を入力してください", "3:メールアドレスを入力してください");
	}

	@Test
	@DisplayName("長すぎる・形が違う：ユーザID 31文字と英数字でない文字は両方、氏名 51文字、メールアドレスは形と長さの両方でも1件")
	void formErrors() {
		assertThat(errors(dto(true, Set.of(), Set.of(),
				row(2, "A".repeat(30) + "-", "あ".repeat(51), "a".repeat(260), ""))))
				.containsExactly("2:ユーザIDは30文字以内で入力してください", "2:ユーザIDは半角の英数字で入力してください",
						"2:氏名は50文字以内で入力してください", "2:メールアドレスの形が正しくありません");
	}

	@Test
	@DisplayName("ファイルの中の重なり（E00101・E00102）と、使われている値の両方なら、当てはまる行のすべてに両方出す")
	void duplicates() {
		assertThat(errors(dto(true, Set.of("a1"), Set.of("a@example.com"),
				row(2, "a1", "山田", "a@example.com", ""), row(4, "a1", "鈴木", "a@example.com", ""))))
				.containsExactly(
						"2:E00101", "2:このユーザIDはすでに使われています", "2:E00102", "2:このメールアドレスはすでに使われています",
						"4:E00101", "4:このユーザIDはすでに使われています", "4:E00102", "4:このメールアドレスはすでに使われています");
	}

	@Test
	@DisplayName("ユーザIDは、大文字と小文字が違えば重ならない")
	void userCodeIsCaseSensitive() {
		assertThatCode(() -> validator.validateError(dto(true, Set.of("A1"), Set.of(),
				row(2, "a1", "山田", "a@example.com", ""), row(3, "b1", "鈴木", "b@example.com", ""),
				row(4, "B1", "佐藤", "c@example.com", "")))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("権限を選べる人：ない名前は E00103（大文字と小文字が違う名前も）")
	void unknownRole() {
		assertThat(errors(dto(true, Set.of(), Set.of(),
				row(2, "a1", "山田", "a@example.com", "ない"), row(3, "a2", "鈴木", "b@example.com", "sales"))))
				.containsExactly("2:E00103", "3:E00103");
	}

	@Test
	@DisplayName("権限を選べない人：権限の列を見ない")
	void roleIsIgnoredWithoutPermission() {
		assertThatCode(() -> validator.validateError(dto(false, Set.of(), Set.of(),
				row(2, "a1", "山田", "a@example.com", "ない")))).doesNotThrowAnyException();
	}

	private static UserImporterItemValidatorDto dto(boolean roleManager, Set<String> usedUserCodes,
			Set<String> usedEmails, UserImporterItemValidatorDto.Row... rows) {
		return new UserImporterItemValidatorDto(Arrays.asList(rows), roleManager, usedUserCodes, usedEmails,
				Set.of("総務", "Sales"));
	}

	private static UserImporterItemValidatorDto.Row row(int number, String userCode, String name, String email,
			String roleName) {
		return new UserImporterItemValidatorDto.Row(number, userCode, name, email, roleName);
	}

	/** 返る誤りを、順番のまま「行番号:文」にする。 */
	private List<String> errors(UserImporterItemValidatorDto dto) {
		CsvErrorException e = catchThrowableOfType(CsvErrorException.class, () -> validator.validateError(dto));
		return e.getErrors().stream().map(error -> error.row() + ":" + error.message()).toList();
	}
}

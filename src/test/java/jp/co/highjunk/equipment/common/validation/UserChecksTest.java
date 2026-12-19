package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder.First;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ユーザのチェック（UserExists・UserCodeNotDuplicated・UserEmailNotDuplicated・UserChecks）のテスト。
 * 期待する結果の根拠は、詳細設計 user/G-02（12章 No.2）・G-03（6章 No.9・10、12章 No.8）、画面設計 18章の文、データ設計 5.1・2章。
 * ServiceInDtoChecker 経由で、DB を使って確かめる（G-02・G-03 の ServiceInDto と同じ付け方をしたテスト用の入れ物を使う）。
 * 書き込みは、テストが終わるたびに元に戻す（@Transactional）。
 * 最初からある行：最初の総務（A00001・admin@example.com）、開発用のユーザ（S00001・soumu@example.com、E00001・ippan@example.com）。
 */
@SpringBootTest
@Transactional
@DisplayName("ユーザのチェック（common.validation）")
class UserChecksTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 19, 10, 0, 0);

	@Autowired
	ServiceInDtoChecker checker;

	@Autowired
	JdbcTemplate jdbc;

	@Nested
	@DisplayName("UserExists（G-02。削除されていないユーザを指しているか）")
	class Exists {

		@Test
		@DisplayName("いるユーザのID：守れている（何も起きない）")
		void exists() {
			assertThatCode(() -> checker.check(new ExistsDto(userId("soumu@example.com")))).doesNotThrowAnyException();
		}

		@Test
		@DisplayName("いないID：404（NotFoundException）。0・負の数も同じ")
		void notFound() {
			for (long id : new long[] { 999_999_999L, 0L, -1L }) {
				assertThatThrownBy(() -> checker.check(new ExistsDto(id))).isInstanceOf(NotFoundException.class);
			}
		}

		@Test
		@DisplayName("削除済みのユーザのID：404（NotFoundException）")
		void deleted() {
			long id = insertUser("D00001", "deleted@example.com", NOW);

			assertThatThrownBy(() -> checker.check(new ExistsDto(id))).isInstanceOf(NotFoundException.class);
		}

		@Test
		@DisplayName("null は確かめない（守れている扱い）")
		void nullIsSkipped() {
			assertThatCode(() -> checker.check(new ExistsDto(null))).doesNotThrowAnyException();
		}
	}

	@Nested
	@DisplayName("UserCodeNotDuplicated（G-03。ユーザIDが削除されていないユーザと重ならないか）")
	class UserCodeNotDuplicatedTest {

		@Test
		@DisplayName("まだ使われていないユーザID：守れている（何も起きない）")
		void unused() {
			assertThatCode(() -> checker.check(new CodeDto("N12345"))).doesNotThrowAnyException();
		}

		@Test
		@DisplayName("使われているユーザID：入力欄 userCode のエラー（400。文は「このユーザIDはすでに使われています」）")
		void duplicated() {
			assertThatThrownBy(() -> checker.check(new CodeDto("S00001")))
					.isInstanceOfSatisfying(FieldErrorException.class, e -> {
						assertThat(e.getStatus().value()).isEqualTo(400);
						assertThat(e.getErrors()).containsExactly(ErrorItem.ofField("userCode", "このユーザIDはすでに使われています"));
					});
		}

		@Test
		@DisplayName("大文字と小文字は別のID：S00001 があっても s00001 は通る。大文字小文字だけ違う A12345 と a12345 も別")
		void caseSensitive() {
			insertUser("A12345", "upper@example.com", null);

			assertThatCode(() -> checker.check(new CodeDto("s00001"))).doesNotThrowAnyException();
			assertThatCode(() -> checker.check(new CodeDto("a12345"))).doesNotThrowAnyException();
			assertThatThrownBy(() -> checker.check(new CodeDto("A12345"))).isInstanceOf(FieldErrorException.class);
		}

		@Test
		@DisplayName("削除済みのユーザのユーザIDは使い直せる")
		void deletedCanBeReused() {
			insertUser("R12345", "gone@example.com", NOW);

			assertThatCode(() -> checker.check(new CodeDto("R12345"))).doesNotThrowAnyException();
		}

		@Test
		@DisplayName("null は確かめない（守れている扱い）")
		void nullIsSkipped() {
			assertThatCode(() -> checker.check(new CodeDto(null))).doesNotThrowAnyException();
		}
	}

	@Nested
	@DisplayName("UserEmailNotDuplicated（G-03。メールアドレスが削除されていないユーザと重ならないか）")
	class UserEmailNotDuplicatedTest {

		@Test
		@DisplayName("まだ使われていないメールアドレス：守れている（何も起きない）")
		void unused() {
			assertThatCode(() -> checker.check(new EmailDto("new@example.com"))).doesNotThrowAnyException();
		}

		@Test
		@DisplayName("使われているメールアドレス：入力欄 email のエラー（400。文は「このメールアドレスはすでに使われています」）")
		void duplicated() {
			assertThatThrownBy(() -> checker.check(new EmailDto("soumu@example.com")))
					.isInstanceOfSatisfying(FieldErrorException.class, e -> {
						assertThat(e.getStatus().value()).isEqualTo(400);
						assertThat(e.getErrors())
								.containsExactly(ErrorItem.ofField("email", "このメールアドレスはすでに使われています"));
					});
		}

		@Test
		@DisplayName("大文字と小文字は照合順序で別扱い（小文字にそろえるのは、呼ぶ側の RestInDto の役目。このチェックは直さない）")
		void caseIsNotFolded() {
			assertThatCode(() -> checker.check(new EmailDto("Soumu@Example.com"))).doesNotThrowAnyException();
		}

		@Test
		@DisplayName("削除済みのユーザのメールアドレスは使い直せる")
		void deletedCanBeReused() {
			insertUser("R12346", "gone2@example.com", NOW);

			assertThatCode(() -> checker.check(new EmailDto("gone2@example.com"))).doesNotThrowAnyException();
		}

		@Test
		@DisplayName("null は確かめない（守れている扱い）")
		void nullIsSkipped() {
			assertThatCode(() -> checker.check(new EmailDto(null))).doesNotThrowAnyException();
		}
	}

	@Nested
	@DisplayName("ユーザIDとメールアドレスが両方重なる：errors に ServiceInDto の項目の順（userCode・email）で入る")
	class BothDuplicated {

		@Test
		@DisplayName("両方重なったら、2つの入力欄のエラーを返す")
		void both() {
			assertThatThrownBy(() -> checker.check(new BothDto("S00001", "soumu@example.com")))
					.isInstanceOfSatisfying(FieldErrorException.class,
							e -> assertThat(e.getErrors()).containsExactly(
									ErrorItem.ofField("userCode", "このユーザIDはすでに使われています"),
									ErrorItem.ofField("email", "このメールアドレスはすでに使われています")));
		}
	}

	@Nested
	@DisplayName("UserChecks#duplicateKeyToFieldError（同時に登録されて、重複禁止に当たったとき）")
	class DuplicateKey {

		@Test
		@DisplayName("ユーザIDの重複禁止（uk_users_user_code_active）：入力欄 userCode のエラーに変える")
		void userCode() {
			RuntimeException result = UserChecks.duplicateKeyToFieldError(new DuplicateKeyException(
					"Duplicate entry 'A12345' for key 'users.uk_users_user_code_active'"));

			assertThat(result).isInstanceOfSatisfying(FieldErrorException.class, e -> assertThat(e.getErrors())
					.containsExactly(ErrorItem.ofField("userCode", "このユーザIDはすでに使われています")));
		}

		@Test
		@DisplayName("メールアドレスの重複禁止（uk_users_email_active）：入力欄 email のエラーに変える")
		void email() {
			RuntimeException result = UserChecks.duplicateKeyToFieldError(new DuplicateKeyException(
					"Duplicate entry 'a@example.com' for key 'users.uk_users_email_active'"));

			assertThat(result).isInstanceOfSatisfying(FieldErrorException.class, e -> assertThat(e.getErrors())
					.containsExactly(ErrorItem.ofField("email", "このメールアドレスはすでに使われています")));
		}

		@Test
		@DisplayName("本物の重複禁止の例外（同じユーザIDで2回 INSERT）：入力欄 userCode のエラーに変える（制約の名前が例外の文に入っていること）")
		void realUserCodeKey() {
			insertUser("K12345", "real1@example.com", null);
			DuplicateKeyException thrown = catchDuplicateKey(() -> insertUser("K12345", "real2@example.com", null));

			assertThat(UserChecks.duplicateKeyToFieldError(thrown)).isInstanceOfSatisfying(FieldErrorException.class,
					e -> assertThat(e.getErrors())
							.containsExactly(ErrorItem.ofField("userCode", "このユーザIDはすでに使われています")));
		}

		@Test
		@DisplayName("本物の重複禁止の例外（同じメールアドレスで2回 INSERT）：入力欄 email のエラーに変える")
		void realEmailKey() {
			insertUser("K12346", "samemail@example.com", null);
			DuplicateKeyException thrown = catchDuplicateKey(() -> insertUser("K12347", "samemail@example.com", null));

			assertThat(UserChecks.duplicateKeyToFieldError(thrown)).isInstanceOfSatisfying(FieldErrorException.class,
					e -> assertThat(e.getErrors())
							.containsExactly(ErrorItem.ofField("email", "このメールアドレスはすでに使われています")));
		}

		@Test
		@DisplayName("見分けられない重複禁止（ほかのテーブルなど）：受け取った例外をそのまま返す（500 になる）")
		void unknown() {
			DuplicateKeyException original = new DuplicateKeyException(
					"Duplicate entry 'x' for key 'categories.uk_categories_name_active'");

			assertThat(UserChecks.duplicateKeyToFieldError(original)).isSameAs(original);
		}
	}

	private static DuplicateKeyException catchDuplicateKey(Runnable action) {
		try {
			action.run();
		} catch (DuplicateKeyException e) {
			return e;
		}
		throw new AssertionError("重複禁止に当たるはずの INSERT が、通ってしまった");
	}

	private long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	private long insertUser(String userCode, String email, LocalDateTime deletedAt) {
		long roleId = jdbc.queryForObject("SELECT id FROM roles WHERE name = '一般社員'", Long.class);
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, deleted_at, created_at, updated_at)"
				+ " VALUES (?, '山田 太郎', ?, ?, ?, ?, ?)", userCode, email, roleId, deletedAt, NOW, NOW);
		return userId(email);
	}

	@Getter
	@AllArgsConstructor
	static class ExistsDto {

		@UserExists(groups = First.class, payload = ServiceErrorType.NotFound.class)
		private Long id;
	}

	@Getter
	@AllArgsConstructor
	static class CodeDto {

		@UserCodeNotDuplicated
		private String userCode;
	}

	@Getter
	@AllArgsConstructor
	static class EmailDto {

		@UserEmailNotDuplicated
		private String email;
	}

	@Getter
	@AllArgsConstructor
	static class BothDto {

		@UserCodeNotDuplicated
		private String userCode;

		@UserEmailNotDuplicated
		private String email;
	}
}

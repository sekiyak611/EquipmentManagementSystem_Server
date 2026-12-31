package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

/** {@link CsvFile}（詳細設計 common.md 3.25、E-02 の6.1）のテスト。文は、メッセージ一覧の E00045〜E00047。 */
@SpringBootTest
@DisplayName("アップロードする CSV のファイルのチェック（@CsvFile）")
class CsvFileCheckTest {

	private static final int ONE_MB = 1024 * 1024;

	@Autowired
	Validator validator;

	static class Form {

		@CsvFile
		MultipartFile file;

		Form(MultipartFile file) {
			this.file = file;
		}
	}

	private List<String> messages(MultipartFile file) {
		return validator.validate(new Form(file)).stream().map(ConstraintViolation::getMessage).toList();
	}

	private static MultipartFile file(String name, int size) {
		return new MockMultipartFile("file", name, "text/csv", new byte[size]);
	}

	@ParameterizedTest
	@CsvSource({ "a.csv", "A.CSV", "確認日.Csv" })
	@DisplayName("拡張子が .csv（大文字でもよい）なら通る")
	void csv(String name) {
		assertThat(messages(file(name, 10))).isEmpty();
	}

	@Test
	@DisplayName("中身が空のファイルは、ここでは通る（読む API が、形が違うと返す）")
	void emptyContent() {
		assertThat(messages(file("a.csv", 0))).isEmpty();
	}

	@Test
	@DisplayName("ファイルがない・ファイル名が空：E00045")
	void notSelected() {
		assertThat(messages(null)).containsExactly("ファイルを選んでください");
		assertThat(messages(file("", 0))).containsExactly("ファイルを選んでください");
	}

	@ParameterizedTest
	@CsvSource({ "a.txt", "a.csv.xlsx", "csv", "a_csv" })
	@DisplayName("拡張子が .csv でない：E00046（大きすぎても、こちらを返す）")
	void notCsv(String name) {
		assertThat(messages(file(name, ONE_MB + 1))).containsExactly("CSVファイルを選んでください");
	}

	@Test
	@DisplayName("大きさは 1MB ちょうどまで。1バイトでも超えると E00047")
	void size() {
		assertThat(messages(file("a.csv", ONE_MB))).isEmpty();
		assertThat(messages(file("a.csv", ONE_MB + 1))).containsExactly("ファイルが大きすぎます（1MBまで）");
	}
}

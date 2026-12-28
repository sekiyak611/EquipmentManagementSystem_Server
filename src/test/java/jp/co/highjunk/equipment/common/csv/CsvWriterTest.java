package jp.co.highjunk.equipment.common.csv;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CsvWriter のテスト（部品。データベースは使わない）。
 */
@DisplayName("CsvWriter")
class CsvWriterTest {

	/** 見出しが「h」、値が1つだけのファイルを作り、値の行（改行を除く）を返す。 */
	private static String fieldOf(String value) {
		String csv = new String(CsvWriter.write(List.of("h"), List.of(Arrays.asList(value))), StandardCharsets.UTF_8);
		return csv.substring("\uFEFFh\r\n".length(), csv.length() - "\r\n".length());
	}

	@Test
	@DisplayName("UTF-8 で、先頭に BOM。カンマ区切りで、改行は CRLF（最後の行の後ろにも）")
	void writesBomCommasAndCrlf() {
		byte[] bytes = CsvWriter.write(
				List.of("管理番号", "種別", "確認日"),
				List.of(List.of("D001", "デスクトップPC", ""), List.of("E015", "モニター", "")));

		assertThat(bytes).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
		assertThat(new String(bytes, StandardCharsets.UTF_8))
				.isEqualTo("\uFEFF管理番号,種別,確認日\r\nD001,デスクトップPC,\r\nE015,モニター,\r\n");
	}

	@Test
	@DisplayName("行が0件なら、見出しの行だけ")
	void writesHeaderOnlyWhenNoRows() {
		assertThat(new String(CsvWriter.write(List.of("a", "b"), List.of()), StandardCharsets.UTF_8))
				.isEqualTo("\uFEFFa,b\r\n");
	}

	@Test
	@DisplayName("見出しの値にも、数式の無害化と引用符を当てる")
	void appliesSameRulesToHeader() {
		assertThat(new String(CsvWriter.write(List.of("=h", "a,b"), List.of()), StandardCharsets.UTF_8))
				.isEqualTo("\uFEFF'=h,\"a,b\"\r\n");
	}

	@Test
	@DisplayName("null の値は、空にする")
	void writesNullAsEmpty() {
		assertThat(fieldOf(null)).isEmpty();
	}

	@Test
	@DisplayName("カンマ・\"・改行があるときだけ \" で囲み、中の \" は2つにする")
	void quotesOnlyWhenNeeded() {
		assertThat(fieldOf("EV2485, 24型")).isEqualTo("\"EV2485, 24型\"");
		assertThat(fieldOf("24\"型")).isEqualTo("\"24\"\"型\"");
		assertThat(fieldOf("a\nb")).isEqualTo("\"a\nb\"");
		assertThat(fieldOf("a\rb")).isEqualTo("\"a\rb\"");
		assertThat(fieldOf("OptiPlex 7010")).isEqualTo("OptiPlex 7010");
		assertThat(fieldOf("2026/11/02")).isEqualTo("2026/11/02");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', value = {
			"=1+1   | '=1+1",
			"+81    | '+81",
			"-1     | '-1",
			"@SUM   | '@SUM",
			"'=1    | ''=1",
			"''@x   | '''@x",
	})
	@DisplayName("= + - @ で始まる値は、先頭に ' を足す（もともと ' が続く値にも、1つ足す）")
	void neutralizesFormulas(String value, String expected) {
		assertThat(fieldOf(value)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "E-015", "a=1", "user@example.com", "'abc", "＝1", "＋1", "－1", "＠x" })
	@DisplayName("途中の記号、' だけで始まる値、全角の記号には、何も足さない")
	void leavesOtherValuesAsIs(String value) {
		assertThat(fieldOf(value)).isEqualTo(value);
	}

	@Test
	@DisplayName("' を足してから、\" で囲む")
	void neutralizesBeforeQuoting() {
		assertThat(fieldOf("=A1,B1")).isEqualTo("\"'=A1,B1\"");
	}
}

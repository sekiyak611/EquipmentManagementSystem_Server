package jp.co.highjunk.equipment.common.csv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CsvReader（詳細設計 common.md 3.25、E-02 の2.4）のテスト。 */
@DisplayName("CSV を読む部品（CsvReader）")
class CsvReaderTest {

	private static final Charset CP932 = Charset.forName("windows-31j");

	private static List<List<String>> read(String text) {
		return CsvReader.read(text.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	@DisplayName("UTF-8：カンマで値に分け、CRLF・LF・CR のどれでも行に分ける。最後の改行は行を増やさない")
	void linesAndValues() {
		assertThat(read("a,b\r\nc,d\ne,f\rg,h\r\n")).containsExactly(
				List.of("a", "b"), List.of("c", "d"), List.of("e", "f"), List.of("g", "h"));
		assertThat(read("a,b")).containsExactly(List.of("a", "b"));
		// 最後の行が、改行なしで , で終わっていても、空の値を落とさない
		assertThat(read("a,")).containsExactly(List.of("a", ""));
	}

	@Test
	@DisplayName("空の値と空の行は、そのまま返す（行番号がずれない）")
	void emptyValuesAndRows() {
		assertThat(read(",a,\r\n\r\n,,\r\nb")).containsExactly(
				List.of("", "a", ""), List.of(""), List.of("", "", ""), List.of("b"));
	}

	@Test
	@DisplayName("\" で囲んだ値の中のカンマ・改行は値の一部。\"\" は \" 1つ")
	void quoted() {
		assertThat(read("\"a,1\",\"b\r\nc\",\"d\"\"e\",\"\"\r\n\"\"")).containsExactly(
				List.of("a,1", "b\r\nc", "d\"e", ""), List.of(""));
	}

	@Test
	@DisplayName("\" で始まらない値の途中の \" は、ただの文字")
	void quoteInTheMiddle() {
		assertThat(read("24\",a\"b\"")).containsExactly(List.of("24\"", "a\"b\""));
	}

	@Test
	@DisplayName("値の前後の空白と ' は、そのまま返す（直すのは使う API）")
	void valuesAsTheyAre() {
		assertThat(read(" a ,　b,'=1")).containsExactly(List.of(" a ", "　b", "'=1"));
	}

	@Test
	@DisplayName("UTF-8 の先頭の BOM は読み飛ばす")
	void bom() {
		assertThat(read("\uFEFF管理番号,確認日")).containsExactly(List.of("管理番号", "確認日"));
	}

	@Test
	@DisplayName("Shift_JIS（CP932）でも読める。CP932 だけの文字（①・髙）も読める")
	void shiftJis() {
		assertThat(CsvReader.read("管理番号,確認日\r\n①髙,ソ\r\n".getBytes(CP932))).containsExactly(
				List.of("管理番号", "確認日"), List.of("①髙", "ソ"));
	}

	@Test
	@DisplayName("中身が空（0バイト）や BOM だけのときは、0行")
	void empty() {
		assertThat(CsvReader.read(new byte[0])).isEmpty();
		assertThat(read("\uFEFF")).isEmpty();
	}

	@Test
	@DisplayName("UTF-8 としても CP932 としても正しくないときは、読めない")
	void unknownCharset() {
		// 0x81 は CP932 の2バイト文字の1バイト目。後ろが 0x0A は、2バイト目になれない
		byte[] broken = { 'a', (byte) 0x81, 0x0A };

		assertThatThrownBy(() -> CsvReader.read(broken)).isInstanceOf(CsvFormatException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "a,\"b", "\"a\r\nb", "\"a\"b,c", "\"a\" ,c" })
	@DisplayName("閉じていない \" や、閉じる \" の後ろの余分な文字は、読めない")
	void brokenQuotes(String text) {
		assertThatThrownBy(() -> read(text)).isInstanceOf(CsvFormatException.class);
	}

	@Test
	@DisplayName("CsvWriter が作ったファイルを読むと、同じ行と値になる（数式の無害化の ' は付いたまま）")
	void readsWhatWriterWrote() {
		byte[] csv = CsvWriter.write(List.of("管理番号", "メモ"),
				List.of(List.of("A001", "a,\"b\"\r\nc"), List.of("=A1", "")));

		assertThat(CsvReader.read(csv)).containsExactly(
				List.of("管理番号", "メモ"), List.of("A001", "a,\"b\"\r\nc"), List.of("'=A1", ""));
	}
}

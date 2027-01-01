package jp.co.highjunk.equipment.common.csv;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CsvDates（詳細設計 common.md 3.26、E-02 の2.4、I-02 の6.2）のテスト。 */
@DisplayName("CSV の日付を読む部品（CsvDates）")
class CsvDatesTest {

	@ParameterizedTest(name = "{0} は {1} と読む")
	@CsvSource({
			"2026/11/02, 2026-11-02",
			"2026/11/2, 2026-11-02",
			"2026/1/2, 2026-01-02",
			"2026-11-02, 2026-11-02",
			"2028/2/29, 2028-02-29" })
	@DisplayName("年は4桁、月と日は1〜2桁、区切りは / か -")
	void accepted(String text, LocalDate expected) {
		assertThat(CsvDates.parse(text)).isEqualTo(expected);
	}

	@ParameterizedTest(name = "「{0}」は読まない")
	@ValueSource(strings = { "", " 2026/11/02", "2026/11/02 ", "26/11/02", "2026/11", "2026/011/02", "2026/11-02",
			"2026.11.02", "20261102", "２０２６/１１/０２", "2026年11月2日", "2026/11/02 10:00" })
	@DisplayName("ほかの形は null（区切りが2つで違う、全角の数字、前後の空白などを含む）")
	void otherShapes(String text) {
		assertThat(CsvDates.parse(text)).isNull();
	}

	@ParameterizedTest(name = "「{0}」は暦にない")
	@ValueSource(strings = { "2026/2/29", "2026/4/31", "2026/13/1", "2026/0/1", "2026/1/0" })
	@DisplayName("暦にない日は null")
	void notOnCalendar(String text) {
		assertThat(CsvDates.parse(text)).isNull();
	}
}

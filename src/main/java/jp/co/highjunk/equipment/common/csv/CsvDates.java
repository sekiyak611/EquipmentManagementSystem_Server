package jp.co.highjunk.equipment.common.csv;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * アップロードした CSV に書かれた日付の読み方（詳細設計 common.md 3.26）。
 * 2つ以上の API（E-02・I-02）で同じ読み方をするので、common に置く（CLAUDE.md 4.1）。
 */
public final class CsvDates {

	/** 日付として受け付ける形。年は4桁、月と日は1〜2桁、区切り（/ か -）は2つとも同じ。\\d は半角の数字だけ。 */
	private static final Pattern DATE = Pattern.compile("^(\\d{4})([/-])(\\d{1,2})\\2(\\d{1,2})$");

	private CsvDates() {
	}

	/**
	 * 日付の文字を読む。日付の形でない・暦にない日なら null（どの文を返すかは、呼ぶ API が決める）。
	 * 前後の空白は取らないので、呼ぶ前に取る。
	 */
	public static LocalDate parse(String text) {
		Matcher matcher = DATE.matcher(text);
		if (!matcher.matches()) {
			return null;
		}
		try {
			return LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(3)),
					Integer.parseInt(matcher.group(4)));
		} catch (DateTimeException e) {
			return null;
		}
	}
}

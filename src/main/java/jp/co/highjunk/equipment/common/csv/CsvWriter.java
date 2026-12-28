package jp.co.highjunk.equipment.common.csv;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * CSV のファイルの中身を作る（詳細設計 common.md 3.24）。
 * UTF-8（先頭に BOM）、カンマ区切り、改行は CRLF（最後の行の後ろにも付ける）。
 * 列の名前と順は、使う API が持つ（最初に使うのは E-01）。
 */
public final class CsvWriter {

	/** Excel が文字コードを見分ける目印。 */
	private static final String BOM = "\uFEFF";

	private static final String LINE_END = "\r\n";

	/** Excel が計算式として実行するおそれがある値。= + - @ で始まるもの（前に ' がいくつ続いていても同じ）。 */
	private static final Pattern FORMULA_LIKE = Pattern.compile("^'*[=+\\-@]");

	private CsvWriter() {
	}

	/**
	 * 見出しと行から、ファイルのバイトの列を作る。
	 * null の値は、空にする。行が0件のときは、見出しの行だけになる。
	 */
	public static byte[] write(List<String> header, List<List<String>> rows) {
		StringBuilder csv = new StringBuilder(BOM);
		appendLine(csv, header);
		rows.forEach(row -> appendLine(csv, row));
		return csv.toString().getBytes(StandardCharsets.UTF_8);
	}

	private static void appendLine(StringBuilder csv, List<String> values) {
		csv.append(values.stream().map(CsvWriter::toField).collect(Collectors.joining(",")))
				.append(LINE_END);
	}

	/** 数式の無害化（先頭に ' を足す）をしてから、要るときだけ " で囲む。 */
	private static String toField(String value) {
		if (value == null) {
			return "";
		}
		String safe = FORMULA_LIKE.matcher(value).find() ? "'" + value : value;
		if (safe.contains(",") || safe.contains("\"") || safe.contains("\r") || safe.contains("\n")) {
			return "\"" + safe.replace("\"", "\"\"") + "\"";
		}
		return safe;
	}
}

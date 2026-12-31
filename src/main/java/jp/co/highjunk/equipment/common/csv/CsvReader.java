package jp.co.highjunk.equipment.common.csv;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * アップロードされた CSV のファイルの中身を、行と値に分ける（詳細設計 common.md 3.25）。
 * UTF-8 として正しければ UTF-8、そうでなければ Shift_JIS（CP932）として読む。先頭の BOM は読み飛ばす。
 * 列の名前の確かめ、値の直し（前後の空白を取るなど）、空の行を読み飛ばすことは、使う API が行う。
 */
public final class CsvReader {

	private static final byte[] BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

	/** Windows の Excel が使う Shift_JIS（CP932）。 */
	private static final Charset CP932 = Charset.forName("windows-31j");

	private CsvReader() {
	}

	/**
	 * 行の一覧を返す（1行は、値の一覧）。行番号がずれないように、空の行も返す（値が空の文字1つの行になる）。
	 * 最後の行の後ろの改行は、行を増やさない。中身が空のときは、0行。
	 *
	 * @throws CsvFormatException 読めない文字コード、閉じていない "、閉じる " の後ろに余分な文字があるとき
	 */
	public static List<List<String>> read(byte[] content) {
		return split(decode(content));
	}

	private static String decode(byte[] content) {
		boolean hasBom = content.length >= BOM.length && Arrays.equals(content, 0, BOM.length, BOM, 0, BOM.length);
		int start = hasBom ? BOM.length : 0;
		try {
			return decode(content, start, StandardCharsets.UTF_8);
		} catch (CharacterCodingException notUtf8) {
			try {
				return decode(content, start, CP932);
			} catch (CharacterCodingException notCp932) {
				throw new CsvFormatException("UTF-8 としても Shift_JIS としても読めない");
			}
		}
	}

	/** 読めないバイトがあれば、置き換えずに例外にする（newDecoder の初めの動き）。 */
	private static String decode(byte[] content, int start, Charset charset) throws CharacterCodingException {
		return charset.newDecoder().decode(ByteBuffer.wrap(content, start, content.length - start)).toString();
	}

	private static List<List<String>> split(String text) {
		List<List<String>> rows = new ArrayList<>();
		List<String> row = new ArrayList<>();
		StringBuilder value = new StringBuilder();
		boolean inQuotes = false;
		boolean quoteClosed = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			boolean hasNext = i + 1 < text.length();
			if (inQuotes) {
				if (c != '"') {
					value.append(c);
				} else if (hasNext && text.charAt(i + 1) == '"') {
					value.append('"');
					i++;
				} else {
					inQuotes = false;
					quoteClosed = true;
				}
			} else if (c == ',') {
				row.add(value.toString());
				value.setLength(0);
				quoteClosed = false;
			} else if (c == '\r' || c == '\n') {
				if (c == '\r' && hasNext && text.charAt(i + 1) == '\n') {
					i++;
				}
				row.add(value.toString());
				rows.add(row);
				row = new ArrayList<>();
				value.setLength(0);
				quoteClosed = false;
			} else if (quoteClosed) {
				throw new CsvFormatException("閉じる \" の後ろに、余分な文字がある");
			} else if (c == '"' && value.isEmpty()) {
				inQuotes = true;
			} else {
				// 引用符で始まらない値の途中の " は、ただの文字（例：24"）
				value.append(c);
			}
		}
		if (inQuotes) {
			throw new CsvFormatException("\" が閉じていない");
		}
		if (!row.isEmpty() || !value.isEmpty() || quoteClosed) {
			row.add(value.toString());
			rows.add(row);
		}
		return rows;
	}
}

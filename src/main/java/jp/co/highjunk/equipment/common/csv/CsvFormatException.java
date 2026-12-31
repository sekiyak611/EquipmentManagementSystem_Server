package jp.co.highjunk.equipment.common.csv;

/**
 * CSV として読めない（詳細設計 common.md 3.25）。
 * 使う API の ServiceImpl が受けて、その画面の文（入力欄のエラー）にする。message は画面に出さない。
 */
public class CsvFormatException extends RuntimeException {

	public CsvFormatException(String message) {
		super(message);
	}
}

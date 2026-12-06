package jp.co.highjunk.equipment.common.error;

import java.util.List;

/**
 * 警告の例外（詳細設計 common.md 3.21。API設計 2.4.1）。エラーではないので、ApiException の仲間にしない。
 * Validator の validateWarning が、警告のコード（W00088 など）を集めて、1つ以上あれば、まとめて1つ投げる。
 * 投げると、@Transactional の中の処理は元に戻る（警告のときは、まだ書き換えていない）。
 * GlobalExceptionHandler が、200 と {@link WarningData} で返す。
 */
public class WarningException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final transient List<String> codes;

	/** @param codes 警告のコード（1つ以上） */
	public WarningException(List<String> codes) {
		super(String.join(",", codes));
		if (codes.isEmpty()) {
			throw new IllegalArgumentException("警告のコードがありません");
		}
		this.codes = List.copyOf(codes);
	}

	public List<String> getCodes() {
		return codes;
	}
}

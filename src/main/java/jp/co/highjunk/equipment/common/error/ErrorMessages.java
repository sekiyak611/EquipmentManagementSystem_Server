package jp.co.highjunk.equipment.common.error;

import java.util.List;
import java.util.Locale;

import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * エラー・警告のコード（E00022・W00088 など。メッセージ一覧 1.1）を、文にする（詳細設計 common.md 3.21）。
 * 文は errormessage.properties に「コード = 文」の形で持つ。
 * コードにないものは、渡された文字をそのまま返す（文を直接書いたままのエラーも、そのまま動くため）。
 */
@Component
@RequiredArgsConstructor
public class ErrorMessages {

	private final MessageSource messageSource;

	/** コードなら文、コードにないなら、渡された文字をそのまま返す。 */
	public String get(String codeOrText, Object... args) {
		if (codeOrText == null) {
			return null;
		}
		return messageSource.getMessage(codeOrText, args, codeOrText, Locale.JAPAN);
	}

	/** コードの並びを、文の並びにする（警告の messages）。 */
	public List<String> getAll(List<String> codes) {
		return codes.stream().map(code -> get(code)).toList();
	}
}

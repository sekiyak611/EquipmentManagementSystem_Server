package jp.co.highjunk.equipment.api.user.search.itemlist.controller;

import java.util.Locale;

import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-07 で画面から受け取る値（アドレスの後ろの値）と、形式のチェック（詳細設計 user/G-07_借用者の候補を探す.md の2.2・2.5・6章）。
 * 画面設計に文がなく、返し方（errors なしの 400）を C-01・G-01 と同じにするため、@Valid ではなく of で確かめる。
 */
@Getter
@AllArgsConstructor
public class UserSearchItemListRestInDto {

	/** keyword の長さの上限（前後の空白を取り除いたあと。G-07 の12章 No.2） */
	static final int KEYWORD_MAX_LENGTH = 100;

	/** keyword（前後の空白を取り除き、小文字にしたもの）。空なら null */
	private final String keyword;

	/**
	 * アドレスの後ろの値から作る。
	 *
	 * @throws BusinessRuleException keyword が100文字を超えるとき（400「入力内容に誤りがあります。」。9章の No.1）
	 */
	public static UserSearchItemListRestInDto of(String keyword) {
		String stripped = TextInputs.stripToNull(keyword);
		if (stripped != null && stripped.length() > KEYWORD_MAX_LENGTH) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		// 大文字・小文字を区別せずに探すため、小文字にそろえる（データ設計 2章）
		return new UserSearchItemListRestInDto(stripped == null ? null : stripped.toLowerCase(Locale.ROOT));
	}
}

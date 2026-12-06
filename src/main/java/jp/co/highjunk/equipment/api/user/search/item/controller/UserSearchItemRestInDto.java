package jp.co.highjunk.equipment.api.user.search.item.controller;

import java.util.Locale;

import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-01 で画面から受け取る値（アドレスの後ろの値）と、形式のチェック（詳細設計 user/G-01_ユーザを探す.md の2.2・2.5・6章）。
 * 決まった値でないときの返し方（errors なしの 400）を C-01・G-07 と同じにするため、@Valid ではなく of で確かめる（G-01 の12章 No.11）。
 */
@Getter
@AllArgsConstructor
public class UserSearchItemRestInDto {

	/** keyword の長さの上限（前後の空白を取り除いたあと。G-01 の12章 No.2） */
	static final int KEYWORD_MAX_LENGTH = 100;

	/** keyword（前後の空白を取り除き、小文字にしたもの）。空なら null */
	private final String keyword;

	/** 権限のID。null なら絞らない */
	private final Long roleId;

	/** true なら、ロック中だけ。false（ない場合を含む）なら絞らない */
	private final boolean locked;

	/** 何ページ目か（1以上） */
	private final int page;

	/**
	 * アドレスの後ろの値から作る。roleId・locked・page の型は Spring が確かめている（6章）。
	 *
	 * @throws BusinessRuleException keyword が100文字を超える、page が 1 より小さいとき（400「入力内容に誤りがあります。」。9章の No.1）
	 */
	public static UserSearchItemRestInDto of(String keyword, Long roleId, Boolean locked, int page) {
		if (page < 1) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		String stripped = TextInputs.stripToNull(keyword);
		if (stripped != null && stripped.length() > KEYWORD_MAX_LENGTH) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		// 大文字・小文字を区別せずに探すため、小文字にそろえる（データ設計 2章）
		return new UserSearchItemRestInDto(stripped == null ? null : stripped.toLowerCase(Locale.ROOT), roleId,
				Boolean.TRUE.equals(locked), page);
	}
}

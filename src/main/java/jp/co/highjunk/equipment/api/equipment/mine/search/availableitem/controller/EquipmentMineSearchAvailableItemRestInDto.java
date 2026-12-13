package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.controller;

import java.util.Locale;

import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * B-05 で画面から受け取る値（アドレスの後ろの値）と、形式のチェック（詳細設計 equipment/mine/B-05_借りられる備品を探す.md の2.2・6章）。
 * アドレスの後ろの値は、決まった値でないときの返し方（errors なしの 400）を変えないため、@Valid ではなく of で確かめる。
 */
@Getter
@AllArgsConstructor
public class EquipmentMineSearchAvailableItemRestInDto {

	/** 種別のID。null なら絞らない */
	private final Long categoryId;

	/** キーワードの LIKE の形（%小文字のキーワード%。% _ ! には ! を付けたもの）。空なら null */
	private final String keywordPattern;

	/** 何ページ目か（1以上） */
	private final int page;

	/**
	 * アドレスの後ろの値から作る。categoryId・page の型は Spring が確かめている（6章）。
	 *
	 * @throws BusinessRuleException page が 1 より小さいとき（400「入力内容に誤りがあります。」。9章の No.2）
	 */
	public static EquipmentMineSearchAvailableItemRestInDto of(String keyword, Long categoryId, int page) {
		if (page < 1) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		// 大文字・小文字を区別せずに探すため、小文字にそろえる（データ設計 2章）。空なら条件にしない
		String stripped = TextInputs.stripToNull(keyword);
		String pattern = stripped == null ? null : "%" + escapeLike(stripped.toLowerCase(Locale.ROOT)) + "%";
		return new EquipmentMineSearchAvailableItemRestInDto(categoryId, pattern, page);
	}

	/** LIKE の特別な文字（% と _）と、印にする ! の前に ! を付けて、ふつうの文字として探す（C-01 の12章 No.6 と同じ） */
	static String escapeLike(String keyword) {
		return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
	}
}

package jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.controller;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.constant.ReminderResultFilter;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * E-04 で画面から受け取る値（アドレスの後ろの値）と、形式のチェック（詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md の2.2・6章）。
 * 決まった値でないときの返し方（errors なしの 400）を D-01 と同じにするため、@Valid ではなく of で確かめる。
 */
@Getter
@AllArgsConstructor
public class EquipmentReminderSearchItemDetailsRestInDto {

	/** recipientName の長さの上限（前後の空白を取り除いたあと。12章の No.5） */
	static final int KEYWORD_MAX_LENGTH = 100;

	/** 宛先の氏名のキーワード（前後の空白（全角も）を取り除いたもの）。空なら null */
	private final String recipientNameKeyword;

	/** 送った日の期間の始め（この日を含む）。null なら条件なし */
	private final LocalDate sentFrom;

	/** 送った日の期間の終わり（この日を含む）。null なら条件なし */
	private final LocalDate sentTo;

	/** 結果（省略は ALL） */
	private final ReminderResultFilter result;

	/** 何ページ目か（1以上） */
	private final int page;

	/**
	 * アドレスの後ろの値から作る。result・page・sentFrom・sentTo の型は Spring が確かめている（6章）。
	 *
	 * @throws BusinessRuleException page が 1 より小さい、recipientName が100文字を超える、
	 *                               sentFrom が sentTo より後ろのとき（400「入力内容に誤りがあります。」。errors なし。9章の No.2）
	 */
	public static EquipmentReminderSearchItemDetailsRestInDto of(LocalDate sentFrom, LocalDate sentTo, ReminderResultFilter result,
			String recipientName, int page) {
		if (page < 1) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		String recipientNameKeyword = TextInputs.stripToNull(recipientName);
		if (recipientNameKeyword != null && recipientNameKeyword.length() > KEYWORD_MAX_LENGTH) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		if (sentFrom != null && sentTo != null && sentFrom.isAfter(sentTo)) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		return new EquipmentReminderSearchItemDetailsRestInDto(recipientNameKeyword, sentFrom, sentTo,
				result == null ? ReminderResultFilter.ALL : result, page);
	}
}

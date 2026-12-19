package jp.co.highjunk.equipment.api.equipment.management.search.history.controller;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.constant.LoanHistoryFilter;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * D-01 で画面から受け取る値（アドレスの後ろの値）と、形式のチェック（詳細設計 equipment/management/D-01_貸出履歴を探す.md の2.2・6章）。
 * 決まった値でないときの返し方（errors なしの 400）を C-01・G-01 と同じにするため、@Valid ではなく of で確かめる（12章の No.20）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementSearchHistoryRestInDto {

	/** managementNo・borrower の長さの上限（前後の空白を取り除いたあと。12章の No.18） */
	static final int KEYWORD_MAX_LENGTH = 100;

	/** 管理番号のキーワード（前後の空白（全角も）を取り除いたもの）。空なら null */
	private final String managementNoKeyword;

	/** 借用者のキーワード（同じ）。空なら null */
	private final String borrowerKeyword;

	/** 貸出日の期間の始め（この日を含む）。null なら条件なし */
	private final LocalDate lentFrom;

	/** 貸出日の期間の終わり（この日を含む）。null なら条件なし */
	private final LocalDate lentTo;

	/** 状態（省略は ALL） */
	private final LoanHistoryFilter returnStatus;

	/** 何ページ目か（1以上） */
	private final int page;

	/**
	 * アドレスの後ろの値から作る。returnStatus・page・lentFrom・lentTo の型は Spring が確かめている（6章）。
	 *
	 * @throws BusinessRuleException page が 1 より小さい、managementNo・borrower が100文字を超える、
	 *                               lentFrom が lentTo より後ろのとき（400「入力内容に誤りがあります。」。errors なし。9章の No.2）
	 */
	public static EquipmentManagementSearchHistoryRestInDto of(String managementNo, String borrower, LocalDate lentFrom,
			LocalDate lentTo, LoanHistoryFilter returnStatus, int page) {
		if (page < 1) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		String managementNoKeyword = TextInputs.stripToNull(managementNo);
		String borrowerKeyword = TextInputs.stripToNull(borrower);
		if ((managementNoKeyword != null && managementNoKeyword.length() > KEYWORD_MAX_LENGTH)
				|| (borrowerKeyword != null && borrowerKeyword.length() > KEYWORD_MAX_LENGTH)) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		if (lentFrom != null && lentTo != null && lentFrom.isAfter(lentTo)) {
			throw new BusinessRuleException(ApiMessages.VALIDATION_ERROR);
		}
		return new EquipmentManagementSearchHistoryRestInDto(managementNoKeyword, borrowerKeyword, lentFrom, lentTo,
				returnStatus == null ? LoanHistoryFilter.ALL : returnStatus, page);
	}
}

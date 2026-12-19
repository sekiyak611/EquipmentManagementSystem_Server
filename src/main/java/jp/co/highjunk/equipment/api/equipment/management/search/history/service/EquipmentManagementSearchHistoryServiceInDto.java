package jp.co.highjunk.equipment.api.equipment.management.search.history.service;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.constant.LoanHistoryFilter;
import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import lombok.Getter;

/**
 * D-01 で Service に渡す値（詳細設計 equipment/management/D-01_貸出履歴を探す.md の2.5）。Controller が RestInDto から作る。
 * DB と照らして確かめることはない（ない管理番号で探しても、0件になるだけ）ので、チェック用アノテーションは付けない。
 * 警告は使わない（super の第2引数は false）。
 */
@Getter
public class EquipmentManagementSearchHistoryServiceInDto extends BaseServiceInDto {

	/** 管理番号のキーワード（前後の空白を取り除いたもの）。null なら絞らない */
	private final String managementNoKeyword;

	/** 借用者のキーワード（同じ）。null なら絞らない */
	private final String borrowerKeyword;

	/** 貸出日の期間の始め（この日を含む）。null なら条件なし */
	private final LocalDate lentFrom;

	/** 貸出日の期間の終わり（この日を含む）。null なら条件なし */
	private final LocalDate lentTo;

	/** 状態 */
	private final LoanHistoryFilter returnStatus;

	/** 何ページ目か（1以上） */
	private final int page;

	public EquipmentManagementSearchHistoryServiceInDto(String managementNoKeyword, String borrowerKeyword,
			LocalDate lentFrom, LocalDate lentTo, LoanHistoryFilter returnStatus, int page, Long loginUserId) {
		super(loginUserId, false);
		this.managementNoKeyword = managementNoKeyword;
		this.borrowerKeyword = borrowerKeyword;
		this.lentFrom = lentFrom;
		this.lentTo = lentTo;
		this.returnStatus = returnStatus;
		this.page = page;
	}
}

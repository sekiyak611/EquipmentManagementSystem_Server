package jp.co.highjunk.equipment.api.equipment.management.delete.history.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.LoanExists;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.Getter;

/**
 * D-03 で Service に渡す値と、DB との整合性のチェック（詳細設計 equipment/management/D-03_貸出履歴を取り消す.md の2.5・6章）。
 * Controller が、パスの貸出履歴のID・ログインしている人の内部IDから作る（CLAUDE.md 5章）。警告は使わない（super の第2引数は false）。
 * 確かめること：貸出履歴がある（404。貸出履歴の行を FOR UPDATE で押さえる。この transaction の最初の読み）。
 */
@Getter
public class EquipmentManagementDeleteHistoryServiceInDto extends BaseServiceInDto {

	/** 貸出履歴のID（パスの値） */
	@LoanExists(forUpdate = true, groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long loanId;

	public EquipmentManagementDeleteHistoryServiceInDto(Long loanId, Long loginUserId) {
		super(loginUserId, false);
		this.loanId = loanId;
	}
}

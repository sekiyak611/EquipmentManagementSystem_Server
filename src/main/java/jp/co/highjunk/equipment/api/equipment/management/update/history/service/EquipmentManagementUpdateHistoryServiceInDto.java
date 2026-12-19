package jp.co.highjunk.equipment.api.equipment.management.update.history.service;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.LoanExists;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.Getter;

/**
 * D-02 で Service に渡す値と、DB との整合性のチェック（詳細設計 equipment/management/D-02_貸出履歴を直す.md の2.5・6章）。
 * Controller が、パスの貸出履歴のID・RestInDto・ログインしている人の内部IDから作る（CLAUDE.md 5章）。警告は使わない（super の第2引数は false）。
 * 確かめること：貸出履歴がある（404。貸出履歴の行を FOR UPDATE で押さえる。この transaction の最初の読み）。
 * version の比べ・借用者がいるか・日付の決まりは、ServiceImpl が行を押さえて読んだあとの値が要るので、ServiceImpl と Validator で確かめる。
 */
@Getter
public class EquipmentManagementUpdateHistoryServiceInDto extends BaseServiceInDto {

	/** 貸出履歴のID（パスの値） */
	@LoanExists(forUpdate = true, groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long loanId;

	/** 借用者のユーザの内部ID */
	private final Long userId;

	/** 貸出日 */
	private final LocalDate lentOn;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 返却日（なければ null＝貸出中） */
	private final LocalDate returnedOn;

	/** メモ（前後の空白を取り、空なら null にしたあとの値） */
	private final String memo;

	/** 画面を開いたときの version */
	private final Integer version;

	public EquipmentManagementUpdateHistoryServiceInDto(Long loanId, Long userId, LocalDate lentOn, LocalDate dueOn,
			LocalDate returnedOn, String memo, Integer version, Long loginUserId) {
		super(loginUserId, false);
		this.loanId = loanId;
		this.userId = userId;
		this.lentOn = lentOn;
		this.dueOn = dueOn;
		this.returnedOn = returnedOn;
		this.memo = memo;
		this.version = version;
	}
}

package jp.co.highjunk.equipment.dao.entity.custom;

import java.time.LocalDate;
import java.util.List;

import jp.co.highjunk.equipment.common.constant.LoanHistoryFilter;
import lombok.Getter;
import lombok.Setter;

/**
 * 貸出履歴を探す条件（LoanCustomMapper#countBySearch・selectBySearch に渡す。詳細設計 equipment/management/D-01_貸出履歴を探す.md 7章）。
 * テーブルの1行ではないので、手で書く Mapper の形として dao.entity.custom に置く（CLAUDE.md 4.1）。
 */
@Getter
@Setter
public class LoanSearchCondition {

	/** 備品のID。null＝備品の条件なし。空のリスト＝0件（Criteria は SQL を出さない。criteria.md 2章 No.9） */
	private List<Long> equipmentIds;

	/** 借用者のID。null＝借用者の条件なし。空のリスト＝0件 */
	private List<Long> userIds;

	/** 貸出日の期間の始め（この日を含む）。null なら、その端の条件なし */
	private LocalDate lentFrom;

	/** 貸出日の期間の終わり（この日を含む）。null なら、その端の条件なし */
	private LocalDate lentTo;

	/** 状態。ALL＝条件なし、LENT＝返却日が空、RETURNED＝返却日がある */
	private LoanHistoryFilter returnedFilter = LoanHistoryFilter.ALL;

	/** 飛ばす件数（(page-1)×件数。桁あふれしないよう long。D-01 の12章 No.21） */
	private long offset;

	/** 取り出す件数 */
	private int limit;
}

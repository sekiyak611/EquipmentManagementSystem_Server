package jp.co.highjunk.equipment.common.constant;

/**
 * 貸出履歴の状態の絞り込み（D-01 の条件 returnStatus。詳細設計 equipment/management/D-01_貸出履歴を探す.md の2.2）。
 */
public enum LoanHistoryFilter {

	/** すべて */
	ALL,

	/** 貸出中だけ（返却日が空） */
	LENT,

	/** 返却済みだけ（返却日がある） */
	RETURNED
}

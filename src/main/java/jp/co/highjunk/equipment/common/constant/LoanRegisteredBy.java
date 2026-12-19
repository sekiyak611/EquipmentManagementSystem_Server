package jp.co.highjunk.equipment.common.constant;

/**
 * 貸出履歴を登録した人（D-01 の registeredBy。詳細設計 equipment/management/D-01_貸出履歴を探す.md の3.1・12章の No.4）。
 * 登録した人（created_by）が借用者（user_id）と同じなら SELF、違う（空を含む）なら ADMIN。
 */
public enum LoanRegisteredBy {

	/** 借用者本人が登録した */
	SELF,

	/** 総務が登録した */
	ADMIN
}

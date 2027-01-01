package jp.co.highjunk.equipment.common.constant;

/**
 * 催促の宛先の結果の絞り込み（E-04 の条件 result。詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md の2.2）。
 */
public enum ReminderResultFilter {

	/** すべて */
	ALL,

	/** 成功だけ */
	SUCCESS,

	/** 失敗だけ */
	FAILURE
}

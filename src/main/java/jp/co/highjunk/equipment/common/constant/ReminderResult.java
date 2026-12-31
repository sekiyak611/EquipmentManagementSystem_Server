package jp.co.highjunk.equipment.common.constant;

/**
 * 催促の宛先ごとの結果（データ設計 5.11 の reminder_logs.result。詳細設計 batch/reminder/reminder.md 2.3）。
 * 値の文字は、データベースに入れる文字と同じ。
 */
public enum ReminderResult {

	/** 成功。 */
	SUCCESS,

	/** 失敗。 */
	FAILURE
}

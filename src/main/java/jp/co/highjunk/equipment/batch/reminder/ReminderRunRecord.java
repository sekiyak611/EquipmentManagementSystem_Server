package jp.co.highjunk.equipment.batch.reminder;

import java.util.Map;

import lombok.RequiredArgsConstructor;

/**
 * 作った催促の記録の ID（詳細設計 batch/reminder/reminder.md 2.1）。{@link ReminderRecorder#start} が返す。
 */
@RequiredArgsConstructor
public class ReminderRunRecord {

	private final long runId;

	/** 宛先の userId ごとの、reminder_logs の ID。 */
	private final Map<Long, Long> logIdByUserId;

	/** reminder_runs の ID。 */
	public long getRunId() {
		return runId;
	}

	/** その宛先の reminder_logs の ID。 */
	public long logIdOf(long userId) {
		return logIdByUserId.get(userId);
	}
}

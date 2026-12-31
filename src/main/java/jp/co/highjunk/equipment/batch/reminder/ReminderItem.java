package jp.co.highjunk.equipment.batch.reminder;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 催促する備品1件の値（詳細設計 batch/reminder/reminder.md 1.6・2.1）。
 */
@Getter
@RequiredArgsConstructor
public class ReminderItem {

	private final long equipmentId;

	private final String managementNo;

	private final String categoryName;

	/** 未記入なら null。 */
	private final String maker;

	/** 未記入なら null。 */
	private final String model;
}

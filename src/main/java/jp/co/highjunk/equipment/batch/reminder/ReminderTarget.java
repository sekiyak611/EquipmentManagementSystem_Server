package jp.co.highjunk.equipment.batch.reminder;

import java.util.List;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 催促の宛先1人分の値（詳細設計 batch/reminder/reminder.md 1.6・2.1）。
 */
@Getter
@RequiredArgsConstructor
public class ReminderTarget {

	private final long userId;

	private final String email;

	/** この人が確認していない備品（管理番号の順）。 */
	private final List<ReminderItem> items;
}

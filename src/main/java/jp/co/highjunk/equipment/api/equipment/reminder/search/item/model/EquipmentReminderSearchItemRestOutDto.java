package jp.co.highjunk.equipment.api.equipment.reminder.search.item.model;

import java.time.OffsetDateTime;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * E-03 で返す直近の催促の結果（詳細設計 equipment/reminder/E-03_直近の催促の結果.md の3章）。
 */
@Getter
@AllArgsConstructor
public class EquipmentReminderSearchItemRestOutDto {

	/** 催促を始めた日時。送り直した月は、最後の回の日時 */
	private final OffsetDateTime startedAt;

	/** 催促を終えた日時。送っている途中か、途中で止まったときは null */
	private final OffsetDateTime finishedAt;

	/** 送った人（宛先の人数。成功と失敗の合計） */
	private final int totalCount;

	/** 成功した人数 */
	private final int successCount;

	/** 失敗した人数（まだ送っていない人も含む） */
	private final int failureCount;
}

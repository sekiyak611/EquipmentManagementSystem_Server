package jp.co.highjunk.equipment.api.equipment.reminder.search.item.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.equipment.reminder.search.item.model.EquipmentReminderSearchItemRestOutDto;
import jp.co.highjunk.equipment.dao.criteria.ReminderRunCriteria;
import jp.co.highjunk.equipment.dao.entity.ReminderRun;
import lombok.RequiredArgsConstructor;

/**
 * E-03 直近の催促の結果の業務の処理の中身（詳細設計 equipment/reminder/E-03_直近の催促の結果.md の4章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentReminderSearchItemServiceImpl implements EquipmentReminderSearchItemService {

	private final ReminderRunCriteria reminderRunCriteria;

	private final Clock clock;

	@Override
	public EquipmentReminderSearchItemRestOutDto search() {
		ReminderRun run = reminderRunCriteria.findLatest();
		if (run == null) {
			return null;
		}
		// 送った人は、成功と失敗の合計（まだ送っていない人は、記録の上では失敗）
		return new EquipmentReminderSearchItemRestOutDto(withZone(run.getStartedAt()), withZone(run.getFinishedAt()),
				run.getSuccessCount() + run.getFailureCount(), run.getSuccessCount(), run.getFailureCount());
	}

	/** データベースの日時に、時計の時間帯（日本時間）を付ける。null なら null。 */
	private OffsetDateTime withZone(LocalDateTime dateTime) {
		return dateTime == null ? null : dateTime.atZone(clock.getZone()).toOffsetDateTime();
	}
}

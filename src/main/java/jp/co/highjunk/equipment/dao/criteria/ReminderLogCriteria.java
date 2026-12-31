package jp.co.highjunk.equipment.dao.criteria;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.ReminderLog;
import jp.co.highjunk.equipment.dao.mapper.ReminderLogMapper;
import lombok.RequiredArgsConstructor;

/**
 * reminder_logs（催促の宛先）の DB の読み書き（詳細設計 criteria.md 4.8、common.md 3.22）。
 * deleted_at がない表。@Transactional は付けない（呼ぶ側のまとまりの中で動く）。
 */
@Component
@RequiredArgsConstructor
public class ReminderLogCriteria {

	private final ReminderLogMapper reminderLogMapper;

	/** 主キーで1件読む。なければ null。 */
	public ReminderLog findById(long id) {
		return reminderLogMapper.selectByPrimaryKey(id);
	}

	/** 1件足す（id は row に自動で入る）。 */
	public int insert(ReminderLog row) {
		return reminderLogMapper.insert(row);
	}

	/** 主キーの行を、全部の列を書いて書き換える（failure_reason を空にできるように）。 */
	public int update(ReminderLog row) {
		return reminderLogMapper.updateByPrimaryKey(row);
	}
}

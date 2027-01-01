package jp.co.highjunk.equipment.dao.criteria;

import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.ReminderLog;
import jp.co.highjunk.equipment.dao.entity.custom.ReminderLogSearchCondition;
import jp.co.highjunk.equipment.dao.mapper.ReminderLogMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.ReminderLogCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * reminder_logs（催促の宛先）の DB の読み書き（詳細設計 criteria.md 4.8、common.md 3.22）。
 * deleted_at がない表。@Transactional は付けない（呼ぶ側のまとまりの中で動く）。
 */
@Component
@RequiredArgsConstructor
public class ReminderLogCriteria {

	private final ReminderLogMapper reminderLogMapper;

	private final ReminderLogCustomMapper reminderLogCustomMapper;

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

	/**
	 * 条件に合う記録の数（E-04）。
	 * condition の userIds が空（null ではない）なら、SQL を出さず 0 を返す（0件の条件。criteria.md 2章 No.9）。
	 */
	public long countBySearch(ReminderLogSearchCondition condition) {
		if (isEmptyIds(condition)) {
			return 0;
		}
		return reminderLogCustomMapper.countBySearch(condition);
	}

	/**
	 * 条件に合う記録を、送った日時の新しい順（同じ日時は ID の大きい順）に、offset 件を飛ばして limit 件まで読む（E-04）。
	 * condition の userIds が空（null ではない）なら、SQL を出さず空を返す。
	 * 読む列は id・user_id・sent_at・result・failure_reason だけ。
	 */
	public List<ReminderLog> listBySearch(ReminderLogSearchCondition condition) {
		if (isEmptyIds(condition)) {
			return List.of();
		}
		return reminderLogCustomMapper.selectBySearch(condition);
	}

	/** 宛先のIDの条件が「空のリスト」＝1件も当たらない条件（null は、条件なし）。 */
	private static boolean isEmptyIds(ReminderLogSearchCondition condition) {
		return condition.getUserIds() != null && condition.getUserIds().isEmpty();
	}
}

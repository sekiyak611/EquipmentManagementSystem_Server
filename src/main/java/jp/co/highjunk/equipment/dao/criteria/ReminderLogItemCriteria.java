package jp.co.highjunk.equipment.dao.criteria;

import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.ReminderLogItem;
import jp.co.highjunk.equipment.dao.entity.ReminderLogItemExample;
import jp.co.highjunk.equipment.dao.mapper.ReminderLogItemMapper;
import lombok.RequiredArgsConstructor;

/**
 * reminder_log_items（催促の宛先の備品）の DB の読み書き（詳細設計 criteria.md 4.8、common.md 3.22）。
 * deleted_at がない表。@Transactional は付けない（呼ぶ側のまとまりの中で動く）。
 */
@Component
@RequiredArgsConstructor
public class ReminderLogItemCriteria {

	private final ReminderLogItemMapper reminderLogItemMapper;

	/** 1件足す。 */
	public int insert(ReminderLogItem row) {
		return reminderLogItemMapper.insert(row);
	}

	/** 複数の記録の備品をまとめて読む（E-04）。logIds が空なら、SQL を出さず空を返す。 */
	public List<ReminderLogItem> listByLogIds(Collection<Long> logIds) {
		if (logIds.isEmpty()) {
			return List.of();
		}
		ReminderLogItemExample example = new ReminderLogItemExample();
		example.createCriteria().andLogIdIn(List.copyOf(logIds));
		return reminderLogItemMapper.selectByExample(example);
	}
}

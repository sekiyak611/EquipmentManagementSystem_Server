package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.ReminderRun;
import jp.co.highjunk.equipment.dao.entity.ReminderRunExample;
import jp.co.highjunk.equipment.dao.mapper.ReminderRunMapper;
import lombok.RequiredArgsConstructor;

/**
 * reminder_runs（催促の実行）の DB の読み書き（詳細設計 criteria.md 4.8、common.md 3.22）。
 * deleted_at がない表。対象の月に UNIQUE がある。
 * @Transactional は付けない（呼ぶ側のまとまりの中で動く）。DuplicateKeyException などの DB の例外は、そのまま呼ぶ側へ通す。
 */
@Component
@RequiredArgsConstructor
public class ReminderRunCriteria {

	private final ReminderRunMapper reminderRunMapper;

	/** 対象の月（yyyy-MM）の実行。なければ null。 */
	public ReminderRun findByTargetMonth(String targetMonth) {
		ReminderRunExample example = new ReminderRunExample();
		example.createCriteria().andTargetMonthEqualTo(targetMonth);
		List<ReminderRun> rows = reminderRunMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** 対象の月がいちばん新しい実行。なければ null。（行は1か月に多くて1つなので、全部読んで先頭を使う） */
	public ReminderRun findLatest() {
		ReminderRunExample example = new ReminderRunExample();
		example.setOrderByClause("target_month DESC");
		List<ReminderRun> rows = reminderRunMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** 主キーで1件読む。なければ null。 */
	public ReminderRun findById(long id) {
		return reminderRunMapper.selectByPrimaryKey(id);
	}

	/** 1件足す（id は row に自動で入る）。 */
	public int insert(ReminderRun row) {
		return reminderRunMapper.insert(row);
	}

	/** 主キーの行を、全部の列を書いて書き換える。 */
	public int update(ReminderRun row) {
		return reminderRunMapper.updateByPrimaryKey(row);
	}

	/**
	 * 送り直しのために書き換える。成功が0人・失敗が1人以上・startedBefore より前に始めた行だけ。
	 * finished_at を空にできるように、全部の列を書く。
	 *
	 * @return 書き換えた件数（0なら、送り直しの条件に合わない）
	 */
	public int updateForRetry(ReminderRun row, LocalDateTime startedBefore) {
		ReminderRunExample example = new ReminderRunExample();
		example.createCriteria().andIdEqualTo(row.getId()).andSuccessCountEqualTo(0).andFailureCountGreaterThan(0)
				.andStartedAtLessThan(startedBefore);
		return reminderRunMapper.updateByExample(row, example);
	}
}

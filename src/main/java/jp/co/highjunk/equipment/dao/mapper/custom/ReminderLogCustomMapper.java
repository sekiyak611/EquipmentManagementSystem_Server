package jp.co.highjunk.equipment.dao.mapper.custom;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

import jp.co.highjunk.equipment.dao.entity.ReminderLog;
import jp.co.highjunk.equipment.dao.entity.custom.ReminderLogSearchCondition;

/**
 * reminder_logs の、手で書く SQL（XML は resources の ReminderLogCustomMapper.xml）。
 * Example では LIMIT・OFFSET を書けないので、手で書く（詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md の7章）。
 */
@Mapper
public interface ReminderLogCustomMapper {

	/**
	 * 条件に合う記録の数。
	 * userIds が空（null ではない）のときは呼ばないこと（IN () が壊れる。ReminderLogCriteria が先に止める）。
	 */
	long countBySearch(ReminderLogSearchCondition condition);

	/**
	 * 条件に合う記録を、送った日時の新しい順（同じ日時は ID の大きい順）に、offset 件を飛ばして limit 件まで読む。
	 * 読む列は id・user_id・sent_at・result・failure_reason だけ。
	 */
	List<ReminderLog> selectBySearch(ReminderLogSearchCondition condition);
}

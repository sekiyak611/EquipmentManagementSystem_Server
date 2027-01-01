package jp.co.highjunk.equipment.dao.entity.custom;

import java.time.LocalDateTime;
import java.util.List;

import jp.co.highjunk.equipment.common.constant.ReminderResult;
import lombok.Getter;
import lombok.Setter;

/**
 * 催促の宛先ごとの記録を探す条件（ReminderLogCustomMapper#countBySearch・selectBySearch に渡す。詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md の7章）。
 * テーブルの1行ではないので、手で書く Mapper の形として dao.entity.custom に置く（CLAUDE.md 4.1）。
 */
@Getter
@Setter
public class ReminderLogSearchCondition {

	/** 宛先のユーザのID。null＝宛先の条件なし。空のリスト＝0件（Criteria は SQL を出さない。criteria.md 2章 No.9） */
	private List<Long> userIds;

	/** 送った日時の始め（この日時を含む）。null なら、その端の条件なし */
	private LocalDateTime sentFrom;

	/** 送った日時の終わり（この日時を含む）。null なら、その端の条件なし */
	private LocalDateTime sentTo;

	/** 結果。null なら条件なし（すべて） */
	private ReminderResult result;

	/** 飛ばす件数（(page-1)×件数。桁あふれしないよう long） */
	private long offset;

	/** 取り出す件数 */
	private int limit;
}

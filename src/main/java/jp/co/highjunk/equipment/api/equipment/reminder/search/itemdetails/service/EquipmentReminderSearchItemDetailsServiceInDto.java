package jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.service;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.constant.ReminderResultFilter;
import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import lombok.Getter;

/**
 * E-04 で Service に渡す値（詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md の2.5）。Controller が RestInDto から作る。
 * DB と照らして確かめることはない（いない人の氏名で探しても、0件になるだけ）ので、チェック用アノテーションは付けない。
 * 警告は使わない（super の第2引数は false）。
 */
@Getter
public class EquipmentReminderSearchItemDetailsServiceInDto extends BaseServiceInDto {

	/** 宛先の氏名のキーワード（前後の空白を取り除いたもの）。null なら絞らない */
	private final String recipientNameKeyword;

	/** 送った日の期間の始め（この日を含む）。null なら条件なし */
	private final LocalDate sentFrom;

	/** 送った日の期間の終わり（この日を含む）。null なら条件なし */
	private final LocalDate sentTo;

	/** 結果 */
	private final ReminderResultFilter result;

	/** 何ページ目か（1以上） */
	private final int page;

	public EquipmentReminderSearchItemDetailsServiceInDto(String recipientNameKeyword, LocalDate sentFrom, LocalDate sentTo,
			ReminderResultFilter result, int page, Long loginUserId) {
		super(loginUserId, false);
		this.recipientNameKeyword = recipientNameKeyword;
		this.sentFrom = sentFrom;
		this.sentTo = sentTo;
		this.result = result;
		this.page = page;
	}
}

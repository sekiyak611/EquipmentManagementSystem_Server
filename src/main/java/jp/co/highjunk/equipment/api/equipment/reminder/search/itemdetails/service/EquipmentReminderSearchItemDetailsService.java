package jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.service;

import jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.model.EquipmentReminderSearchItemDetailsRestOutDto;

/**
 * E-04 催促の宛先ごとの記録を探すの業務の処理（詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md）。
 */
public interface EquipmentReminderSearchItemDetailsService {

	/**
	 * 催促の宛先ごとの記録を、条件で絞り込んで、送った日時の新しい順に、50件ずつ返す。
	 * 条件に合うものがなければ、items は空（誤りにしない）。
	 */
	EquipmentReminderSearchItemDetailsRestOutDto search(EquipmentReminderSearchItemDetailsServiceInDto serviceInDto);
}

package jp.co.highjunk.equipment.api.equipment.reminder.search.item.service;

import jp.co.highjunk.equipment.api.equipment.reminder.search.item.model.EquipmentReminderSearchItemRestOutDto;

/**
 * E-03 直近の催促の結果の業務の処理（中身は EquipmentReminderSearchItemServiceImpl。
 * 詳細設計 equipment/reminder/E-03_直近の催促の結果.md）。
 */
public interface EquipmentReminderSearchItemService {

	/**
	 * 対象の月がいちばん新しい催促の実行の結果を返す。宛先が0人の月も、送っている途中の回も含む。
	 * 催促の実行が1件もなければ null。
	 */
	EquipmentReminderSearchItemRestOutDto search();
}

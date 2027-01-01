package jp.co.highjunk.equipment.api.equipment.reminder.search.item.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.reminder.search.item.model.EquipmentReminderSearchItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.reminder.search.item.service.EquipmentReminderSearchItemService;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import lombok.RequiredArgsConstructor;

/**
 * E-03 直近の催促の結果（詳細設計 equipment/reminder/E-03_直近の催促の結果.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentReminderSearchItemController {

	private final EquipmentReminderSearchItemService service;

	/**
	 * 直近の催促の結果を返す。催促の記録が1件もなければ、data は null。
	 * 受け取る値がないので、ServiceInDto は作らない（CLAUDE.md 5章）。
	 */
	@GetMapping("/api/reminder-runs/latest")
	@PreAuthorize("hasAuthority('REMINDER_LOG_VIEW')")
	public ApiResponse<EquipmentReminderSearchItemRestOutDto> search() {
		return ApiResponse.ok(service.search());
	}
}

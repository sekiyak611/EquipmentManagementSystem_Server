package jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.model.EquipmentReminderSearchItemDetailsRestOutDto;
import jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.service.EquipmentReminderSearchItemDetailsService;
import jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.service.EquipmentReminderSearchItemDetailsServiceInDto;
import jp.co.highjunk.equipment.common.constant.ReminderResultFilter;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * E-04 催促の宛先ごとの記録を探す（詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentReminderSearchItemDetailsController {

	private final EquipmentReminderSearchItemDetailsService service;

	/**
	 * REMINDER_LOG_VIEW を持つ人だけが呼べる（10章）。
	 * result・page・sentFrom・sentTo が型に直せなければ、Spring が 400 にする（権限の確認より先。4章・9章の No.1）。
	 * 空のまま送った値（?result=&page=）は、省略と同じに扱う（2.2・12章の No.11）。
	 */
	@GetMapping("/api/reminder-logs")
	@PreAuthorize("hasAuthority('REMINDER_LOG_VIEW')")
	public ApiResponse<EquipmentReminderSearchItemDetailsRestOutDto> search(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate sentFrom,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate sentTo,
			@RequestParam(required = false) ReminderResultFilter result,
			@RequestParam(required = false) String recipientName,
			@RequestParam(defaultValue = "1") int page,
			@AuthenticationPrincipal LoginUserId user) {
		EquipmentReminderSearchItemDetailsRestInDto restInDto = EquipmentReminderSearchItemDetailsRestInDto.of(sentFrom, sentTo, result, recipientName, page);
		EquipmentReminderSearchItemDetailsServiceInDto serviceInDto = new EquipmentReminderSearchItemDetailsServiceInDto(
				restInDto.getRecipientNameKeyword(), restInDto.getSentFrom(), restInDto.getSentTo(),
				restInDto.getResult(), restInDto.getPage(), user.getUserId());
		return ApiResponse.ok(service.search(serviceInDto));
	}
}

package jp.co.highjunk.equipment.api.equipment.management.search.history.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.management.search.history.model.EquipmentManagementSearchHistoryRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.search.history.service.EquipmentManagementSearchHistoryService;
import jp.co.highjunk.equipment.api.equipment.management.search.history.service.EquipmentManagementSearchHistoryServiceInDto;
import jp.co.highjunk.equipment.common.constant.LoanHistoryFilter;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * D-01 貸出履歴を探す（詳細設計 equipment/management/D-01_貸出履歴を探す.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementSearchHistoryController {

	private final EquipmentManagementSearchHistoryService service;

	/**
	 * LOAN_HISTORY_VIEW（貸出履歴を見る）を持つ人だけが呼べる（10章）。
	 * returnStatus・page・lentFrom・lentTo が型に直せなければ、Spring が 400 にする（権限の確認より先。4章・6章・9章の No.1）。
	 * 空のまま送った値（?returnStatus=&page=）は、省略と同じに扱う（2.2・12章の No.19）。
	 * アドレスの後ろの値を RestInDto にまとめて確かめ、ServiceInDto に写して Service に渡す（12章の No.20）。
	 */
	@GetMapping("/api/loans")
	@PreAuthorize("hasAuthority('LOAN_HISTORY_VIEW')")
	public ApiResponse<EquipmentManagementSearchHistoryRestOutDto> search(
			@RequestParam(required = false) String managementNo,
			@RequestParam(required = false) String borrower,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate lentFrom,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate lentTo,
			@RequestParam(required = false) LoanHistoryFilter returnStatus,
			@RequestParam(defaultValue = "1") int page,
			@AuthenticationPrincipal LoginUserId user) {
		EquipmentManagementSearchHistoryRestInDto restInDto = EquipmentManagementSearchHistoryRestInDto.of(managementNo,
				borrower, lentFrom, lentTo, returnStatus, page);
		EquipmentManagementSearchHistoryServiceInDto serviceInDto = new EquipmentManagementSearchHistoryServiceInDto(
				restInDto.getManagementNoKeyword(), restInDto.getBorrowerKeyword(), restInDto.getLentFrom(),
				restInDto.getLentTo(), restInDto.getReturnStatus(), restInDto.getPage(), user.getUserId());
		return ApiResponse.ok(service.search(serviceInDto));
	}
}

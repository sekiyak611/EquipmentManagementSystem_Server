package jp.co.highjunk.equipment.api.equipment.management.update.history.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.equipment.management.update.history.model.EquipmentManagementUpdateHistoryRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.update.history.service.EquipmentManagementUpdateHistoryService;
import jp.co.highjunk.equipment.api.equipment.management.update.history.service.EquipmentManagementUpdateHistoryServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * D-02 貸出履歴を直す（詳細設計 equipment/management/D-02_貸出履歴を直す.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementUpdateHistoryController {

	private final EquipmentManagementUpdateHistoryService service;

	/**
	 * 直したら 200 で、data に直した貸出履歴の1件（C-07・C-08 と同じ形）を入れて返す。
	 * パスの貸出履歴のID が数でない・JSON が壊れているときは、Spring が errors なしの 400 にする（9章の No.1・2）。
	 */
	@PutMapping("/api/loans/{loanId}")
	@PreAuthorize("hasAuthority('LOAN_MANAGE')")
	public ApiResponse<EquipmentManagementUpdateHistoryRestOutDto> update(@PathVariable long loanId,
			@Valid @RequestBody EquipmentManagementUpdateHistoryRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) {
		EquipmentManagementUpdateHistoryServiceInDto serviceInDto = new EquipmentManagementUpdateHistoryServiceInDto(
				loanId, restInDto.getUserId(), restInDto.getLentOn(), restInDto.getDueOn(), restInDto.getReturnedOn(),
				restInDto.getMemo(), restInDto.getVersion(), user.getUserId());
		return ApiResponse.ok(service.update(serviceInDto));
	}
}

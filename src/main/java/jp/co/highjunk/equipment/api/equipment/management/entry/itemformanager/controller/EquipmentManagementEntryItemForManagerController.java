package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.model.EquipmentManagementEntryItemForManagerRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * C-07 総務が、ほかの人の貸出を登録する（詳細設計 equipment/management/C-07_総務の貸出登録.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementEntryItemForManagerController {

	private final EquipmentManagementEntryItemForManagerService service;

	/** 登録したら 201 で、data に作った貸出履歴の1件を入れて返す。 */
	@PostMapping("/api/equipment/{equipmentId}/loans")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('LOAN_MANAGE')")
	public ApiResponse<EquipmentManagementEntryItemForManagerRestOutDto> entry(@PathVariable long equipmentId,
			@Valid @RequestBody EquipmentManagementEntryItemForManagerRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) {
		return ApiResponse.created(service.entry(new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId,
				restInDto.getUserId(), restInDto.getLentOn(), restInDto.getDueOn(), user.getUserId())));
	}
}

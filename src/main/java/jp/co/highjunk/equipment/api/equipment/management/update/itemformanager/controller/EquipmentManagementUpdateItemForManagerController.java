package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.model.EquipmentManagementUpdateItemForManagerRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * C-08 総務が、返却を登録する（詳細設計 equipment/management/C-08_総務の返却登録.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementUpdateItemForManagerController {

	private final EquipmentManagementUpdateItemForManagerService service;

	/** 備品の今の貸出の返却を登録したら 200 で、data に返却を登録した貸出履歴の1件を入れて返す。 */
	@PostMapping("/api/equipment/{equipmentId}/return")
	@PreAuthorize("hasAuthority('LOAN_MANAGE')")
	public ApiResponse<EquipmentManagementUpdateItemForManagerRestOutDto> returnItem(@PathVariable long equipmentId,
			@Valid @RequestBody EquipmentManagementUpdateItemForManagerRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) {
		return ApiResponse.ok(service.returnItem(new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId,
				restInDto.getReturnedOn(), restInDto.getMemo(), user.getUserId())));
	}
}

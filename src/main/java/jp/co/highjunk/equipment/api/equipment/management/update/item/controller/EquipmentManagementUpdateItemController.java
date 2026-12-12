package jp.co.highjunk.equipment.api.equipment.management.update.item.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.equipment.management.update.item.model.EquipmentManagementUpdateItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * C-04 備品を変える（詳細設計 equipment/management/C-04_備品を変える.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementUpdateItemController {

	private final EquipmentManagementUpdateItemService service;

	/** 変えたら 200 で、data に変えたあとの備品（C-01 の1件と同じ形）を入れて返す。 */
	@PutMapping("/api/equipment/{id}")
	@PreAuthorize("hasAuthority('EQUIPMENT_UPDATE')")
	public ApiResponse<EquipmentManagementUpdateItemRestOutDto> update(@PathVariable long id,
			@Valid @RequestBody EquipmentManagementUpdateItemRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) {
		EquipmentManagementUpdateItemServiceInDto serviceInDto = new EquipmentManagementUpdateItemServiceInDto(id,
				restInDto.getVersion(), restInDto.getCategoryId(), restInDto.getStatus(), restInDto.getMaker(),
				restInDto.getModel(), restInDto.getSerialNo(), restInDto.getSize(), restInDto.getResolution(),
				restInDto.getHeightAdjustable(), restInDto.getPivot(), restInDto.getPurchasedOn(),
				restInDto.getWarrantyUntil(), restInDto.getDisposedOn(), restInDto.getNote(), user.getUserId());
		return ApiResponse.ok(service.update(serviceInDto));
	}
}

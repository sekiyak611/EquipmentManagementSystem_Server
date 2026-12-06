package jp.co.highjunk.equipment.api.equipment.management.delete.item.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemService;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * C-05 備品を削除する（詳細設計 equipment/management/C-05_備品を削除する.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementDeleteItemController {

	private final EquipmentManagementDeleteItemService service;

	/**
	 * 削除したら 200 で、data は null（API設計 2.4）。管理状態が「廃棄」「不明」で、warningConfirmed が false のときは、
	 * 削除せずに、200 と警告の形で返す（WarningException。GlobalExceptionHandler。API設計 2.4.1）。
	 * 本文を受け取らず、返す値もないので、RestInDto・RestOutDto は作らない。
	 */
	@DeleteMapping("/api/equipment/{id}")
	@PreAuthorize("hasAuthority('EQUIPMENT_DELETE')")
	public ApiResponse<Void> delete(@PathVariable long id,
			@RequestParam(defaultValue = "false") boolean warningConfirmed,
			@AuthenticationPrincipal LoginUserId user) {
		service.delete(new EquipmentManagementDeleteItemServiceInDto(id, user.getUserId(), warningConfirmed));
		return ApiResponse.ok(null);
	}
}

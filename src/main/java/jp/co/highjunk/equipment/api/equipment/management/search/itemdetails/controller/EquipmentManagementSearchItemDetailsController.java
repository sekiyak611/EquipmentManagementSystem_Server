package jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.model.EquipmentManagementSearchItemDetailsRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.service.EquipmentManagementSearchItemDetailsService;
import jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.service.EquipmentManagementSearchItemDetailsServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import lombok.RequiredArgsConstructor;

/**
 * C-02 備品1件と、その備品の貸出履歴（新しい順に5件）を返す（詳細設計 equipment/management/C-02_備品1件を返す.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementSearchItemDetailsController {

	private final EquipmentManagementSearchItemDetailsService service;

	/**
	 * ログインしていれば全員が呼べる（権限項目は要らない。2026-11-28 に人が決めた。C-01 と同じ）。本文・クエリは受け取らないので、
	 * RestInDto は作らない。ログインしていない人には、パスの id が数でなくても 401 が先に返る（Spring Security が先に止める）。
	 */
	@GetMapping("/api/equipment/{id}")
	@PreAuthorize("isAuthenticated()")
	public ApiResponse<EquipmentManagementSearchItemDetailsRestOutDto> searchDetails(@PathVariable long id) {
		return ApiResponse.ok(service.searchDetails(new EquipmentManagementSearchItemDetailsServiceInDto(id)));
	}
}

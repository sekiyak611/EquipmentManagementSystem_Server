package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.model.EquipmentMineSearchAvailableItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.service.EquipmentMineSearchAvailableItemService;
import jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.service.EquipmentMineSearchAvailableItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import lombok.RequiredArgsConstructor;

/**
 * B-05 借りられる備品を探す（詳細設計 equipment/mine/B-05_借りられる備品を探す.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentMineSearchAvailableItemController {

	private final EquipmentMineSearchAvailableItemService service;

	/**
	 * 権限項目 LOAN_SELF があれば呼べる。借りられる備品は、だれが開いても同じなので、ログインしている人の ID は使わない（10章）。
	 * アドレスの後ろの値を RestInDto にまとめて確かめ、ServiceInDto に写して Service に渡す。
	 */
	@GetMapping("/api/me/available-equipment")
	@PreAuthorize("hasAuthority('LOAN_SELF')")
	public ApiResponse<EquipmentMineSearchAvailableItemRestOutDto> search(
			@RequestParam(required = false) String keyword,
			@RequestParam(required = false) Long categoryId,
			@RequestParam(defaultValue = "1") int page) {
		EquipmentMineSearchAvailableItemRestInDto restInDto = EquipmentMineSearchAvailableItemRestInDto.of(keyword,
				categoryId, page);
		return ApiResponse.ok(service.search(new EquipmentMineSearchAvailableItemServiceInDto(restInDto.getCategoryId(),
				restInDto.getKeywordPattern(), restInDto.getPage())));
	}
}

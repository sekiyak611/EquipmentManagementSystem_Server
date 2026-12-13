package jp.co.highjunk.equipment.api.equipment.mine.entry.item.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.model.EquipmentMineEntryItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.service.EquipmentMineEntryItemService;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.service.EquipmentMineEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * B-02 備品を借りる（詳細設計 equipment/mine/B-02_備品を借りる.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentMineEntryItemController {

	private final EquipmentMineEntryItemService service;

	/** 借りたら 201 で、data に作った貸出履歴の1件（B-01 の items の1件と同じ形）を入れて返す。借用者はログインしている人。 */
	@PostMapping("/api/me/loans")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('LOAN_SELF')")
	public ApiResponse<EquipmentMineEntryItemRestOutDto> entry(
			@Valid @RequestBody EquipmentMineEntryItemRestInDto restInDto, @AuthenticationPrincipal LoginUserId user) {
		return ApiResponse.created(service.entry(
				new EquipmentMineEntryItemServiceInDto(restInDto.getEquipmentId(), restInDto.getDueOn(), user.getUserId())));
	}
}

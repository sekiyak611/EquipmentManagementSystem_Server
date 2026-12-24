package jp.co.highjunk.equipment.api.role.entry.item.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.role.entry.item.model.RoleEntryItemRestOutDto;
import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemService;
import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * H-03 権限を作る（詳細設計 role/H-03_権限を作る.md）。
 */
@RestController
@RequiredArgsConstructor
public class RoleEntryItemController {

	private final RoleEntryItemService service;

	/** 作ったら 201 で、data に作った権限を入れて返す。 */
	@PostMapping("/api/roles")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('PERMISSION_MANAGE')")
	public ApiResponse<RoleEntryItemRestOutDto> entry(@Valid @RequestBody RoleEntryItemRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) {
		RoleEntryItemServiceInDto serviceInDto = new RoleEntryItemServiceInDto(restInDto.getName(),
				restInDto.getPermissionCodes(), user.getUserId());
		return ApiResponse.created(service.entry(serviceInDto));
	}
}

package jp.co.highjunk.equipment.api.role.update.item.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.role.update.item.model.RoleUpdateItemRestOutDto;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemService;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * H-04 権限を変える（詳細設計 role/H-04_権限を変える.md）。
 */
@RestController
@RequiredArgsConstructor
public class RoleUpdateItemController {

	private final RoleUpdateItemService service;

	/** 変えたら 200 で、data に変えた権限を入れて返す。パスの id が数でないときは 400。 */
	@PutMapping("/api/roles/{id}")
	@PreAuthorize("hasAuthority('PERMISSION_MANAGE')")
	public ApiResponse<RoleUpdateItemRestOutDto> update(@PathVariable long id,
			@Valid @RequestBody RoleUpdateItemRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) {
		RoleUpdateItemServiceInDto serviceInDto = new RoleUpdateItemServiceInDto(id, restInDto.getName(),
				restInDto.getPermissionCodes(), restInDto.getVersion(), user.getUserId());
		return ApiResponse.ok(service.update(serviceInDto));
	}
}

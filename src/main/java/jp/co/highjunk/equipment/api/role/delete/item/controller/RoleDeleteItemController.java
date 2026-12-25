package jp.co.highjunk.equipment.api.role.delete.item.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.role.delete.item.service.RoleDeleteItemService;
import jp.co.highjunk.equipment.api.role.delete.item.service.RoleDeleteItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * H-05 権限を消す（詳細設計 role/H-05_権限を消す.md）。
 */
@RestController
@RequiredArgsConstructor
public class RoleDeleteItemController {

	private final RoleDeleteItemService service;

	/** 消したら 200 で、data は null（API設計 2.4）。本文を受け取らないので、RestInDto・RestOutDto は作らない。 */
	@DeleteMapping("/api/roles/{id}")
	@PreAuthorize("hasAuthority('PERMISSION_MANAGE')")
	public ApiResponse<Void> delete(@PathVariable long id, @AuthenticationPrincipal LoginUserId user) {
		service.delete(new RoleDeleteItemServiceInDto(id, user.getUserId()));
		return ApiResponse.ok(null);
	}
}

package jp.co.highjunk.equipment.api.user.delete.item.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.user.delete.item.service.UserDeleteItemService;
import jp.co.highjunk.equipment.api.user.delete.item.service.UserDeleteItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * G-05 ユーザを削除する（詳細設計 user/G-05_ユーザを削除する.md）。
 */
@RestController
@RequiredArgsConstructor
public class UserDeleteItemController {

	private final UserDeleteItemService service;

	/** 削除したら 200 で、data は null（API設計 2.4）。本文を受け取らないので、RestInDto・RestOutDto は作らない。 */
	@DeleteMapping("/api/users/{id}")
	@PreAuthorize("hasAuthority('USER_DELETE')")
	public ApiResponse<Void> delete(@PathVariable long id, @AuthenticationPrincipal LoginUserId user) {
		service.delete(new UserDeleteItemServiceInDto(id, user.getUserId()));
		return ApiResponse.ok(null);
	}
}

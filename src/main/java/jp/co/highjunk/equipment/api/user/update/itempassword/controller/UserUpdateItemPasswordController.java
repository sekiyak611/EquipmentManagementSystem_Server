package jp.co.highjunk.equipment.api.user.update.itempassword.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.user.update.itempassword.model.UserUpdateItemPasswordRestOutDto;
import jp.co.highjunk.equipment.api.user.update.itempassword.service.UserUpdateItemPasswordService;
import jp.co.highjunk.equipment.api.user.update.itempassword.service.UserUpdateItemPasswordServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * G-06 パスワード設定用のリンクを送り直す（詳細設計 user/G-06_パスワード設定用のリンクを送り直す.md）。
 */
@RestController
@RequiredArgsConstructor
public class UserUpdateItemPasswordController {

	private final UserUpdateItemPasswordService service;

	/**
	 * DM を送れなくても 200 で、data の dmSent を false にして返す。本文は受け取らない。
	 * パスの id は users.id（内部のID）で、ユーザID（userCode）ではない。
	 */
	@PostMapping("/api/users/{id}/password-link")
	@PreAuthorize("hasAuthority('USER_UPDATE')")
	public ApiResponse<UserUpdateItemPasswordRestOutDto> update(@PathVariable long id,
			@AuthenticationPrincipal LoginUserId user) {
		return ApiResponse.ok(service.update(new UserUpdateItemPasswordServiceInDto(id, user.getUserId())));
	}
}

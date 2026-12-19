package jp.co.highjunk.equipment.api.user.search.itemdetails.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.user.search.itemdetails.model.UserSearchItemDetailsRestOutDto;
import jp.co.highjunk.equipment.api.user.search.itemdetails.service.UserSearchItemDetailsService;
import jp.co.highjunk.equipment.api.user.search.itemdetails.service.UserSearchItemDetailsServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * G-02 ユーザ1人を返す（詳細設計 user/G-02_ユーザ1人を返す.md）。
 */
@RestController
@RequiredArgsConstructor
public class UserSearchItemDetailsController {

	private final UserSearchItemDetailsService service;

	/**
	 * USER_VIEW か USER_UPDATE のどちらかを持っていれば呼べる（S-15 の編集を開ける人が、中の読み込みで 403 にならないように。10章）。
	 * パスの id が数でないときは、権限の確認より前に 400 になる（9章の No.1）。
	 * パスの id は users.id（内部のID）で、ユーザID（userCode）ではない。
	 */
	@GetMapping("/api/users/{id}")
	@PreAuthorize("hasAnyAuthority('USER_VIEW', 'USER_UPDATE')")
	public ApiResponse<UserSearchItemDetailsRestOutDto> searchDetails(@PathVariable long id,
			@AuthenticationPrincipal LoginUserId user) {
		return ApiResponse.ok(service.searchDetails(new UserSearchItemDetailsServiceInDto(id, user.getUserId())));
	}
}

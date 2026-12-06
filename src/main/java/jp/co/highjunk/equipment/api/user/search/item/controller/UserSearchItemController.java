package jp.co.highjunk.equipment.api.user.search.item.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.user.search.item.model.UserSearchItemRestOutDto;
import jp.co.highjunk.equipment.api.user.search.item.service.UserSearchItemService;
import jp.co.highjunk.equipment.api.user.search.item.service.UserSearchItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import lombok.RequiredArgsConstructor;

/**
 * G-01 ユーザを探す（詳細設計 user/G-01_ユーザを探す.md）。
 */
@RestController
@RequiredArgsConstructor
public class UserSearchItemController {

	private final UserSearchItemService service;

	/**
	 * USER_VIEW（ユーザを見る）を持つ人だけが呼べる（10章）。
	 * roleId・locked・page が型に直せなければ、Spring が 400 にする（権限の確認より先。4章・6章）。
	 * アドレスの後ろの値を RestInDto にまとめて確かめ、ServiceInDto に写して Service に渡す。
	 */
	@GetMapping("/api/users")
	@PreAuthorize("hasAuthority('USER_VIEW')")
	public ApiResponse<UserSearchItemRestOutDto> search(
			@RequestParam(required = false) String keyword,
			@RequestParam(required = false) Long roleId,
			@RequestParam(required = false) Boolean locked,
			@RequestParam(defaultValue = "1") int page) {
		UserSearchItemRestInDto restInDto = UserSearchItemRestInDto.of(keyword, roleId, locked, page);
		UserSearchItemServiceInDto serviceInDto = new UserSearchItemServiceInDto(restInDto.getKeyword(),
				restInDto.getRoleId(), restInDto.isLocked(), restInDto.getPage());
		return ApiResponse.ok(service.search(serviceInDto));
	}
}

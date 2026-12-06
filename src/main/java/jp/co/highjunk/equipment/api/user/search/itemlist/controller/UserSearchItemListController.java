package jp.co.highjunk.equipment.api.user.search.itemlist.controller;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.user.search.itemlist.model.UserSearchItemListRestOutDto;
import jp.co.highjunk.equipment.api.user.search.itemlist.service.UserSearchItemListService;
import jp.co.highjunk.equipment.api.user.search.itemlist.service.UserSearchItemListServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import lombok.RequiredArgsConstructor;

/**
 * G-07 借用者の候補を探す（詳細設計 user/G-07_借用者の候補を探す.md）。
 */
@RestController
@RequiredArgsConstructor
public class UserSearchItemListController {

	private final UserSearchItemListService service;

	/**
	 * LOAN_MANAGE（貸出・返却を管理する）を持つ人だけが呼べる（10章）。権限の確認は、keyword の確かめより先に動く（4章）。
	 * アドレスの後ろの値を RestInDto で確かめ、ServiceInDto に写して Service に渡す。
	 * /api/users/{id}（G-02）より、文字がそのまま書いてあるこちらのアドレスが優先される。
	 */
	@GetMapping("/api/users/options")
	@PreAuthorize("hasAuthority('LOAN_MANAGE')")
	public ApiResponse<List<UserSearchItemListRestOutDto>> search(@RequestParam(required = false) String keyword) {
		UserSearchItemListRestInDto restInDto = UserSearchItemListRestInDto.of(keyword);
		UserSearchItemListServiceInDto serviceInDto = new UserSearchItemListServiceInDto(restInDto.getKeyword());
		return ApiResponse.ok(service.search(serviceInDto));
	}
}

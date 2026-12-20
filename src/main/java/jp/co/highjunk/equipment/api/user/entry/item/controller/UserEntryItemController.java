package jp.co.highjunk.equipment.api.user.entry.item.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.user.entry.item.model.UserEntryItemRestOutDto;
import jp.co.highjunk.equipment.api.user.entry.item.service.UserEntryItemService;
import jp.co.highjunk.equipment.api.user.entry.item.service.UserEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * G-03 ユーザを登録する（詳細設計 user/G-03_ユーザを登録する.md）。
 */
@RestController
@RequiredArgsConstructor
public class UserEntryItemController {

	private final UserEntryItemService service;

	/**
	 * 登録したら 201 で、data に登録したユーザ（id・userCode・name・dmSent）を入れて返す。
	 * 権限（roleId）を入れるには、USER_CREATE に加えて PERMISSION_MANAGE も要る（入れたのに持っていなければ 403。12章の No.1）。
	 * 式の {@code #restInDto} は、引数の名前と合わせている。
	 */
	@PostMapping("/api/users")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('USER_CREATE') and (#restInDto.roleId == null or hasAuthority('PERMISSION_MANAGE'))")
	public ApiResponse<UserEntryItemRestOutDto> entry(@Valid @RequestBody UserEntryItemRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user, Authentication authentication) {
		boolean roleManager = authentication.getAuthorities().stream()
				.anyMatch(authority -> PermissionCode.PERMISSION_MANAGE.name().equals(authority.getAuthority()));
		UserEntryItemServiceInDto serviceInDto = new UserEntryItemServiceInDto(restInDto.getUserCode(),
				restInDto.getName(), restInDto.getEmail(), restInDto.getRoleId(), roleManager, user.getUserId());
		return ApiResponse.created(service.entry(serviceInDto));
	}
}

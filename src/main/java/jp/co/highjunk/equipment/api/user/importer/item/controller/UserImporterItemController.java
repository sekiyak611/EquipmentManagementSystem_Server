package jp.co.highjunk.equipment.api.user.importer.item.controller;

import java.beans.PropertyEditorSupport;
import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.user.importer.item.model.UserImporterItemRestOutDto;
import jp.co.highjunk.equipment.api.user.importer.item.service.UserImporterItemService;
import jp.co.highjunk.equipment.api.user.importer.item.service.UserImporterItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * I-01 ユーザのCSVを取り込む（詳細設計 user/I-01_ユーザのCSV取り込み.md）。
 */
@RestController
@RequiredArgsConstructor
public class UserImporterItemController {

	private final UserImporterItemService service;

	/**
	 * file という名前で、ファイルではなく文字が送られたときは、選んでいないのと同じ（E00045）にする（E-02 と同じ）。
	 */
	@InitBinder
	void initBinder(WebDataBinder binder) {
		// 受け取るのは file だけ。file.x のような名前の値は無視する
		binder.setAllowedFields("file");
		binder.registerCustomEditor(MultipartFile.class, new PropertyEditorSupport() {
			@Override
			public void setAsText(String text) {
				setValue(null);
			}
		});
	}

	/**
	 * 登録したら 201 で、data に登録した件数を入れて返す。
	 * 権限の列を使えるのは、PERMISSION_MANAGE を持つ人だけ（持たない人の取り込みは、全員が一般社員。10章）。
	 */
	@PostMapping("/api/imports/users")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('USER_CREATE')")
	public ApiResponse<UserImporterItemRestOutDto> importCsv(@Valid @ModelAttribute UserImporterItemRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user, Authentication authentication) throws IOException {
		boolean roleManager = authentication.getAuthorities().stream()
				.anyMatch(authority -> PermissionCode.PERMISSION_MANAGE.name().equals(authority.getAuthority()));
		return ApiResponse.created(service.importCsv(
				new UserImporterItemServiceInDto(restInDto.getFile().getBytes(), roleManager, user.getUserId())));
	}
}

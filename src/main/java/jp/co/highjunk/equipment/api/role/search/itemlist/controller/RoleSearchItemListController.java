package jp.co.highjunk.equipment.api.role.search.itemlist.controller;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.role.search.itemlist.model.RoleSearchItemListRestOutDto;
import jp.co.highjunk.equipment.api.role.search.itemlist.service.RoleSearchItemListService;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import lombok.RequiredArgsConstructor;

/**
 * H-06 権限項目の一覧（詳細設計 role/H-06_権限項目の一覧.md）。
 */
@RestController
@RequiredArgsConstructor
public class RoleSearchItemListController {

	private final RoleSearchItemListService service;

	/**
	 * PERMISSION_VIEW か PERMISSION_MANAGE のどちらかを持っていれば呼べる（S-17 を開ける人が、中の読み込みで 403 にならないように。API設計 3.8）。
	 * data に権限項目の配列をそのまま入れて返す（ページ分けはしない。H-06 の12章 No.2）。
	 * 受け取る値がないので、RestInDto・ServiceInDto は作らない（CLAUDE.md 5章）。
	 */
	@GetMapping("/api/permissions")
	@PreAuthorize("hasAnyAuthority('PERMISSION_VIEW', 'PERMISSION_MANAGE')")
	public ApiResponse<List<RoleSearchItemListRestOutDto>> searchList() {
		return ApiResponse.ok(service.searchList());
	}
}

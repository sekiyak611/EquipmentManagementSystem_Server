package jp.co.highjunk.equipment.api.role.search.item.controller;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.role.search.item.model.RoleSearchItemRestOutDto;
import jp.co.highjunk.equipment.api.role.search.item.service.RoleSearchItemService;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import lombok.RequiredArgsConstructor;

/**
 * H-01 権限の一覧（詳細設計 role/H-01_権限一覧.md）。
 */
@RestController
@RequiredArgsConstructor
public class RoleSearchItemController {

	private final RoleSearchItemService service;

	/**
	 * S-14・S-15 を開ける人が、中の読み込みで 403 にならないように、4つの権限項目のどれかで呼べる（API設計 3.8）。
	 * data に権限の配列をそのまま入れて返す（ページ分けはしない。H-01 の12章 No.3）。
	 * 受け取る値がないので、RestInDto・ServiceInDto は作らない（CLAUDE.md 5章）。
	 */
	@GetMapping("/api/roles")
	@PreAuthorize("hasAnyAuthority('PERMISSION_VIEW', 'USER_VIEW', 'USER_CREATE', 'USER_UPDATE')")
	public ApiResponse<List<RoleSearchItemRestOutDto>> search() {
		return ApiResponse.ok(service.search());
	}
}

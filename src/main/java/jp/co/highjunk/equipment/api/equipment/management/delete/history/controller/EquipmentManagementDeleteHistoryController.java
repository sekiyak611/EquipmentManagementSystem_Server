package jp.co.highjunk.equipment.api.equipment.management.delete.history.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.management.delete.history.service.EquipmentManagementDeleteHistoryService;
import jp.co.highjunk.equipment.api.equipment.management.delete.history.service.EquipmentManagementDeleteHistoryServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * D-03 貸出履歴を取り消す（詳細設計 equipment/management/D-03_貸出履歴を取り消す.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementDeleteHistoryController {

	private final EquipmentManagementDeleteHistoryService service;

	/**
	 * 取り消したら 200 で、data は null（API設計 2.4）。本文・クエリを受け取らず（version も送らない）、返す値もないので、
	 * RestInDto・RestOutDto は作らない。パスの貸出履歴のID が数でないときは、Spring が 400 にする（権限の確認より先。10章）。
	 */
	@DeleteMapping("/api/loans/{loanId}")
	@PreAuthorize("hasAuthority('LOAN_MANAGE')")
	public ApiResponse<Void> delete(@PathVariable long loanId, @AuthenticationPrincipal LoginUserId user) {
		service.delete(new EquipmentManagementDeleteHistoryServiceInDto(loanId, user.getUserId()));
		return ApiResponse.ok(null);
	}
}

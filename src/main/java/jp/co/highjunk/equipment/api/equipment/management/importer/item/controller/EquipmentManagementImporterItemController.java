package jp.co.highjunk.equipment.api.equipment.management.importer.item.controller;

import java.beans.PropertyEditorSupport;
import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.equipment.management.importer.item.model.EquipmentManagementImporterItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.importer.item.service.EquipmentManagementImporterItemService;
import jp.co.highjunk.equipment.api.equipment.management.importer.item.service.EquipmentManagementImporterItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * I-02 備品のCSVを取り込む（詳細設計 equipment/management/I-02_備品のCSV取り込み.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementImporterItemController {

	private final EquipmentManagementImporterItemService service;

	/**
	 * file という名前で、ファイルではなく文字が送られたときは、選んでいないのと同じ（E00045）にする（E-02・I-01 と同じ）。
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

	/** 登録したら 201 で、data に登録した件数を入れて返す。 */
	@PostMapping("/api/imports/equipment")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('EQUIPMENT_CREATE')")
	public ApiResponse<EquipmentManagementImporterItemRestOutDto> importCsv(
			@Valid @ModelAttribute EquipmentManagementImporterItemRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) throws IOException {
		return ApiResponse.created(service.importCsv(
				new EquipmentManagementImporterItemServiceInDto(restInDto.getFile().getBytes(), user.getUserId())));
	}
}

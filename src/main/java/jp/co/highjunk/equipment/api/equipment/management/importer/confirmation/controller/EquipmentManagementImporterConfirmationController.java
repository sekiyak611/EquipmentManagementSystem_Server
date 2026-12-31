package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.controller;

import java.beans.PropertyEditorSupport;
import java.io.IOException;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;
import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.model.EquipmentManagementImporterConfirmationRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.service.EquipmentManagementImporterConfirmationService;
import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.service.EquipmentManagementImporterConfirmationServiceInDto;
import jp.co.highjunk.equipment.common.error.ApiResponse;
import jp.co.highjunk.equipment.common.security.LoginUserId;
import lombok.RequiredArgsConstructor;

/**
 * E-02 確認日を入れたCSVを取り込む（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementImporterConfirmationController {

	private final EquipmentManagementImporterConfirmationService service;

	/**
	 * file という名前で、ファイルではなく文字が送られたときは、選んでいないのと同じ（E00045）にする。
	 * しないと、Spring の英語の文（Java のクラス名を含む）が、そのまま errors に入る。
	 */
	@InitBinder
	void initBinder(WebDataBinder binder) {
		// 受け取るのは file だけ。file.x のような名前の値は無視する（無視しないと、null の file の下に値を入れようとして 500 になる）
		binder.setAllowedFields("file");
		binder.registerCustomEditor(MultipartFile.class, new PropertyEditorSupport() {
			@Override
			public void setAsText(String text) {
				setValue(null);
			}
		});
	}

	/**
	 * multipart/form-data の file を受け取る。@RequestParam にしないのは、file がないときも、
	 * 入力欄の誤り（E00045）として返すため（2.3）。
	 */
	@PostMapping("/api/confirmation-csv")
	@PreAuthorize("hasAuthority('CONFIRM_CSV')")
	public ApiResponse<EquipmentManagementImporterConfirmationRestOutDto> importCsv(
			@Valid @ModelAttribute EquipmentManagementImporterConfirmationRestInDto restInDto,
			@AuthenticationPrincipal LoginUserId user) throws IOException {
		return ApiResponse.ok(service.importCsv(
				new EquipmentManagementImporterConfirmationServiceInDto(restInDto.getFile().getBytes(), user.getUserId())));
	}
}

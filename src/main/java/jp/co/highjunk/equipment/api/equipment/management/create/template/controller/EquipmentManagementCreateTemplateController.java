package jp.co.highjunk.equipment.api.equipment.management.create.template.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import jp.co.highjunk.equipment.api.equipment.management.create.template.model.EquipmentManagementCreateTemplateRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.create.template.service.EquipmentManagementCreateTemplateService;
import lombok.RequiredArgsConstructor;

/**
 * E-01 テンプレートをダウンロードする（詳細設計 equipment/management/E-01_テンプレートのダウンロード.md）。
 */
@RestController
@RequiredArgsConstructor
public class EquipmentManagementCreateTemplateController {

	private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

	private final EquipmentManagementCreateTemplateService service;

	/**
	 * CSV のファイルそのものを返す（ApiResponse の形にはしない。API設計 2.6）。受け取る値はない。
	 * produces は指定しない（Accept が application/json の呼び出しを 406 にしないため。E-01 の4章）。
	 */
	@GetMapping("/api/confirmation-csv/template")
	@PreAuthorize("hasAuthority('CONFIRM_CSV')")
	public ResponseEntity<byte[]> create() {
		EquipmentManagementCreateTemplateRestOutDto file = service.create();
		ContentDisposition disposition = ContentDisposition.attachment()
				.filename(file.getFileName(), StandardCharsets.UTF_8)
				.build();
		return ResponseEntity.ok()
				.contentType(TEXT_CSV)
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
				.body(file.getContent());
	}
}

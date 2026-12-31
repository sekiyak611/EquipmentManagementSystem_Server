package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.controller;

import org.springframework.web.multipart.MultipartFile;

import jp.co.highjunk.equipment.common.validation.CsvFile;
import lombok.Getter;
import lombok.Setter;

/**
 * E-02 で画面から受け取る値と、形式のチェック（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md の2.3・6.1）。
 * multipart の値を入れるために、setter を持つ。
 */
@Getter
@Setter
public class EquipmentManagementImporterConfirmationRestInDto {

	/** 確認日を入れた CSV。選んでいるか・拡張子・大きさを確かめる（E00045〜E00047） */
	@CsvFile
	private MultipartFile file;
}

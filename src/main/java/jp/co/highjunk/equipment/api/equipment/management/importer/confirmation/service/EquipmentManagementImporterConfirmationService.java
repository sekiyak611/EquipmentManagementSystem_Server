package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.service;

import jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.model.EquipmentManagementImporterConfirmationRestOutDto;

/**
 * E-02 確認日を入れたCSVを取り込む業務の処理（中身は EquipmentManagementImporterConfirmationServiceImpl。
 * 詳細設計 equipment/management/E-02_確認日のCSV取り込み.md）。
 */
public interface EquipmentManagementImporterConfirmationService {

	/**
	 * CSV の確認日を、備品の最終確認日にする。1行でも誤りがあれば、何も更新しない。
	 */
	EquipmentManagementImporterConfirmationRestOutDto importCsv(EquipmentManagementImporterConfirmationServiceInDto serviceInDto);
}

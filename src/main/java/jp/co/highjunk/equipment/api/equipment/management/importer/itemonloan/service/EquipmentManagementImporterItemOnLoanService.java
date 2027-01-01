package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.service;

import jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.model.EquipmentManagementImporterItemOnLoanRestOutDto;

/**
 * I-03 今貸出中の情報のCSVを取り込むの業務の処理
 * （中身は EquipmentManagementImporterItemOnLoanServiceImpl。詳細設計 equipment/management/I-03_貸出中のCSV取り込み.md）。
 */
public interface EquipmentManagementImporterItemOnLoanService {

	/**
	 * CSV の貸出を、まとめて登録する。1行でも誤りがあれば、何も登録しない。
	 *
	 * @throws jp.co.highjunk.equipment.common.error.FieldErrorException ファイルが読めない・1行目が違う（400）
	 * @throws jp.co.highjunk.equipment.common.error.CsvErrorException 行に誤りがある（400）
	 */
	EquipmentManagementImporterItemOnLoanRestOutDto importCsv(EquipmentManagementImporterItemOnLoanServiceInDto serviceInDto);
}

package jp.co.highjunk.equipment.api.equipment.management.importer.item.service;

import jp.co.highjunk.equipment.api.equipment.management.importer.item.model.EquipmentManagementImporterItemRestOutDto;

/**
 * I-02 備品のCSVを取り込むの業務の処理
 * （中身は EquipmentManagementImporterItemServiceImpl。詳細設計 equipment/management/I-02_備品のCSV取り込み.md）。
 */
public interface EquipmentManagementImporterItemService {

	/**
	 * CSV の備品を、まとめて登録する。1行でも誤りがあれば、何も登録しない。
	 *
	 * @throws jp.co.highjunk.equipment.common.error.FieldErrorException ファイルが読めない・1行目が違う（400）
	 * @throws jp.co.highjunk.equipment.common.error.CsvErrorException 行に誤りがある（400）
	 */
	EquipmentManagementImporterItemRestOutDto importCsv(EquipmentManagementImporterItemServiceInDto serviceInDto);
}

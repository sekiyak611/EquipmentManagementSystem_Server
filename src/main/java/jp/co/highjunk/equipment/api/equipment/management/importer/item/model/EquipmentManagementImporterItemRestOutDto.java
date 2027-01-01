package jp.co.highjunk.equipment.api.equipment.management.importer.item.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * I-02 で返す値（詳細設計 equipment/management/I-02_備品のCSV取り込み.md の3.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementImporterItemRestOutDto {

	/** 登録した件数 */
	private final int createdCount;
}

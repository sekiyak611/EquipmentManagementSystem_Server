package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * I-03 で返す値（詳細設計 equipment/management/I-03_貸出中のCSV取り込み.md の3.1）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementImporterItemOnLoanRestOutDto {

	/** 登録した貸出の件数 */
	private final int createdCount;
}

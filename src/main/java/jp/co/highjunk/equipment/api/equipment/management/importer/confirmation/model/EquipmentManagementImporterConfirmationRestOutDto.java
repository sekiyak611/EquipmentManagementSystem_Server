package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * E-02 で返す件数（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md の3章）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementImporterConfirmationRestOutDto {

	/** 最終確認日を更新した件数 */
	private final int updatedCount;

	/** 確認日が空だった件数 */
	private final int blankCount;

	/** 今の最終確認日より古い日付だったため、更新しなかった件数 */
	private final int olderCount;
}

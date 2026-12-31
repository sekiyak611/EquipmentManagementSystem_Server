package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import lombok.Getter;

/**
 * E-02 で Service に渡す値（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md の2.5）。
 * DB と照らす確かめは、行ごとに読んだ値が要るので、アノテーションではなく Validator で行う。
 */
@Getter
public class EquipmentManagementImporterConfirmationServiceInDto extends BaseServiceInDto {

	/** CSV のファイルの中身 */
	private final byte[] content;

	public EquipmentManagementImporterConfirmationServiceInDto(byte[] content, Long loginUserId) {
		super(loginUserId, false);
		this.content = content;
	}
}

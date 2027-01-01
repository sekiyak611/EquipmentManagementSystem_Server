package jp.co.highjunk.equipment.api.equipment.management.importer.item.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import lombok.Getter;

/**
 * I-02 で Service に渡す値（詳細設計 equipment/management/I-02_備品のCSV取り込み.md の2.5）。
 * DB と照らす確かめは、行ごとに読んだ値が要るので、アノテーションではなく Validator で行う。
 */
@Getter
public class EquipmentManagementImporterItemServiceInDto extends BaseServiceInDto {

	/** CSV のファイルの中身 */
	private final byte[] content;

	public EquipmentManagementImporterItemServiceInDto(byte[] content, Long loginUserId) {
		super(loginUserId, false);
		this.content = content;
	}
}

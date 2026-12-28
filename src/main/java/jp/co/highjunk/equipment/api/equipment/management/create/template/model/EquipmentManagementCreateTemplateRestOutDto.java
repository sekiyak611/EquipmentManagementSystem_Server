package jp.co.highjunk.equipment.api.equipment.management.create.template.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * E-01 で Service が Controller に返す入れ物（詳細設計 equipment/management/E-01_テンプレートのダウンロード.md の3章）。
 * JSON にはしない。Controller が、ファイルとして返す。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementCreateTemplateRestOutDto {

	/** ダウンロードするファイルの名前。 */
	private final String fileName;

	/** ファイルの中身（BOM を含む）。 */
	private final byte[] content;
}

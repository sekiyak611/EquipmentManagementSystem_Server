package jp.co.highjunk.equipment.api.equipment.management.create.template.service;

import jp.co.highjunk.equipment.api.equipment.management.create.template.model.EquipmentManagementCreateTemplateRestOutDto;

/**
 * E-01 テンプレートをダウンロードする業務の処理（中身は EquipmentManagementCreateTemplateServiceImpl。
 * 詳細設計 equipment/management/E-01_テンプレートのダウンロード.md）。
 */
public interface EquipmentManagementCreateTemplateService {

	/**
	 * 確認用テンプレートの CSV を作る。出すのは、管理中で、貸出中でない備品（管理番号の順）。
	 * 対象が0件なら、見出しだけの CSV。
	 */
	EquipmentManagementCreateTemplateRestOutDto create();
}

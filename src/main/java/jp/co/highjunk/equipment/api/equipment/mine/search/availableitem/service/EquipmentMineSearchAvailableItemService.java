package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.service;

import jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.model.EquipmentMineSearchAvailableItemRestOutDto;

/**
 * B-05 借りられる備品を探すの業務の処理（中身は EquipmentMineSearchAvailableItemServiceImpl。詳細設計 equipment/mine/B-05_借りられる備品を探す.md）。
 */
public interface EquipmentMineSearchAvailableItemService {

	/** 条件に合う、借りられる備品の、指定したページを返す。 */
	EquipmentMineSearchAvailableItemRestOutDto search(EquipmentMineSearchAvailableItemServiceInDto serviceInDto);
}

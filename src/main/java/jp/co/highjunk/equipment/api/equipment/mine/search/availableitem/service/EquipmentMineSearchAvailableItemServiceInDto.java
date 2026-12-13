package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.service;

import lombok.Getter;

/**
 * B-05 で Service に渡す値（詳細設計 equipment/mine/B-05_借りられる備品を探す.md の2.5）。Controller が RestInDto から作る。
 * DB と照らして確かめることはない（ない種別で絞っても、0件になるだけ）。ログインしている人の ID は使わない。
 */
@Getter
public class EquipmentMineSearchAvailableItemServiceInDto {

	/** 種別のID。null なら絞らない */
	private final Long categoryId;

	/** キーワードの LIKE の形。null なら絞らない */
	private final String keywordPattern;

	/** 何ページ目か（1以上） */
	private final int page;

	public EquipmentMineSearchAvailableItemServiceInDto(Long categoryId, String keywordPattern, int page) {
		this.categoryId = categoryId;
		this.keywordPattern = keywordPattern;
		this.page = page;
	}
}

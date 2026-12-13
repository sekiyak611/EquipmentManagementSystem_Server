package jp.co.highjunk.equipment.dao.entity.custom;

import java.util.List;

import lombok.Getter;
import lombok.Setter;

/**
 * 借りられる備品を探す条件（EquipmentCustomMapper#countAvailableBySearch・selectAvailableBySearch に渡す。
 * 詳細設計 equipment/mine/B-05_借りられる備品を探す.md 7章）。
 * テーブルの1行ではないので、手で書く Mapper の形として dao.entity.custom に置く（CLAUDE.md 4.1）。
 */
@Getter
@Setter
public class AvailableEquipmentSearchCondition {

	/** 種別のID。null なら絞らない */
	private Long categoryId;

	/** 除く備品のID（貸出中の備品）。null・空なら除かない */
	private List<Long> lentEquipmentIds;

	/** キーワードの LIKE の形（%小文字のキーワード%。% _ ! には ! を付けたもの）。null なら絞らない */
	private String keywordPattern;

	/** 読む件数 */
	private int limit;

	/** 飛ばす件数（(page - 1) × 件数。page が大きくても溢れないよう long） */
	private long offset;
}

package jp.co.highjunk.equipment.dao.entity.custom;

import lombok.Getter;
import lombok.Setter;

/**
 * ユーザを探す条件（UserCustomMapper#countBySearch・selectBySearch に渡す。詳細設計 user/G-01_ユーザを探す.md 7章）。
 * テーブルの1行ではないので、手で書く Mapper の形として dao.entity.custom に置く（CLAUDE.md 4.1）。
 */
@Getter
@Setter
public class UserSearchCondition {

	/** 権限のID。null なら絞らない */
	private Long roleId;

	/** true なら、ロック中（locked_at が空でない）のユーザだけ。false なら絞らない */
	private boolean lockedOnly;

	/** keyword の LIKE の形（%小文字の keyword%。% _ ! には ! を付けたもの）。null なら絞らない */
	private String keywordPattern;

	/** 読む件数 */
	private int limit;

	/** 飛ばす件数（(page-1)×件数。桁あふれしないよう long。G-01 の12章 No.10） */
	private long offset;
}

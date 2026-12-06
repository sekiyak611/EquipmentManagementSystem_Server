package jp.co.highjunk.equipment.api.user.search.item.service;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-01 で Service に渡す値（詳細設計 user/G-01_ユーザを探す.md の2.5）。Controller が RestInDto から作る。
 * DB と照らして確かめることはない（ない権限で絞っても、0件になるだけ）ので、チェック用アノテーションは付けない。
 */
@Getter
@AllArgsConstructor
public class UserSearchItemServiceInDto {

	/** keyword（前後の空白を取り除き、小文字にしたもの）。null なら絞らない */
	private final String keyword;

	/** 権限のID。null なら絞らない */
	private final Long roleId;

	/** true なら、ロック中だけ */
	private final boolean lockedOnly;

	/** 何ページ目か（1以上） */
	private final int page;
}

package jp.co.highjunk.equipment.api.user.search.itemlist.service;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-07 で Service に渡す値（詳細設計 user/G-07_借用者の候補を探す.md の2.5）。Controller が RestInDto から作る。
 * DB と照らして確かめることはないので、チェック用アノテーションは付けない。
 */
@Getter
@AllArgsConstructor
public class UserSearchItemListServiceInDto {

	/** keyword（前後の空白を取り除き、小文字にしたもの）。null なら絞らない */
	private final String keyword;
}

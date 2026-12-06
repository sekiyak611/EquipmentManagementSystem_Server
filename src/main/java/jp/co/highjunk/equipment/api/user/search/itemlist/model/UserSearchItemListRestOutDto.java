package jp.co.highjunk.equipment.api.user.search.itemlist.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-07 の返す値の1件（借用者の候補。詳細設計 user/G-07_借用者の候補を探す.md の3章）。
 * data には、この1件の配列をそのまま入れる。権限・ロックの状態・version・パスワード関係の列は返さない。
 */
@Getter
@AllArgsConstructor
public class UserSearchItemListRestOutDto {

	/** ユーザのID（貸出の登録・修正で、借用者として送り返す） */
	private final long id;

	/** 氏名 */
	private final String name;

	/** メールアドレス（小文字で保存されている） */
	private final String email;
}

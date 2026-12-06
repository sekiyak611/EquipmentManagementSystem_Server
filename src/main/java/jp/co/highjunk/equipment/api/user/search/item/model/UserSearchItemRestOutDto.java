package jp.co.highjunk.equipment.api.user.search.item.model;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-01 の返す値（API設計 2.5 のページ分けの形。詳細設計 user/G-01_ユーザを探す.md の3章）。
 */
@Getter
@AllArgsConstructor
public class UserSearchItemRestOutDto {

	/** このページのユーザ */
	private final List<Item> items;

	/** 何ページ目か */
	private final int page;

	/** 1ページの件数（50） */
	private final int size;

	/** 条件に合うユーザの数 */
	private final long totalCount;

	/** ページの数（0件なら 0） */
	private final int totalPages;

	/** items の1件。パスワード関係の列・version・削除した日時は返さない（G-01 の3.1） */
	@Getter
	@AllArgsConstructor
	public static class Item {

		/** ユーザのID */
		private final long id;

		/** 氏名 */
		private final String name;

		/** メールアドレス（小文字で保存されている） */
		private final String email;

		/** 権限の名前 */
		private final String roleName;

		/** 借りている備品の数（返却日が空で、取り消されていない貸出履歴の数） */
		private final long loanCount;

		/** ロック中か（locked_at が空でなければ true） */
		private final boolean locked;
	}
}

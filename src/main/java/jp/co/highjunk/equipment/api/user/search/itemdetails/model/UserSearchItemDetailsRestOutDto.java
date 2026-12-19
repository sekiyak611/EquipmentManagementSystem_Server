package jp.co.highjunk.equipment.api.user.search.itemdetails.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-02 で返すユーザ1人（詳細設計 user/G-02_ユーザ1人を返す.md の3章）。data にこれを入れる。
 * パスワードの値・ロックの状態・削除や作成・更新の記録は返さない（3.1）。
 */
@Getter
@AllArgsConstructor
public class UserSearchItemDetailsRestOutDto {

	/** ユーザの ID（users.id） */
	private final long id;

	/** ユーザID。編集では表示だけ（変えられない。画面設計 18章） */
	private final String userCode;

	/** 氏名 */
	private final String name;

	/** メールアドレス（保存してある値。小文字にそろえてある） */
	private final String email;

	/** 権限の ID。名前は返さない（S-15 は、H-01 の権限の一覧から選ぶため） */
	private final long roleId;

	/** ユーザを変える（G-04）ときに送り返す番号（API設計 2.7 の楽観ロック） */
	private final int version;
}

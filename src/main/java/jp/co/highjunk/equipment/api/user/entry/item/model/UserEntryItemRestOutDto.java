package jp.co.highjunk.equipment.api.user.entry.item.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-03 で返す、登録したユーザ（詳細設計 user/G-03_ユーザを登録する.md の3章）。
 * メールアドレス・権限のID・version・パスワード関係の列は返さない（画面は、登録のあと S-14 に移るだけで使わない）。
 */
@Getter
@AllArgsConstructor
public class UserEntryItemRestOutDto {

	/** 内部のID（G-02・G-04・G-06 のパスに使う） */
	private final long id;

	/** ユーザID */
	private final String userCode;

	/** 氏名（画面の「登録しました（山田太郎）」の括弧の中） */
	private final String name;

	/** パスワード設定用のリンクをDMで送れたか。false のとき、画面は「登録しましたが、SlackのDMを送れませんでした。…」を出す */
	private final boolean dmSent;
}

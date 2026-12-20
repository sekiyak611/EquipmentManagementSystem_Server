package jp.co.highjunk.equipment.api.user.entry.item.service;

import jp.co.highjunk.equipment.common.passwordlink.IssuedPasswordLink;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * UserEntryItemRegistrar#register が返す値の入れ物：登録したユーザと、作ったパスワード設定用のリンク
 * （詳細設計 user/G-03_ユーザを登録する.md の4章の6-6・12章の No.18）。
 * link には合言葉が入っているので、ログに出さない。
 */
@Getter
@RequiredArgsConstructor
public class UserEntryItemRegistered {

	/** 登録したユーザ（id が入っている） */
	private final User user;

	/** 作ったパスワード設定用のリンク（用途 REGISTER） */
	private final IssuedPasswordLink link;
}

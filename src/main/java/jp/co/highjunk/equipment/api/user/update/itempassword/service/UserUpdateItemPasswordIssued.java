package jp.co.highjunk.equipment.api.user.update.itempassword.service;

import jp.co.highjunk.equipment.common.passwordlink.IssuedPasswordLink;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * UserUpdateItemPasswordLinkRegistrar#register が返す値の入れ物：読んだユーザと、作ったパスワード設定用のリンク。
 * link には合言葉が入っているので、ログに出さない。
 */
@Getter
@RequiredArgsConstructor
public class UserUpdateItemPasswordIssued {

	/** リンクを送る相手 */
	private final User user;

	/** 作ったパスワード設定用のリンク（用途 RESEND） */
	private final IssuedPasswordLink link;
}

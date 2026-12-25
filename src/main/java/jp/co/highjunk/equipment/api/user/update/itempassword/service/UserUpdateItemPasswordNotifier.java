package jp.co.highjunk.equipment.api.user.update.itempassword.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.config.AppProperties;
import jp.co.highjunk.equipment.common.passwordlink.IssuedPasswordLink;
import jp.co.highjunk.equipment.common.slack.SlackDirectMessage;
import jp.co.highjunk.equipment.common.slack.SlackSendResult;
import jp.co.highjunk.equipment.common.slack.SlackSender;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * G-06：パスワード設定用のリンクを、本人にSlackのDM（画面設計 9章の⑧）で送る（詳細設計の11章）。
 * {@code @Transactional} の外（書き込みが確定したあと）で呼ぶ（CLAUDE.md 5章）。
 */
@Component
@RequiredArgsConstructor
public class UserUpdateItemPasswordNotifier {

	private static final Logger log = LoggerFactory.getLogger(UserUpdateItemPasswordNotifier.class);

	/** DMの見出し（画面設計 9章の⑧） */
	static final String TITLE = "【備品管理】パスワード設定のご案内";

	private final SlackSender slackSender;

	private final AppProperties appProperties;

	/**
	 * DMを送る。送れなかったとき（USER_NOT_FOUND・FAILED）は、ログに WARN で残す（見出し・本文・リンクは出さない）。
	 *
	 * @return 送れたか（SENT のとき true）。ServiceImpl が、200 の dmSent に入れる
	 */
	public boolean notifyLink(User user, IssuedPasswordLink link) {
		SlackSendResult result = slackSender.sendDirectMessage(user.getEmail(),
				new SlackDirectMessage(TITLE, body(link)));
		if (result != SlackSendResult.SENT) {
			log.warn("パスワード設定用のリンクのDMを送れませんでした（userId={}、結果={}）", user.getId(), result);
			return false;
		}
		return true;
	}

	/** 本文：総務が送ったこと、リンクと有効期限（分）、期限が切れたとき（パスワードは書かない）。 */
	private String body(IssuedPasswordLink link) {
		long minutes = appProperties.passwordLink().resetValidity().toMinutes();
		return "総務が、パスワード設定用のリンクを送りました。\n"
				+ "次のリンクから、新しいパスワードを設定してください（有効期限：" + minutes + "分）。\n"
				+ link.getLinkUrl() + "\n\n"
				+ "期限が切れたときは、ログイン画面の「パスワードを忘れた方はこちら」から設定できます。";
	}
}

package jp.co.highjunk.equipment.api.user.entry.item.service;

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
 * G-03：登録したユーザに、パスワード設定用のリンクをSlackのDM（画面設計 9章の②）で送る
 * （詳細設計 user/G-03_ユーザを登録する.md の11章）。
 * {@code @Transactional} の外（書き込みが確定したあと）で呼ぶ（CLAUDE.md 5章）。
 */
@Component
@RequiredArgsConstructor
public class UserEntryItemNotifier {

	private static final Logger log = LoggerFactory.getLogger(UserEntryItemNotifier.class);

	/** DMの見出し（画面設計 9章の②） */
	static final String TITLE = "【備品管理】アカウント登録のお知らせ";

	private final SlackSender slackSender;

	private final AppProperties appProperties;

	/**
	 * DMを送る。送れなかったとき（USER_NOT_FOUND・FAILED）は、ログに WARN で残す（見出し・本文・リンクは出さない）。
	 *
	 * @return 送れたか（SENT のとき true）。ServiceImpl が、201 の dmSent に入れる
	 */
	public boolean notifyRegistered(User user, IssuedPasswordLink link) {
		SlackSendResult result = slackSender.sendDirectMessage(user.getEmail(),
				new SlackDirectMessage(TITLE, body(link)));
		if (result != SlackSendResult.SENT) {
			log.warn("パスワード設定用のリンクのDMを送れませんでした（userId={}、結果={}）", user.getId(), result);
			return false;
		}
		return true;
	}

	/** 本文：登録されたこと、リンクと有効期限（日）、期限が切れたとき（パスワードは書かない）。 */
	private String body(IssuedPasswordLink link) {
		long days = appProperties.passwordLink().registrationValidity().toDays();
		return "備品管理システムに登録されました。\n"
				+ "次のリンクから、パスワードを設定してください（有効期限：" + days + "日）。\n"
				+ link.getLinkUrl() + "\n\n"
				+ "期限が切れたときは、ログイン画面の「パスワードを忘れた方はこちら」から設定できます。";
	}
}

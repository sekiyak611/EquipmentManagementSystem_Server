package jp.co.highjunk.equipment.batch.reminder;

import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.config.AppProperties;
import jp.co.highjunk.equipment.common.slack.SlackDirectMessage;
import lombok.RequiredArgsConstructor;

/**
 * 催促のDM（画面設計 9章の⑤）を作る（詳細設計 batch/reminder/reminder.md 1.7）。
 */
@Component
@RequiredArgsConstructor
public class ReminderMessageFactory {

	private static final String TITLE = "【備品管理】今月の備品の確認をお願いします";

	private final AppProperties appProperties;

	public SlackDirectMessage create(ReminderTarget target) {
		String body = "今月まだ確認していない備品が " + target.getItems().size() + "件 あります。\n"
				+ "手元にあることを確かめて、「自分の備品」で「確認した」を押してください。\n"
				+ "\n"
				+ target.getItems().stream().map(ReminderMessageFactory::line).collect(Collectors.joining("\n")) + "\n"
				+ "\n"
				+ "自分の備品：\n"
				+ linkUrl() + "\n"
				+ "\n"
				+ "手元に見当たらない場合は、総務に連絡してください。";
		return new SlackDirectMessage(TITLE, body);
	}

	/** 一覧の1行。「・」のあとに、管理番号・種別・メーカー・モデルを半角の空白でつなぐ（未記入の項目は書かない）。 */
	private static String line(ReminderItem item) {
		return "・" + Stream.of(item.getManagementNo(), item.getCategoryName(), item.getMaker(), item.getModel())
				.filter(value -> value != null && !value.isEmpty())
				.map(ReminderMessageFactory::escape)
				.collect(Collectors.joining(" "));
	}

	/** Slack が、リンクや呼びかけの書き方と読まないようにする。「&」を最初に置き換える。 */
	private static String escape(String value) {
		return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** `<app.base-url>/my-equipment`（S-05 自分の備品）。base-url の終わりの「/」は除く。 */
	private String linkUrl() {
		String base = appProperties.baseUrl();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		return base + "/my-equipment";
	}
}

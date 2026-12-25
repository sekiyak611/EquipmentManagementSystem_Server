package jp.co.highjunk.equipment.api.user.update.itempassword.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-06 で返す値（詳細設計の3.1）。リンク・合言葉は返さない。
 */
@Getter
@AllArgsConstructor
public class UserUpdateItemPasswordRestOutDto {

	/** DM を送れたか。Slack のユーザーが見つからない・送れなかったときは false */
	private final boolean dmSent;
}

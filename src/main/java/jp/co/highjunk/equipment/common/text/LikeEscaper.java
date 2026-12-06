package jp.co.highjunk.equipment.common.text;

/**
 * SQL の LIKE で探す文字の、特別な文字（% と _）を、ふつうの文字として探せるようにする部品。
 * 「50%」のような文字で、すべての行が出てしまわないようにするため（C-01 の12章 No.6、G-07 の12章 No.5、G-01 の12章 No.5）。
 * 3つの API（C-01・G-07・G-01）が同じ処理を使うので、common に置く（java.md 5章。2026-12-06 に人が決めた）。
 * SQL 側は、{@code LIKE #{pattern} ESCAPE '!'} と書く（打ち消しの印は ! に決めている）。
 */
public final class LikeEscaper {

	/** 打ち消しの印。SQL の {@code ESCAPE '!'} と同じ文字にする */
	public static final char ESCAPE_CHAR = '!';

	private LikeEscaper() {
	}

	/**
	 * LIKE の特別な文字（% と _）と、印にする ! の前に ! を付ける。
	 * 先に ! を直さないと、あとで付けた ! まで二重にしてしまうので、! を最初に直す。
	 *
	 * @param keyword 探す文字（null にしない）
	 * @return 特別な文字を打ち消した文字
	 */
	public static String escape(String keyword) {
		return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
	}
}

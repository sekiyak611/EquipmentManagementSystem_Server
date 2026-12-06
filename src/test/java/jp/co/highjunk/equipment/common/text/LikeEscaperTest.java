package jp.co.highjunk.equipment.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * LikeEscaper のテスト（部品。データベースは使わない）。
 */
@DisplayName("LikeEscaper")
class LikeEscaperTest {

	@Test
	@DisplayName("ふつうの文字は、そのまま")
	void plainTextIsUnchanged() {
		assertThat(LikeEscaper.escape("yamada")).isEqualTo("yamada");
		assertThat(LikeEscaper.escape("山田 太郎")).isEqualTo("山田 太郎");
	}

	@Test
	@DisplayName("% と _ の前に ! を付ける")
	void escapesPercentAndUnderscore() {
		assertThat(LikeEscaper.escape("50%")).isEqualTo("50!%");
		assertThat(LikeEscaper.escape("a_b")).isEqualTo("a!_b");
	}

	@Test
	@DisplayName("印の ! も、! を付けて打ち消す（先に ! を直す）")
	void escapesTheEscapeCharItself() {
		assertThat(LikeEscaper.escape("a!b")).isEqualTo("a!!b");
		assertThat(LikeEscaper.escape("!%_")).isEqualTo("!!!%!_");
	}
}

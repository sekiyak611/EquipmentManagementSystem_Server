package jp.co.highjunk.equipment.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import jp.co.highjunk.equipment.common.config.AppProperties;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * LoginFailureRecorder（パスワードの間違いを数える）のテスト。
 * Criteria 移行（ZPOP-453）で、読み方を selectByPrimaryKey から UserCriteria#findById（削除済みを除く）に変えた。
 * 変えたあとの動き（詳細設計 criteria.md 9章 No.4）を確かめる。この変更は、人の確認がまだ（No.4 は「まだ」）。
 * 人が「削除済みも読む（IncludingDeleted を足す）」案を選んだら、削除済みの場合の期待値を、決まったとおりに直す。
 * 削除済みのユーザは、incrementFailedLoginCount が 0 を返した所で終わるので、findById の経路には届かない（設計どおり）。
 */
@DisplayName("LoginFailureRecorder")
class LoginFailureRecorderTest extends CriteriaTestBase {

	@Autowired
	LoginFailureRecorder loginFailureRecorder;

	@Autowired
	AppProperties appProperties;

	@Test
	@DisplayName("recordPasswordFailure：しきい値に届くまでは、数えるだけ（空を返す）。届いたら、ロックして、リンク（LOCK）を返す。ロック済みは、もう数えない")
	void locksAtThreshold() {
		long id = user("山田", "yamada@example.com", null);
		int threshold = appProperties.lockThreshold();

		for (int i = 1; i < threshold; i++) {
			assertThat(loginFailureRecorder.recordPasswordFailure(id)).isEmpty();
		}
		assertThat(failedCount(id)).isEqualTo(threshold - 1);
		assertThat(lockedAt(id)).isNull();

		assertThat(loginFailureRecorder.recordPasswordFailure(id)).isPresent();
		assertThat(lockedAt(id)).isNotNull();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND purpose = 'LOCK'",
				Long.class, id)).isEqualTo(1L);

		assertThat(loginFailureRecorder.recordPasswordFailure(id)).isEmpty();
		assertThat(failedCount(id)).isEqualTo(threshold);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND purpose = 'LOCK'",
				Long.class, id)).isEqualTo(1L);
	}

	@Test
	@DisplayName("recordPasswordFailure：削除済みのユーザは、数えず、ロックせず、リンクも作らない（空を返す）")
	void deletedUserIsNotCounted() {
		long deleted = user("削除済み", "deleted@example.com", NOW);

		assertThat(loginFailureRecorder.recordPasswordFailure(deleted)).isEmpty();

		assertThat(failedCount(deleted)).isEqualTo(0);
		assertThat(lockedAt(deleted)).isNull();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ?", Long.class, deleted)).isEqualTo(0L);
	}

	@Test
	@DisplayName("resetFailures：失敗の回数を 0 に戻す")
	void resetFailures() {
		long id = user("山田", "yamada@example.com", null);
		jdbc.update("UPDATE users SET failed_login_count = 2 WHERE id = ?", id);

		loginFailureRecorder.resetFailures(id);

		assertThat(failedCount(id)).isEqualTo(0);
	}

	int failedCount(long id) {
		return jdbc.queryForObject("SELECT failed_login_count FROM users WHERE id = ?", Integer.class, id);
	}

	Object lockedAt(long id) {
		return jdbc.queryForMap("SELECT locked_at AS value FROM users WHERE id = ?", id).get("value");
	}
}

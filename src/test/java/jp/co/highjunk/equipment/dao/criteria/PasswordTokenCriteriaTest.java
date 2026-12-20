package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.dao.entity.PasswordToken;
import jp.co.highjunk.equipment.dao.entity.PasswordTokenExample;
import jp.co.highjunk.equipment.dao.mapper.PasswordTokenMapper;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * PasswordTokenCriteria（password_tokens の DB の読み書き）のテスト（詳細設計 criteria.md 4.2・6章 No.4）。
 * 合言葉の期限・使用済み・無効の決まりは、A-04・A-06 の API のテストでも確かめている。ここでは、条件そのものを確かめる。
 */
@DisplayName("PasswordTokenCriteria")
class PasswordTokenCriteriaTest extends CriteriaTestBase {

	private static final String HASH_A = "a".repeat(64);

	private static final String HASH_B = "b".repeat(64);

	@Autowired
	PasswordTokenCriteria passwordTokenCriteria;

	@Autowired
	PasswordTokenMapper mapper;

	@Test
	@DisplayName("insert・findByTokenHash：足した行をハッシュで読める。ないハッシュは null。同じハッシュは DuplicateKeyException が通る")
	void insertAndFind() {
		long userId = user("山田", "yamada@example.com", null);

		assertThat(passwordTokenCriteria.insert(token(userId, HASH_A, "INITIAL", NOW.plusHours(1), NOW))).isEqualTo(1);

		PasswordToken found = passwordTokenCriteria.findByTokenHash(HASH_A);
		assertThat(found.getUserId()).isEqualTo(userId);
		assertThat(found.getPurpose()).isEqualTo("INITIAL");
		assertThat(passwordTokenCriteria.findByTokenHash(HASH_B)).isNull();
		assertThatThrownBy(() -> passwordTokenCriteria.insert(token(userId, HASH_A, "RESET", NOW.plusHours(1), NOW)))
				.isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	@DisplayName("markUsed：期限内で、使っていない・無効でない行だけ使用済みにして 1 を返す。2回目・無効は 0（例外にしない）")
	void markUsed() {
		long userId = user("山田", "yamada@example.com", null);
		long valid = insert(userId, HASH_A, NOW.plusHours(1), NOW);
		long revoked = insert(userId, "c".repeat(64), NOW.plusHours(1), NOW);
		jdbc.update("UPDATE password_tokens SET revoked_at = ? WHERE id = ?", NOW, revoked);

		assertThat(passwordTokenCriteria.markUsed(valid, NOW)).isEqualTo(1);
		assertThat(passwordTokenCriteria.markUsed(valid, NOW)).isEqualTo(0);
		assertThat(passwordTokenCriteria.markUsed(revoked, NOW)).isEqualTo(0);
		assertThat(passwordTokenCriteria.markUsed(999_999_999L, NOW)).isEqualTo(0);
		assertThat(passwordTokenCriteria.findByTokenHash(HASH_A).getUsedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("markUsed：期限の境目。期限（expires_at）が今より1秒後なら使える。ちょうど今・1秒前は使えない（0）")
	void markUsedExpiryBoundary() {
		long userId = user("山田", "yamada@example.com", null);
		long oneSecondLeft = insert(userId, HASH_A, NOW.plusSeconds(1), NOW.minusHours(1));
		long exactlyNow = insert(userId, HASH_B, NOW, NOW.minusHours(1));
		long oneSecondAgo = insert(userId, "c".repeat(64), NOW.minusSeconds(1), NOW.minusHours(1));

		assertThat(passwordTokenCriteria.markUsed(oneSecondAgo, NOW)).isEqualTo(0);
		assertThat(passwordTokenCriteria.markUsed(exactlyNow, NOW)).isEqualTo(0);
		assertThat(passwordTokenCriteria.markUsed(oneSecondLeft, NOW)).isEqualTo(1);
	}

	@Test
	@DisplayName("revokeActiveByUserId：その人の、使っていない・無効でない行だけを無効にして、件数を返す。ほかの人・使用済みは変えない")
	void revokeActiveByUserId() {
		long userId = user("山田", "yamada@example.com", null);
		long other = user("別の人", "other@example.com", null);
		long active1 = insert(userId, HASH_A, NOW.plusHours(1), NOW);
		long active2 = insert(userId, HASH_B, NOW.plusHours(1), NOW);
		long used = insert(userId, "c".repeat(64), NOW.plusHours(1), NOW);
		jdbc.update("UPDATE password_tokens SET used_at = ? WHERE id = ?", NOW, used);
		long othersToken = insert(other, "d".repeat(64), NOW.plusHours(1), NOW);

		assertThat(passwordTokenCriteria.revokeActiveByUserId(userId, NOW.plusMinutes(1))).isEqualTo(2);

		assertThat(revokedAt(active1)).isNotNull();
		assertThat(revokedAt(active2)).isNotNull();
		assertThat(revokedAt(used)).isNull();
		assertThat(revokedAt(othersToken)).isNull();
		assertThat(passwordTokenCriteria.revokeActiveByUserId(userId, NOW.plusMinutes(2))).isEqualTo(0);
	}

	@Test
	@DisplayName("revokeActiveByUserId：用途が違っても（INITIAL・RESET・LOCK）、その人の有効なリンクをすべて無効にする（common.md 3.14）")
	void revokeActiveByUserIdIgnoresPurpose() {
		long userId = user("山田", "yamada@example.com", null);
		passwordTokenCriteria.insert(token(userId, HASH_A, "INITIAL", NOW.plusHours(1), NOW));
		passwordTokenCriteria.insert(token(userId, HASH_B, "RESET", NOW.plusHours(1), NOW));
		passwordTokenCriteria.insert(token(userId, "c".repeat(64), "LOCK", NOW.plusHours(1), NOW));

		assertThat(passwordTokenCriteria.revokeActiveByUserId(userId, NOW.plusMinutes(1))).isEqualTo(3);

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND revoked_at IS NULL",
				Long.class, userId)).isEqualTo(0L);
	}

	@Test
	@DisplayName("revokeActiveByUserId：前のリンクが1つもない人（まだリンクを作っていない・使用済みだけ）は、書き換えの SQL を出さず、0 を返す（2段階の、0件のとき。common.md 3.14 の3。ZPOP-467）")
	void revokeActiveByUserIdWhenNone() {
		long never = user("初めての人", "never@example.com", null);
		long onlyUsed = user("使用済みだけ", "used@example.com", null);
		long used = insert(onlyUsed, HASH_A, NOW.plusHours(1), NOW);
		jdbc.update("UPDATE password_tokens SET used_at = ? WHERE id = ?", NOW, used);
		long other = user("別の人", "other@example.com", null);
		long othersToken = insert(other, HASH_B, NOW.plusHours(1), NOW);
		PasswordTokenMapper watching = mock(PasswordTokenMapper.class, AdditionalAnswers.delegatesTo(mapper));
		PasswordTokenCriteria criteria = new PasswordTokenCriteria(watching);

		assertThat(criteria.revokeActiveByUserId(never, NOW.plusMinutes(1))).isEqualTo(0);
		assertThat(criteria.revokeActiveByUserId(onlyUsed, NOW.plusMinutes(1))).isEqualTo(0);

		// 書き換え（UPDATE）を、1度も出していない。これが、索引の隙間にロックをかけない、という2段階の中心
		verify(watching, never()).updateByExampleSelective(any(PasswordToken.class), any(PasswordTokenExample.class));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ?", Long.class, never)).isEqualTo(0L);
		assertThat(revokedAt(used)).isNull();
		assertThat(revokedAt(othersToken)).isNull();
	}

	@Test
	@DisplayName("revokeActiveByUserId：先に読んだあと、書き換えるまでの間に、使用済み・無効になったリンクは、変えない（書き換えの条件 used_at・revoked_at が空、を再び確かめる。ZPOP-467）")
	void revokeActiveByUserIdKeepsLinksChangedAfterTheRead() {
		long userId = user("山田", "yamada@example.com", null);
		long stillActive = insert(userId, HASH_A, NOW.plusHours(1), NOW);
		long usedMeanwhile = insert(userId, HASH_B, NOW.plusHours(1), NOW);
		long revokedMeanwhile = insert(userId, "c".repeat(64), NOW.plusHours(1), NOW);
		// 先の読みが、3つとも有効と見た状態にする（読んだあとで、2つが変わったことにする）
		List<PasswordToken> readEarlier = List.of(mapper.selectByPrimaryKey(stillActive),
				mapper.selectByPrimaryKey(usedMeanwhile), mapper.selectByPrimaryKey(revokedMeanwhile));
		jdbc.update("UPDATE password_tokens SET used_at = ? WHERE id = ?", NOW, usedMeanwhile);
		jdbc.update("UPDATE password_tokens SET revoked_at = ? WHERE id = ?", NOW.minusMinutes(1), revokedMeanwhile);
		PasswordTokenMapper delegating = mock(PasswordTokenMapper.class, AdditionalAnswers.delegatesTo(mapper));
		doReturn(readEarlier).when(delegating).selectByExample(any(PasswordTokenExample.class));

		int revoked = new PasswordTokenCriteria(delegating).revokeActiveByUserId(userId, NOW.plusMinutes(5));

		assertThat(revoked).isEqualTo(1);
		assertThat(revokedAt(stillActive)).isEqualTo(NOW.plusMinutes(5));
		assertThat(revokedAt(usedMeanwhile)).isNull();
		assertThat(revokedAt(revokedMeanwhile)).isEqualTo(NOW.minusMinutes(1));
	}

	@Test
	@DisplayName("existsCreatedAfter：その人の、その用途の行が、threshold より後に作られていれば true（ちょうど同じ時刻は false）")
	void existsCreatedAfter() {
		long userId = user("山田", "yamada@example.com", null);
		insert(userId, HASH_A, NOW.plusHours(1), NOW);

		assertThat(passwordTokenCriteria.existsCreatedAfter(userId, "INITIAL", NOW.minusSeconds(1))).isTrue();
		assertThat(passwordTokenCriteria.existsCreatedAfter(userId, "INITIAL", NOW)).isFalse();
		assertThat(passwordTokenCriteria.existsCreatedAfter(userId, "RESET", NOW.minusSeconds(1))).isFalse();
		assertThat(passwordTokenCriteria.existsCreatedAfter(999_999_999L, "INITIAL", NOW.minusSeconds(1))).isFalse();
	}

	@Test
	@DisplayName("deleteAll：全部の行を消して、消した件数を返す")
	void deleteAll() {
		long userId = user("山田", "yamada@example.com", null);
		insert(userId, HASH_A, NOW.plusHours(1), NOW);
		insert(userId, HASH_B, NOW.plusHours(1), NOW);

		assertThat(passwordTokenCriteria.deleteAll()).isGreaterThanOrEqualTo(2);

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens", Long.class)).isEqualTo(0L);
	}

	long insert(long userId, String hash, LocalDateTime expiresAt, LocalDateTime createdAt) {
		passwordTokenCriteria.insert(token(userId, hash, "INITIAL", expiresAt, createdAt));
		return lastInsertId();
	}

	PasswordToken token(long userId, String hash, String purpose, LocalDateTime expiresAt, LocalDateTime createdAt) {
		PasswordToken row = new PasswordToken();
		row.setUserId(userId);
		row.setTokenHash(hash);
		row.setPurpose(purpose);
		row.setExpiresAt(expiresAt);
		row.setCreatedAt(createdAt);
		return row;
	}

	Object revokedAt(long id) {
		return jdbc.queryForMap("SELECT revoked_at AS value FROM password_tokens WHERE id = ?", id).get("value");
	}
}

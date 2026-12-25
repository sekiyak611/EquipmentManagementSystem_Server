package jp.co.highjunk.equipment.common.passwordlink;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import jp.co.highjunk.equipment.common.constant.PasswordLinkPurpose;
import jp.co.highjunk.equipment.testsupport.AuthApiTestBase;

/**
 * パスワード設定用のリンクを作る部品（詳細設計 common.md 3.14）のテスト。データベースを使う（テストのあとに元に戻す）。
 */
@DisplayName("common.passwordlink パスワード設定用のリンクを作る")
class PasswordLinkIssuerApiTest extends AuthApiTestBase {

	private static final String PREFIX = "http://localhost:8080/password-set?token=";

	@Autowired
	PasswordLinkIssuer issuer;

	private String tokenOf(IssuedPasswordLink link) {
		assertThat(link.getLinkUrl()).startsWith(PREFIX);
		return link.getLinkUrl().substring(PREFIX.length());
	}

	private List<Map<String, Object>> rows(long userId) {
		return jdbc.queryForList("SELECT * FROM password_tokens WHERE user_id = ? ORDER BY id", userId);
	}

	private long minutesToExpire(Map<String, Object> row) {
		return jdbc.queryForObject(
				"SELECT TIMESTAMPDIFF(MINUTE, created_at, expires_at) FROM password_tokens WHERE id = ?",
				Long.class, row.get("id"));
	}

	@Test
	@DisplayName("リンクは <app.base-url>/password-set?token=<合言葉（43文字）>")
	void linkUrl() {
		IssuedPasswordLink link = issuer.issue(userId(IPPAN), PasswordLinkPurpose.LOCK);

		assertThat(tokenOf(link)).matches("[A-Za-z0-9_-]{43}");
		assertThat(link.getPurpose()).isEqualTo(PasswordLinkPurpose.LOCK);
	}

	@Test
	@DisplayName("データベースに入るのはハッシュだけ。合言葉そのものはどの列にも入らない")
	void storesOnlyHash() {
		long userId = userId(IPPAN);
		IssuedPasswordLink link = issuer.issue(userId, PasswordLinkPurpose.RESET);

		String token = tokenOf(link);
		List<Map<String, Object>> rows = rows(userId);
		assertThat(rows).hasSize(1);
		Map<String, Object> row = rows.get(0);
		assertThat(row.get("token_hash")).isEqualTo(PasswordLinkTokens.hash(token));
		assertThat(row.get("purpose")).isEqualTo("RESET");
		assertThat(row.get("used_at")).isNull();
		assertThat(row.get("revoked_at")).isNull();
		assertThat(row.values().stream().map(String::valueOf)).noneMatch(v -> v.contains(token));
	}

	@Test
	@DisplayName("有効期限：RESET・LOCK・RESEND は30分、REGISTER は3日（作った日時から）")
	void validityByPurpose() {
		long userId = userId(IPPAN);
		issuer.issue(userId, PasswordLinkPurpose.RESET);
		issuer.issue(userId, PasswordLinkPurpose.LOCK);
		issuer.issue(userId, PasswordLinkPurpose.REGISTER);
		issuer.issue(userId, PasswordLinkPurpose.RESEND);

		List<Map<String, Object>> rows = rows(userId);
		assertThat(rows).hasSize(4);
		assertThat(minutesToExpire(rows.get(0))).isEqualTo(30);
		assertThat(minutesToExpire(rows.get(1))).isEqualTo(30);
		assertThat(minutesToExpire(rows.get(2))).isEqualTo(3 * 24 * 60);
		assertThat(rows.get(3).get("purpose")).isEqualTo("RESEND");
		assertThat(minutesToExpire(rows.get(3))).isEqualTo(30);
	}

	@Test
	@DisplayName("新しく作ると、その人の前のリンクは無効になる（用途が違っても）。新しいリンクは有効のまま")
	void revokesPreviousLinks() {
		long userId = userId(IPPAN);
		issuer.issue(userId, PasswordLinkPurpose.RESET);
		issuer.issue(userId, PasswordLinkPurpose.LOCK);

		List<Map<String, Object>> rows = rows(userId);
		assertThat(rows).hasSize(2);
		assertThat(rows.get(0).get("revoked_at")).isNotNull();
		assertThat(rows.get(1).get("revoked_at")).isNull();
	}

	@Test
	@DisplayName("使い終わったリンクの revoked_at は書き換えない。ほかの人のリンクも変えない")
	void keepsUsedAndOthers() {
		long ippan = userId(IPPAN);
		long soumu = userId(SOUMU);
		issuer.issue(ippan, PasswordLinkPurpose.RESET);
		issuer.issue(soumu, PasswordLinkPurpose.RESET);
		change("UPDATE password_tokens SET used_at = " + NOW + " WHERE user_id = ?", ippan);

		issuer.issue(ippan, PasswordLinkPurpose.LOCK);

		List<Map<String, Object>> ippanRows = rows(ippan);
		assertThat(ippanRows.get(0).get("revoked_at")).isNull();
		assertThat(ippanRows.get(0).get("used_at")).isNotNull();
		assertThat(rows(soumu).get(0).get("revoked_at")).isNull();
	}

	@Test
	@DisplayName("合言葉は毎回違い、ハッシュも重ならない")
	void differentEachTime() {
		long userId = userId(IPPAN);
		IssuedPasswordLink first = issuer.issue(userId, PasswordLinkPurpose.LOCK);
		IssuedPasswordLink second = issuer.issue(userId, PasswordLinkPurpose.LOCK);

		assertThat(tokenOf(first)).isNotEqualTo(tokenOf(second));
		assertThat(rows(userId)).hasSize(2);
	}

	@Test
	@DisplayName("前のリンクが1つもない人（初めて）：エラーにならず、新しいリンクが1つだけできる。前のリンクを書き換えた行はない（2段階の、0件のとき。ZPOP-467）")
	void firstLinkForUserWithoutPreviousLinks() {
		long userId = userId(IPPAN);
		assertThat(rows(userId)).isEmpty();

		issuer.issue(userId, PasswordLinkPurpose.REGISTER);

		List<Map<String, Object>> rows = rows(userId);
		assertThat(rows).hasSize(1);
		assertThat(rows.get(0).get("purpose")).isEqualTo("REGISTER");
		assertThat(rows.get(0).get("revoked_at")).isNull();
		assertThat(rows.get(0).get("used_at")).isNull();
	}

	@Test
	@DisplayName("前のリンクが複数あり、使用済み・無効のものも混ざる：有効なものだけが無効になり、使用済み・もとから無効のものは、そのまま（日時も変わらない）")
	void revokesOnlyActiveAmongMany() {
		long userId = userId(IPPAN);
		IssuedPasswordLink reset = issuer.issue(userId, PasswordLinkPurpose.RESET);
		jdbc.update("UPDATE password_tokens SET used_at = '2026-11-08 09:00:00' WHERE token_hash = ?",
				PasswordLinkTokens.hash(tokenOf(reset)));
		issuer.issue(userId, PasswordLinkPurpose.LOCK);
		issuer.issue(userId, PasswordLinkPurpose.REGISTER);
		change("UPDATE password_tokens SET revoked_at = '2026-11-08 09:30:00' WHERE purpose = 'LOCK' AND user_id = ?", userId);
		issuer.issue(userId, PasswordLinkPurpose.RESET);

		List<Map<String, Object>> rows = rows(userId);
		assertThat(rows).hasSize(4);
		// 1つ目の RESET：使用済みなので、無効の日時は入らない
		assertThat(rows.get(0).get("used_at")).isNotNull();
		assertThat(rows.get(0).get("revoked_at")).isNull();
		// 2つ目の LOCK：もとから無効。日時は変わらない
		assertThat(rows.get(1).get("revoked_at")).isEqualTo(LocalDateTime.of(2026, 11, 8, 9, 30));
		// 3つ目の REGISTER：有効だったので、無効になった
		assertThat(rows.get(2).get("revoked_at")).isNotNull();
		// 4つ目：新しいリンクは有効のまま
		assertThat(rows.get(3).get("revoked_at")).isNull();
		assertThat(rows.get(3).get("used_at")).isNull();
	}
}

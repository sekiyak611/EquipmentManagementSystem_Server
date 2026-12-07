package jp.co.highjunk.equipment.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * LoginRememberMe#remember（この端末を「ログインしたまま」にする）のテスト。
 * Criteria 移行（ZPOP-453）で、読み方を selectByPrimaryKey（削除済みも読む）から UserCriteria#findById（削除済みを除く）に変えた。
 * 変えたあとの動き（削除済みのユーザには何もしない）を確かめる。ログインに成功したばかりの、削除されていないユーザにだけ呼ぶので、
 * 実際の動きは変わらない（criteria.md 9章 No.4）。ただし No.4 は人の確認がまだ。
 * 人が「削除済みも読む（IncludingDeleted を足す）」案を選んだら、この期待値は逆になる。
 */
@DisplayName("LoginRememberMe#remember")
class LoginRememberMeTest extends CriteriaTestBase {

	@Autowired
	LoginRememberMe loginRememberMe;

	@Test
	@DisplayName("削除されていないユーザなら、クッキーを渡し、persistent_logins に1行作る")
	void remembersActiveUser() {
		long id = user("山田", "remember-yamada@example.com", null);
		MockHttpServletResponse response = new MockHttpServletResponse();

		loginRememberMe.remember(id, new MockHttpServletRequest(), response);

		assertThat(response.getCookie("remember-me")).isNotNull();
		assertThat(rows("remember-yamada@example.com")).isEqualTo(1L);
	}

	@Test
	@DisplayName("削除済みのユーザなら、何もしない（クッキーを渡さず、persistent_logins に行を作らない）")
	void ignoresDeletedUser() {
		long deleted = user("削除済み", "remember-deleted@example.com", NOW);
		MockHttpServletResponse response = new MockHttpServletResponse();

		loginRememberMe.remember(deleted, new MockHttpServletRequest(), response);

		assertThat(response.getCookie("remember-me")).isNull();
		assertThat(rows("remember-deleted@example.com")).isEqualTo(0L);
	}

	@Test
	@DisplayName("ないユーザIDなら、何もしない")
	void ignoresMissingUser() {
		MockHttpServletResponse response = new MockHttpServletResponse();

		loginRememberMe.remember(999_999_999L, new MockHttpServletRequest(), response);

		assertThat(response.getCookie("remember-me")).isNull();
	}

	long rows(String username) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM persistent_logins WHERE username = ?", Long.class, username);
	}
}

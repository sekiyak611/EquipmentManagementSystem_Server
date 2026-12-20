package jp.co.highjunk.equipment.api.user.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import jp.co.highjunk.equipment.common.constant.PasswordLinkPurpose;
import jp.co.highjunk.equipment.common.passwordlink.PasswordLinkIssuer;
import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * G-03 の、途中で失敗したときの巻き戻し（詳細設計 user/G-03_ユーザを登録する.md の4章の6・8章）のテスト。
 * users に足したあと、パスワード設定用のリンクを作るところで失敗したら、足したユーザも残らず（全部が元に戻り）、DM も送らない。
 * 巻き戻しは、テストの全体を囲むまとまり（@Transactional）の中では確かめられないので、このテストは @Transactional を付けない。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("G-03 ユーザを登録する：途中で失敗したとき")
class UserEntryItemTransactionTest {

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	FakeSlackSender slack;

	/** リンクを作る部品を、必ず失敗する偽物に置き換える。 */
	@MockitoBean
	PasswordLinkIssuer passwordLinkIssuer;

	private long maxUserId;

	@BeforeEach
	void remember() {
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
		slack.clear();
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM users WHERE id > ?", maxUserId);
		slack.clear();
	}

	@Test
	@DisplayName("リンクを作るところで失敗：500。足したユーザは残らない（users に増えた行がない）。DM は送らない")
	void rollsBackWhenLinkFails() throws Exception {
		when(passwordLinkIssuer.issue(anyLong(), any(PasswordLinkPurpose.class)))
				.thenThrow(new IllegalStateException("リンクを作れなかった（テスト用）"));
		long soumuId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		LoginUser loginUser = new LoginUser(soumuId, LocalDateTime.now());

		mockMvc.perform(post("/api/users")
				.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of())))
				.with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"userCode\":\"Tx12345\",\"name\":\"山田太郎\",\"email\":\"tx-yamada@example.com\",\"roleId\":2}"))
				.andExpect(status().isInternalServerError());

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id > ?", Integer.class, maxUserId)).isZero();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE user_code = 'Tx12345'", Integer.class)).isZero();
		assertThat(slack.findAll()).isEmpty();
	}
}

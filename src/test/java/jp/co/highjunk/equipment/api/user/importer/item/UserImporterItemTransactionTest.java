package jp.co.highjunk.equipment.api.user.importer.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * I-01 の、途中で失敗したときの巻き戻し（詳細設計 user/I-01_ユーザのCSV取り込み.md の5章 No.1・No.7、8章）のテスト。
 * 1行目を users に足したあと、2行目で失敗したら、1行目も残らないことを確かめる。
 * 巻き戻しは、テストの全体を囲むまとまり（@Transactional）の中では確かめられないので、このテストは @Transactional を付けない。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("I-01 ユーザのCSVを取り込む：途中で失敗したとき")
class UserImporterItemTransactionTest {

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@MockitoSpyBean
	UserCriteria userCriteria;

	private long maxUserId;

	@BeforeEach
	void remember() {
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM users WHERE id > ?", maxUserId);
	}

	@Test
	@DisplayName("2行目が重複禁止に当たる（確かめたあとに登録された形）：400（行のエラー）。先に足した1行目も残らない")
	void rollsBackOnDuplicateKey() throws Exception {
		doReturn(List.of()).when(userCriteria).listByUserCodes(anyCollection());
		doReturn(List.of()).when(userCriteria).listByEmails(anyCollection());

		importCsv("IT1,山田,it1@example.com,", "S00001,鈴木,it2@example.com,").andExpect(status().isBadRequest());

		// 1行目を足したあと、2行目の INSERT で重複禁止に当たったこと
		verify(userCriteria, times(2)).insert(ArgumentMatchers.any());

		assertNothingAdded();
	}

	@Test
	@DisplayName("2行目を足すところで失敗：500。先に足した1行目も残らない")
	void rollsBackOnFailure() throws Exception {
		AtomicInteger inserts = new AtomicInteger();
		doAnswer(invocation -> {
			if (inserts.incrementAndGet() == 2) {
				throw new IllegalStateException("足せなかった（テスト用）");
			}
			return invocation.callRealMethod();
		}).when(userCriteria).insert(ArgumentMatchers.any());

		importCsv("IT3,山田,it3@example.com,", "IT4,鈴木,it4@example.com,").andExpect(status().isInternalServerError());

		assertThat(inserts).hasValue(2);
		assertNothingAdded();
	}

	private ResultActions importCsv(String... lines) throws Exception {
		String content = "ユーザID,氏名,メールアドレス,権限\r\n" + String.join("\r\n", lines) + "\r\n";
		long soumuId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		LoginUser loginUser = new LoginUser(soumuId, LocalDateTime.now());
		return mockMvc.perform(multipart("/api/imports/users")
				.file(new MockMultipartFile("file", "a.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8)))
				.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of())))
				.with(CsrfTestHelper.csrfToken(mockMvc)));
	}

	private void assertNothingAdded() {
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id > ?", Integer.class, maxUserId)).isZero();
	}
}

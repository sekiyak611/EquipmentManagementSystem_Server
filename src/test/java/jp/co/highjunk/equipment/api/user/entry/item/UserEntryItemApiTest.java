package jp.co.highjunk.equipment.api.user.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.passwordlink.PasswordLinkTokens;
import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.common.slack.SentSlackMessage;
import jp.co.highjunk.equipment.common.slack.SlackDirectMessage;
import jp.co.highjunk.equipment.common.slack.SlackSendResult;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * G-03 ユーザを登録する（API設計 3.7、詳細設計 user/G-03_ユーザを登録する.md。ZPOP-267）のテスト。
 * ログインは、開発用のユーザ（総務 soumu@example.com は全部の権限項目を持ち、一般社員 ippan@example.com は USER_CREATE を持たない）の
 * LoginUser を入れて行う。権限項目は、API を呼ぶたびにデータベースから読み直される。
 * 期待する文・状態コードは、詳細設計の6章・9章、画面設計 18章のとおりに、このテストに書く（コードの定数は使わない）。
 * 書き込みは、テストが終わるたびに元に戻す（@Transactional）。失敗するテストは、ユーザ・リンク・DM が増えていないことまで確かめる。
 * 同時に動かしたときの守りは UserEntryItemLockTest、途中で失敗したときの巻き戻しは UserEntryItemTransactionTest。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("G-03 ユーザを登録する")
class UserEntryItemApiTest {

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

	static final String DENIED = "この操作を行う権限がありません。";

	static final String ROLE_REQUIRED = "権限を選んでください";

	static final String SERVER_ERROR = "問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。";

	static final String CODE_DUPLICATED = "このユーザIDはすでに使われています";

	static final String EMAIL_DUPLICATED = "このメールアドレスはすでに使われています";

	static final String EMAIL_BAD = "メールアドレスの形が正しくありません";

	static final String LINK_PREFIX = "http://localhost:8080/password-set?token=";

	/** 最初のデータの権限：総務 */
	static final long ROLE_SOUMU = 1;

	/** 最初のデータの権限：一般社員（is_default） */
	static final long ROLE_EMPLOYEE = 2;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	FakeSlackSender slack;

	// ---------------------------------------------------------------- 成功

	@Test
	@DisplayName("総務（権限を選べる）：201。data は id・userCode・name・dmSent（true）の4つ。ユーザが1行増え、パスワードは空で、作った人・日時が入る")
	void create() throws Exception {
		slack.clear();
		long soumuId = userId(SOUMU);
		int usersBefore = count("users");

		String body = send(SOUMU, json("A12345", "山田太郎", "yamada@example.com", ROLE_SOUMU))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value(201))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data.length()").value(4))
				.andExpect(jsonPath("$.data.userCode").value("A12345"))
				.andExpect(jsonPath("$.data.name").value("山田太郎"))
				.andExpect(jsonPath("$.data.dmSent").value(true))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andReturn().getResponse().getContentAsString();

		assertThat(count("users")).isEqualTo(usersBefore + 1);
		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM users WHERE user_code = 'A12345'");
		assertThat(body).contains("\"id\":" + row.get("id"));
		assertThat(row.get("name")).isEqualTo("山田太郎");
		assertThat(row.get("email")).isEqualTo("yamada@example.com");
		assertThat(((Number) row.get("role_id")).longValue()).isEqualTo(ROLE_SOUMU);
		assertThat(row.get("password_hash")).isNull();
		assertThat(row.get("failed_login_count")).isEqualTo(0);
		assertThat(row.get("locked_at")).isNull();
		assertThat(row.get("session_valid_after")).isNull();
		assertThat(row.get("deleted_at")).isNull();
		assertThat(row.get("version")).isEqualTo(0);
		assertThat(((Number) row.get("created_by")).longValue()).isEqualTo(soumuId);
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(soumuId);
		assertThat((LocalDateTime) row.get("created_at")).isNotNull().isEqualTo(row.get("updated_at"));
	}

	@Test
	@DisplayName("登録したら、パスワード設定用のリンク（REGISTER）が1つできる：期限3日、未使用、取り消されていない。合言葉そのものは保存しない")
	void createsRegisterLink() throws Exception {
		slack.clear();

		send(SOUMU, json("A12345", "山田太郎", "yamada@example.com", ROLE_EMPLOYEE)).andExpect(status().isCreated());

		long id = userIdByCode("A12345");
		List<Map<String, Object>> tokens = jdbc.queryForList("SELECT * FROM password_tokens WHERE user_id = ?", id);
		assertThat(tokens).hasSize(1);
		assertThat(tokens.get(0).get("purpose")).isEqualTo("REGISTER");
		assertThat(tokens.get(0).get("used_at")).isNull();
		assertThat(tokens.get(0).get("revoked_at")).isNull();
		assertThat(jdbc.queryForObject("SELECT TIMESTAMPDIFF(DAY, created_at, expires_at) FROM password_tokens WHERE id = ?",
				Long.class, tokens.get(0).get("id"))).isEqualTo(3);
	}

	@Test
	@DisplayName("登録したら、本人に DM を1通送る：見出し、リンク、有効期限（3日）、期限が切れたときの案内。パスワードは書かない。リンクの合言葉のハッシュが保存したものと同じ")
	void sendsDirectMessage() throws Exception {
		slack.clear();

		send(SOUMU, json("A12345", "山田太郎", "yamada@example.com", ROLE_EMPLOYEE)).andExpect(status().isCreated());

		List<SentSlackMessage> messages = slack.findAll();
		assertThat(messages).hasSize(1);
		SentSlackMessage dm = messages.get(0);
		assertThat(dm.getEmail()).isEqualTo("yamada@example.com");
		assertThat(dm.getTitle()).isEqualTo("【備品管理】アカウント登録のお知らせ");
		assertThat(dm.getBody()).contains("備品管理システムに登録されました。").contains("有効期限：3日")
				.contains("「パスワードを忘れた方はこちら」").contains(LINK_PREFIX);
		String url = dm.getBody().lines().filter(l -> l.contains("/password-set?token=")).findFirst().orElseThrow();
		String token = url.substring(url.indexOf("token=") + "token=".length()).trim();
		assertThat(jdbc.queryForObject("SELECT token_hash FROM password_tokens WHERE user_id = ?", String.class,
				userIdByCode("A12345"))).isEqualTo(PasswordLinkTokens.hash(token));
	}

	@Test
	@DisplayName("ログに「ユーザを登録しました」を残す（id・userCode・roleId）。氏名・メールアドレス・合言葉は出さない")
	void logsWithoutPersonalData(CapturedOutput output) throws Exception {
		slack.clear();

		send(SOUMU, json("Log12345", "ひみつの氏名-g03", "himitsu-g03@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isCreated());

		List<String> lines = output.getAll().lines().filter(line -> line.contains("ユーザを登録しました")).toList();
		assertThat(lines).hasSize(1);
		assertThat(lines.get(0)).contains("Log12345").contains("id=" + userIdByCode("Log12345"));
		assertThat(output.getAll()).doesNotContain("ひみつの氏名-g03").doesNotContain("himitsu-g03@example.com");
		String token = slack.findAll().get(0).getBody().lines().filter(l -> l.contains("token=")).findFirst().orElseThrow();
		assertThat(output.getAll()).doesNotContain(token.substring(token.indexOf("token=") + 6).trim());
	}

	@Test
	@DisplayName("userCode・name の前後の空白（全角も）は取り除く。email は、空白を取り除いて小文字にする。userCode の大文字・小文字は直さない")
	void normalize() throws Exception {
		slack.clear();

		send(SOUMU, json("　 Ab12345 ", "　山田 太郎 ", " Yamada@Example.COM ", ROLE_EMPLOYEE))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.userCode").value("Ab12345"))
				.andExpect(jsonPath("$.data.name").value("山田 太郎"));

		Map<String, Object> row = jdbc.queryForMap("SELECT user_code, name, email FROM users WHERE user_code = 'Ab12345'");
		assertThat(row.get("name")).isEqualTo("山田 太郎");
		assertThat(row.get("email")).isEqualTo("yamada@example.com");
		assertThat(slack.findAll().get(0).getEmail()).isEqualTo("yamada@example.com");
	}

	// ---------------------------------------------------------------- 権限を選べない人（USER_CREATE だけ）

	@Test
	@DisplayName("PERMISSION_MANAGE がない人（USER_CREATE だけ）：roleId を入れなければ 201。一般社員（is_default）の権限が付く")
	void withoutPermissionManageGetsDefaultRole() throws Exception {
		String creator = userWithPermissions("creator@example.com", "USER_CREATE");

		send(creator, "{\"userCode\":\"B12345\",\"name\":\"鈴木\",\"email\":\"suzuki@example.com\"}")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.userCode").value("B12345"));

		assertThat(roleIdOf("B12345")).isEqualTo(ROLE_EMPLOYEE);
		assertThat(jdbc.queryForObject("SELECT created_by FROM users WHERE user_code = 'B12345'", Long.class))
				.isEqualTo(userId(creator));
	}

	@Test
	@DisplayName("PERMISSION_MANAGE がない人が roleId を入れる：403「この操作を行う権限がありません。」（無視して一般社員にはしない）。足さない")
	void withoutPermissionManageWithRoleIdIsForbidden() throws Exception {
		String creator = userWithPermissions("creator@example.com", "USER_CREATE");
		slack.clear();
		int usersBefore = count("users");

		send(creator, json("B12345", "鈴木", "suzuki@example.com", ROLE_SOUMU))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED));
		send(creator, json("B12345", "鈴木", "suzuki@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isForbidden());

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("一般社員の権限（is_default）が見つからないとき（初期データが壊れている）：権限を選べない人が roleId なしで送ると 500。ユーザ・リンク・DM が増えない（詳細設計 9章 No.8）")
	void defaultRoleMissingIsServerError() throws Exception {
		String creator = userWithPermissions("creator@example.com", "USER_CREATE");
		jdbc.update("UPDATE roles SET is_default = FALSE");
		slack.clear();
		int usersBefore = count("users");

		send(creator, "{\"userCode\":\"B12345\",\"name\":\"鈴木\",\"email\":\"suzuki@example.com\"}")
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.status").value(500))
				.andExpect(jsonPath("$.message").value(SERVER_ERROR));

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("PERMISSION_MANAGE だけで USER_CREATE がない人：403。足さない")
	void withoutUserCreateIsForbidden() throws Exception {
		String creator = userWithPermissions("manager@example.com", "PERMISSION_MANAGE");
		slack.clear();
		int usersBefore = count("users");

		send(creator, json("B12345", "鈴木", "suzuki@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));
		send(creator, "{\"userCode\":\"B12345\",\"name\":\"鈴木\",\"email\":\"suzuki@example.com\"}")
				.andExpect(status().isForbidden());

		assertNothingAdded(usersBefore);
	}

	// ---------------------------------------------------------------- ログイン・権限・CSRF

	@Test
	@DisplayName("一般社員（USER_CREATE がない）：403「この操作を行う権限がありません。」。ユーザ・リンク・DM が増えない")
	void forbidden() throws Exception {
		slack.clear();
		int usersBefore = count("users");

		send(IPPAN, json("A12345", "山田太郎", "yamada@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.data").value(nullValue()));

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。足さない")
	void notLoggedIn() throws Exception {
		slack.clear();
		int usersBefore = count("users");

		mockMvc.perform(post("/api/users").with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content(json("A12345", "山田太郎", "yamada@example.com", ROLE_EMPLOYEE)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"));

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。足さない")
	void noCsrfToken() throws Exception {
		slack.clear();
		int usersBefore = count("users");

		mockMvc.perform(post("/api/users").with(login(SOUMU))
				.contentType(MediaType.APPLICATION_JSON)
				.content(json("A12345", "山田太郎", "yamada@example.com", ROLE_EMPLOYEE)))
				.andExpect(status().isForbidden());

		assertNothingAdded(usersBefore);
	}

	// ---------------------------------------------------------------- 入力の誤り（400）

	@Test
	@DisplayName("userCode が空・空白だけ・送らない：400「ユーザIDを入力してください」の1つだけ。足さない")
	void userCodeRequired() throws Exception {
		slack.clear();
		int usersBefore = count("users");
		for (String code : List.of("\"\"", "\"  \"", "\"　\"", "null")) {
			send(SOUMU, "{\"userCode\":" + code + ",\"name\":\"山田\",\"email\":\"yamada@example.com\",\"roleId\":2}")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("userCode"))
					.andExpect(jsonPath("$.errors[0].message").value("ユーザIDを入力してください"));
		}
		send(SOUMU, "{\"name\":\"山田\",\"email\":\"yamada@example.com\",\"roleId\":2}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].message").value("ユーザIDを入力してください"));

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("userCode は30文字まで：30文字は 201、31文字は 400「ユーザIDは30文字以内で入力してください」。前後の空白は数えない")
	void userCodeLength() throws Exception {
		send(SOUMU, json("a".repeat(30), "山田", "a30@example.com", ROLE_EMPLOYEE)).andExpect(status().isCreated());
		send(SOUMU, json("  " + "b".repeat(30) + "  ", "山田", "b30@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isCreated());
		send(SOUMU, json("c".repeat(31), "山田", "c31@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("userCode"))
				.andExpect(jsonPath("$.errors[0].message").value("ユーザIDは30文字以内で入力してください"));
	}

	@Test
	@DisplayName("userCode が半角の英数字以外（記号・全角・ひらがな・途中の空白）：400「ユーザIDは半角の英数字で入力してください」")
	void userCodeFormat() throws Exception {
		for (String code : List.of("A-123", "A_123", "Ａ1234", "あ1234", "A 123", "A12345!")) {
			send(SOUMU, json(code, "山田", "yamada@example.com", ROLE_EMPLOYEE))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("userCode"))
					.andExpect(jsonPath("$.errors[0].message").value("ユーザIDは半角の英数字で入力してください"));
		}
		send(SOUMU, json("Az09Za90", "山田", "ok@example.com", ROLE_EMPLOYEE)).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("userCode が31文字で全角を含む：errors に「30文字以内」と「半角の英数字」の2つ（同じ項目の誤りはすべて返す）")
	void userCodeBothErrors() throws Exception {
		send(SOUMU, json("あ".repeat(31), "山田", "yamada@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("userCode", "userCode")))
				.andExpect(jsonPath("$.errors[*].message").value(containsInAnyOrder(
						"ユーザIDは30文字以内で入力してください", "ユーザIDは半角の英数字で入力してください")));
	}

	@Test
	@DisplayName("name が空・空白だけ・送らない：400「氏名を入力してください」")
	void nameRequired() throws Exception {
		for (String name : List.of("\"\"", "\" 　 \"", "null")) {
			send(SOUMU, "{\"userCode\":\"A12345\",\"name\":" + name + ",\"email\":\"yamada@example.com\",\"roleId\":2}")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("name"))
					.andExpect(jsonPath("$.errors[0].message").value("氏名を入力してください"));
		}
	}

	@Test
	@DisplayName("name は50文字まで：50文字は 201、51文字は 400「氏名は50文字以内で入力してください」。前後の空白は数えない")
	void nameLength() throws Exception {
		send(SOUMU, json("A1", "あ".repeat(50), "n50@example.com", ROLE_EMPLOYEE)).andExpect(status().isCreated());
		send(SOUMU, json("A2", "  " + "い".repeat(50) + "  ", "n50b@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isCreated());
		send(SOUMU, json("A3", "う".repeat(51), "n51@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("name"))
				.andExpect(jsonPath("$.errors[0].message").value("氏名は50文字以内で入力してください"));
	}

	@Test
	@DisplayName("email が空・空白だけ・送らない：400「メールアドレスを入力してください」")
	void emailRequired() throws Exception {
		for (String email : List.of("\"\"", "\"  \"", "null")) {
			send(SOUMU, "{\"userCode\":\"A12345\",\"name\":\"山田\",\"email\":" + email + ",\"roleId\":2}")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("email"))
					.andExpect(jsonPath("$.errors[0].message").value("メールアドレスを入力してください"));
		}
	}

	@Test
	@DisplayName("email はメールアドレスの形：形が違えば 400「メールアドレスの形が正しくありません」")
	void emailFormat() throws Exception {
		for (String email : List.of("yamada", "yamada@", "@example.com", "ya mada@example.com", "yamada@@example.com")) {
			send(SOUMU, json("A12345", "山田", email, ROLE_EMPLOYEE))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("email"))
					.andExpect(jsonPath("$.errors[0].message").value(EMAIL_BAD));
		}
	}

	@Test
	@DisplayName("email は254文字まで：254文字は 201、255文字は 400「メールアドレスの形が正しくありません」")
	void emailLength() throws Exception {
		send(SOUMU, json("A1", "山田", emailOfLength(254), ROLE_EMPLOYEE)).andExpect(status().isCreated());
		send(SOUMU, json("A2", "山田", emailOfLength(255), ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("email"))
				.andExpect(jsonPath("$.errors[0].message").value(EMAIL_BAD));
	}

	@Test
	@DisplayName("複数の項目が誤り：すべての項目の文を errors に入れる。足さない・DM を送らない")
	void manyErrors() throws Exception {
		slack.clear();
		int usersBefore = count("users");

		send(SOUMU, "{\"userCode\":\"\",\"name\":\"\",\"email\":\"\",\"roleId\":2}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("userCode", "name", "email")));

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("JSON の形が壊れている・型が違う（roleId が文字）：400「入力内容に誤りがあります。」。足さない")
	void brokenJson() throws Exception {
		int usersBefore = count("users");

		send(SOUMU, "{\"userCode\":\"A12345\",").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		send(SOUMU, "{\"userCode\":\"A12345\",\"name\":\"山田\",\"email\":\"y@example.com\",\"roleId\":\"abc\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertThat(count("users")).isEqualTo(usersBefore);
	}

	// ---------------------------------------------------------------- 決まりに合わない（400）

	@Test
	@DisplayName("userCode が、削除されていないユーザと重なる：400。errors の userCode に「このユーザIDはすでに使われています」。足さない・DM を送らない")
	void userCodeDuplicated() throws Exception {
		insertUser("Dup001", "存在する人", "exists@example.com", null);
		slack.clear();
		int usersBefore = count("users");

		send(SOUMU, json("Dup001", "山田", "yamada@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("userCode"))
				.andExpect(jsonPath("$.errors[0].message").value(CODE_DUPLICATED));

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("userCode は大文字と小文字を区別する：「dup001」は「Dup001」と重ならない。前後の空白を取ってから比べる")
	void userCodeIsCaseSensitive() throws Exception {
		insertUser("Dup001", "存在する人", "exists@example.com", null);

		send(SOUMU, json("dup001", "山田", "yamada@example.com", ROLE_EMPLOYEE)).andExpect(status().isCreated());
		send(SOUMU, json(" Dup001 ", "鈴木", "suzuki@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].message").value(CODE_DUPLICATED));
	}

	@Test
	@DisplayName("削除済みのユーザの userCode・メールアドレスは、使い直せる（201）")
	void reuseDeleted() throws Exception {
		insertUser("Old001", "削除した人", "old@example.com", LocalDateTime.of(2026, 12, 1, 10, 0));

		send(SOUMU, json("Old001", "新しい人", "old@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.userCode").value("Old001"));

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE user_code = 'Old001'", Integer.class)).isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE user_code = 'Old001' AND deleted_at IS NULL",
				Integer.class)).isEqualTo(1);
	}

	@Test
	@DisplayName("email が、削除されていないユーザと重なる：400。errors の email に「このメールアドレスはすでに使われています」。大文字で送っても重なる")
	void emailDuplicated() throws Exception {
		slack.clear();
		int usersBefore = count("users");

		for (String email : List.of(SOUMU, SOUMU.toUpperCase(), " " + SOUMU + " ")) {
			send(SOUMU, json("A12345", "山田", email, ROLE_EMPLOYEE))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("email"))
					.andExpect(jsonPath("$.errors[0].message").value(EMAIL_DUPLICATED));
		}

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("userCode とメールアドレスの両方が重なる：errors に userCode・email の2つ（項目の順）")
	void bothDuplicated() throws Exception {
		insertUser("Dup001", "存在する人", "exists@example.com", null);

		send(SOUMU, json("Dup001", "山田", "exists@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[0].field").value("userCode"))
				.andExpect(jsonPath("$.errors[0].message").value(CODE_DUPLICATED))
				.andExpect(jsonPath("$.errors[1].field").value("email"))
				.andExpect(jsonPath("$.errors[1].message").value(EMAIL_DUPLICATED));
	}

	@Test
	@DisplayName("入力の形の誤り（400）があるときは、重なりの確かめは行わない：形の誤りだけが返る")
	void formatErrorsComeBeforeDuplicates() throws Exception {
		insertUser("Dup001", "存在する人", "exists@example.com", null);

		send(SOUMU, json("Dup001", "", "exists@example.com", ROLE_EMPLOYEE))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("name"));
	}

	@Test
	@DisplayName("権限を選べる人が roleId を入れない：400。errors の roleId に「権限を選んでください」。足さない・DM を送らない")
	void roleRequiredForRoleManager() throws Exception {
		slack.clear();
		int usersBefore = count("users");

		send(SOUMU, "{\"userCode\":\"A12345\",\"name\":\"山田\",\"email\":\"yamada@example.com\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("roleId"))
				.andExpect(jsonPath("$.errors[0].message").value(ROLE_REQUIRED));
		send(SOUMU, "{\"userCode\":\"A12345\",\"name\":\"山田\",\"email\":\"yamada@example.com\",\"roleId\":null}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("roleId"));

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("roleId が、ない権限・削除済みの権限：400。errors の roleId に「権限を選んでください」")
	void roleNotExists() throws Exception {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at, deleted_at) VALUES"
				+ " ('削除済みの権限', FALSE, NOW(), NOW(), NOW())");
		long deletedRole = jdbc.queryForObject("SELECT id FROM roles WHERE name = '削除済みの権限'", Long.class);
		slack.clear();
		int usersBefore = count("users");

		for (long role : List.of(999_999_999L, deletedRole)) {
			send(SOUMU, json("A12345", "山田", "yamada@example.com", role))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("roleId"))
					.andExpect(jsonPath("$.errors[0].message").value(ROLE_REQUIRED));
		}

		assertNothingAdded(usersBefore);
	}

	@Test
	@DisplayName("重なりと roleId の入れ忘れが一緒：重なりの誤りだけが返る（roleId の入れ忘れは重なりが直ってから）")
	void duplicatesComeBeforeRoleRequired() throws Exception {
		send(SOUMU, "{\"userCode\":\"A12345\",\"name\":\"山田\",\"email\":\"" + SOUMU + "\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("email"));
	}

	// ---------------------------------------------------------------- DM が送れなかったとき

	/** Slack のDMが送れなかったとき（詳細設計 4章の7、11章）。送れなくても、登録は残し、201 の dmSent を false にする。 */
	@Nested
	@SpringBootTest
	@AutoConfigureMockMvc
	@Transactional
	@ExtendWith(OutputCaptureExtension.class)
	@DisplayName("Slack のDMが送れなかったとき")
	class DirectMessageFailure {

		/** テストの設定では、送り手は FakeSlackSender（テスト用の偽物の Bean）。送れなかった結果を返す偽物に置き換える。 */
		@MockitoBean
		FakeSlackSender slackSender;

		private void expectRegisteredWithoutDm(SlackSendResult result, CapturedOutput output) throws Exception {
			when(slackSender.sendDirectMessage(eq("yamada@example.com"), any(SlackDirectMessage.class))).thenReturn(result);

			send(SOUMU, json("A12345", "山田太郎", "yamada@example.com", ROLE_EMPLOYEE))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.status").value(201))
					.andExpect(jsonPath("$.data.userCode").value("A12345"))
					.andExpect(jsonPath("$.data.name").value("山田太郎"))
					.andExpect(jsonPath("$.data.dmSent").value(false));

			long id = userIdByCode("A12345");
			assertThat(id).isPositive();
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE user_id = ? AND purpose = 'REGISTER'",
					Integer.class, id)).isEqualTo(1);
			String warn = output.getAll().lines().filter(l -> l.contains("送れませんでした")).findFirst().orElseThrow();
			assertThat(warn).contains("WARN").contains("userId=" + id).contains(result.name())
					.doesNotContain("yamada@example.com").doesNotContain("token=");
		}

		@Test
		@DisplayName("Slack のユーザーが見つからない（USER_NOT_FOUND）：登録は残して 201。dmSent は false。ログに WARN（メールアドレス・リンクは出さない）")
		void userNotFound(CapturedOutput output) throws Exception {
			expectRegisteredWithoutDm(SlackSendResult.USER_NOT_FOUND, output);
		}

		@Test
		@DisplayName("そのほかの失敗（FAILED）：登録は残して 201。dmSent は false。ログに WARN")
		void failed(CapturedOutput output) throws Exception {
			expectRegisteredWithoutDm(SlackSendResult.FAILED, output);
		}
	}

	// ---------------------------------------------------------------- 同時に登録されたとき

	/**
	 * 確かめ（ServiceInDto のチェック。ServiceInDtoChecker）のあとで、ほかの人がデータを変えていた場合（詳細設計 4章の6・8章）：
	 * 同じ userCode・メールアドレスが足されていた、付ける権限が削除されていた。
	 * 確かめを偽物にして素通りさせ、データベースの重複禁止と、権限の行を押さえる所に当てる。
	 */
	@Nested
	@SpringBootTest
	@AutoConfigureMockMvc
	@Transactional
	@DisplayName("確かめのあとに、ほかの人がデータを変えていたとき")
	class Race {

		@MockitoBean
		ServiceInDtoChecker serviceInDtoChecker;

		@Test
		@DisplayName("確かめのあとに権限が削除されていた：400。errors の roleId に「権限を選んでください」。ユーザ・リンク・DM は増えない（ZPOP-471）")
		void roleDeleted() throws Exception {
			jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at, deleted_at)"
					+ " VALUES ('削除済みの権限', FALSE, NOW(), NOW(), NOW())");
			long roleId = jdbc.queryForObject("SELECT id FROM roles WHERE name = '削除済みの権限'", Long.class);
			slack.clear();
			int usersBefore = count("users");

			send(SOUMU, json("A12345", "山田", "yamada@example.com", roleId))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("roleId"))
					.andExpect(jsonPath("$.errors[0].message").value(ROLE_REQUIRED));

			assertNothingAdded(usersBefore);
		}

		@Test
		@DisplayName("userCode が重複禁止に当たる：400。errors の userCode に「このユーザIDはすでに使われています」。リンク・DM は出ない")
		void userCode() throws Exception {
			insertUser("Dup001", "存在する人", "exists@example.com", null);
			slack.clear();
			int tokensBefore = count("password_tokens");

			send(SOUMU, json("Dup001", "山田", "yamada@example.com", ROLE_EMPLOYEE))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("userCode"))
					.andExpect(jsonPath("$.errors[0].message").value(CODE_DUPLICATED));

			assertThat(count("password_tokens")).isEqualTo(tokensBefore);
			assertThat(slack.findAll()).isEmpty();
		}

		@Test
		@DisplayName("メールアドレスが重複禁止に当たる：400。errors の email に「このメールアドレスはすでに使われています」")
		void email() throws Exception {
			send(SOUMU, json("A12345", "山田", SOUMU, ROLE_EMPLOYEE))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors.length()").value(1))
					.andExpect(jsonPath("$.errors[0].field").value("email"))
					.andExpect(jsonPath("$.errors[0].message").value(EMAIL_DUPLICATED));
		}
	}

	// ---------------------------------------------------------------- 足す直前に、一般社員の権限が削除されていたとき

	/**
	 * 一般社員の権限を読んだあと、押さえるまでの間に、その権限が削除されていた場合（詳細設計 4章の6-4）。
	 * 一般社員の権限は削除できないので、状態の不整合として扱う。行を押さえる所だけを差し替えて起こす。
	 */
	@Nested
	@SpringBootTest
	@AutoConfigureMockMvc
	@Transactional
	@DisplayName("足す直前に、一般社員の権限が削除されていたとき")
	class DefaultRoleGone {

		@MockitoSpyBean
		RoleCriteria roleCriteria;

		@Test
		@DisplayName("権限を選べない人が roleId なしで送る：500。ユーザ・リンク・DM は増えない（ZPOP-471）")
		void serverError() throws Exception {
			String creator = userWithPermissions("creator@example.com", "USER_CREATE");
			doReturn(null).when(roleCriteria).findIdByIdForShare(ROLE_EMPLOYEE);
			slack.clear();
			int usersBefore = count("users");

			send(creator, "{\"userCode\":\"B12345\",\"name\":\"鈴木\",\"email\":\"suzuki@example.com\"}")
					.andExpect(status().isInternalServerError())
					.andExpect(jsonPath("$.status").value(500))
					.andExpect(jsonPath("$.message").value(SERVER_ERROR));

			assertNothingAdded(usersBefore);
		}
	}

	// ---------------------------------------------------------------- 道具

	ResultActions send(String email, String json) throws Exception {
		return mockMvc.perform(post("/api/users")
				.with(login(email))
				.with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON)
				.content(json));
	}

	static String json(String userCode, String name, String email, long roleId) {
		return "{\"userCode\":\"" + userCode + "\",\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"roleId\":" + roleId
				+ "}";
	}

	RequestPostProcessor login(String email) {
		LoginUser loginUser = new LoginUser(userId(email), LocalDateTime.now());
		return authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
	}

	long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	long userIdByCode(String userCode) {
		return jdbc.queryForObject("SELECT id FROM users WHERE user_code = ? AND deleted_at IS NULL", Long.class, userCode);
	}

	long roleIdOf(String userCode) {
		return jdbc.queryForObject("SELECT role_id FROM users WHERE user_code = ?", Long.class, userCode);
	}

	int count(String table) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
	}

	/** 失敗したとき、ユーザ・リンクが増えず、DM も送られていないこと */
	void assertNothingAdded(int usersBefore) {
		assertThat(count("users")).isEqualTo(usersBefore);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_tokens WHERE purpose = 'REGISTER'", Integer.class))
				.isZero();
		assertThat(slack.findAll()).isEmpty();
	}

	void insertUser(String userCode, String name, String email, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at, deleted_at)"
				+ " VALUES (?, ?, ?, NULL, ?, NOW(), NOW(), ?)", userCode, name, email, ROLE_EMPLOYEE, deletedAt);
	}

	/** 指定した権限項目だけを持つ権限と、その権限のユーザを足し、そのユーザのメールアドレスを返す。 */
	String userWithPermissions(String email, String... permissionCodes) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())",
				"テスト用の権限-" + email);
		long roleId = jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", Long.class, "テスト用の権限-" + email);
		for (String code : permissionCodes) {
			jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, ?)", roleId, code);
		}
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at)"
				+ " VALUES (?, ?, ?, NULL, ?, NOW(), NOW())", "T" + Math.abs(email.hashCode()), "テスト用", email, roleId);
		return email;
	}

	/** 指定した長さの、形の正しいメールアドレス（ローカル部は64文字まで、ドメインの各部分は63文字まで）。 */
	static String emailOfLength(int length) {
		String local = "a".repeat(64);
		StringBuilder domain = new StringBuilder();
		int rest = length - local.length() - 1 - ".com".length();
		while (rest > 0) {
			int part = Math.min(rest, 63);
			if (domain.length() > 0) {
				domain.append('.');
				rest--;
				part = Math.min(rest, 63);
			}
			domain.append("b".repeat(part));
			rest -= part;
		}
		return local + "@" + domain + ".com";
	}
}

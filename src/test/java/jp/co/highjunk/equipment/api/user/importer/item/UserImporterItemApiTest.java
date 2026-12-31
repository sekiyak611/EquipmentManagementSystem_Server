package jp.co.highjunk.equipment.api.user.importer.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.RoleApiTestBase;

/**
 * I-01 ユーザのCSVを取り込む（詳細設計 user/I-01_ユーザのCSV取り込み.md、画面設計 21章）の API のテスト。
 * このテストが足すユーザのユーザIDの頭は「I01」、メールアドレスは「@i01.example.com」にする（最初のデータと重ならないように）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("I-01 ユーザのCSVを取り込む")
class UserImporterItemApiTest extends RoleApiTestBase {

	static final String URL = "/api/imports/users";

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String HEADER = "ユーザID,氏名,メールアドレス,権限";

	static final LocalDateTime FIXED_NOW = LocalDateTime.of(2031, 1, 1, 0, 30);

	static final int ONE_MB = 1024 * 1024;

	static final String SUCCESS = "処理が正常に完了しました。";
	static final String INPUT_ERROR = "入力内容に誤りがあります。";
	static final String ROW_ERROR = "エラーがあったため、登録していません。直してからもう一度アップロードしてください。";
	static final String DENIED = "この操作を行う権限がありません。";

	static final String CHOOSE_FILE = "ファイルを選んでください";
	static final String NOT_CSV = "CSVファイルを選んでください";
	static final String TOO_LARGE = "ファイルが大きすぎます（1MBまで）";
	static final String WRONG_HEADER = "1行目の列名が違います。ユーザID,氏名,メールアドレス,権限 の順にしてください";

	static final String CODE_REQUIRED = "ユーザIDを入力してください";
	static final String CODE_TOO_LONG = "ユーザIDは30文字以内で入力してください";
	static final String CODE_NOT_ALNUM = "ユーザIDは半角の英数字で入力してください";
	static final String CODE_IN_FILE = "同じユーザIDが複数の行にあります";
	static final String CODE_USED = "このユーザIDはすでに使われています";
	static final String NAME_REQUIRED = "氏名を入力してください";
	static final String NAME_TOO_LONG = "氏名は50文字以内で入力してください";
	static final String EMAIL_REQUIRED = "メールアドレスを入力してください";
	static final String EMAIL_WRONG = "メールアドレスの形が正しくありません";
	static final String EMAIL_IN_FILE = "同じメールアドレスが複数の行にあります";
	static final String EMAIL_USED = "このメールアドレスはすでに使われています";
	static final String NO_ROLE = "この名前の権限はありません";

	@TestBean
	Clock clock;

	@Autowired
	FakeSlackSender slack;

	@MockitoSpyBean
	UserCriteria userCriteria;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	static Clock clock() {
		return Clock.fixed(Instant.parse("2030-12-31T15:30:00Z"), ZoneId.of("Asia/Tokyo"));
	}

	@BeforeEach
	void clearSlack() {
		slack.clear();
	}

	// ---------- 成功 ----------

	@Test
	@DisplayName("成功：201。data は createdCount だけ。前後の空白を取り、メールアドレスは小文字。権限は名前で付き、空なら一般社員")
	void success() throws Exception {
		upload(csv("　I01a1 ,　佐藤 花子　, Hanako@I01.Example.com , 総務 ", "I01a2,鈴木,suzuki@i01.example.com,"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value(201))
				.andExpect(jsonPath("$.message").value(SUCCESS))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data.createdCount").value(2));

		assertThat(row("I01a1")).containsEntry("name", "佐藤 花子").containsEntry("email", "hanako@i01.example.com")
				.containsEntry("role_id", (long) SOUMU_ROLE_ID);
		assertThat(row("I01a2")).containsEntry("name", "鈴木").containsEntry("role_id", (long) IPPAN_ROLE_ID);
	}

	@Test
	@DisplayName("足す行の中身：パスワード・ロック・削除は空、失敗回数と version は 0。作った・変えた日時は今（Clock）、人はログインしている人")
	void columns() throws Exception {
		upload(csv("I01b1,山田,b1@i01.example.com,")).andExpect(status().isCreated());

		long soumu = userId(SOUMU);
		Map<String, Object> row = row("I01b1");
		assertThat(row.get("password_hash")).isNull();
		assertThat(row.get("locked_at")).isNull();
		assertThat(row.get("deleted_at")).isNull();
		assertThat(row.get("failed_login_count")).isEqualTo(0);
		assertThat(row.get("version")).isEqualTo(0);
		assertThat(row.get("created_at")).isEqualTo(FIXED_NOW);
		assertThat(row.get("updated_at")).isEqualTo(FIXED_NOW);
		assertThat(((Number) row.get("created_by")).longValue()).isEqualTo(soumu);
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(soumu);
	}

	@Test
	@DisplayName("DM を送らず、パスワード設定用のリンクも作らない（画面設計 21.1、機能一覧 F-16）")
	void noMessageAndNoLink() throws Exception {
		long tokens = count("SELECT COUNT(*) FROM password_tokens");

		upload(csv("I01c1,山田,c1@i01.example.com,")).andExpect(status().isCreated());

		assertThat(slack.findAll()).isEmpty();
		assertThat(count("SELECT COUNT(*) FROM password_tokens")).isEqualTo(tokens);
	}

	@Test
	@DisplayName("ログ：ユーザIDと権限の ID の組と件数を INFO で1行。氏名・メールアドレスは残さない")
	void log(CapturedOutput output) throws Exception {
		upload(csv("I01d1,ひみつの氏名,himitsu@i01.example.com,総務", "I01d2,鈴木,d2@i01.example.com,"))
				.andExpect(status().isCreated());

		assertThat(output.getAll().lines().filter(line -> line.contains("ユーザのCSVを取り込みました")))
				.singleElement().asString()
				.contains(" INFO ")
				.endsWith("ユーザのCSVを取り込みました（userCode=roleId [I01d1=1, I01d2=2]、2件）");
		assertThat(output.getAll()).doesNotContain("ひみつの氏名").doesNotContain("himitsu@i01.example.com");
	}

	@Test
	@DisplayName("読み方：値がすべて空の行は飛ばす。足りない列は空。5列目より右は見ない。1行目の右の空の列は無視する")
	void blankRowsAndColumns() throws Exception {
		upload(HEADER + ",,\r\n\r\n,,,\r\n 　,　,,\r\nI01e1,山田,e1@i01.example.com\r\nI01e2,鈴木,e2@i01.example.com,,備考,x\r\n")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));
	}

	@ParameterizedTest
	@ValueSource(strings = { HEADER, HEADER + "\r\n", HEADER + "\r\n,,,\r\n\r\n" })
	@DisplayName("見出しだけ（空の行だけ）：201 で 0件")
	void headerOnly(String content) throws Exception {
		upload(content).andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdCount").value(0));
	}

	@Test
	@DisplayName("BOM 付きの UTF-8 を読める")
	void utf8WithBom() throws Exception {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		content.writeBytes(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF });
		content.writeBytes(bytes(csv("I01f1,山田,f1@i01.example.com,総務")));

		upload(content.toByteArray()).andExpect(status().isCreated());

		assertThat(row("I01f1")).containsEntry("name", "山田");
	}

	@Test
	@DisplayName("Shift_JIS（CP932）を読める")
	void shiftJis() throws Exception {
		upload(csv("I01f2,髙橋 ①,f2@i01.example.com,一般社員").getBytes(Charset.forName("windows-31j")))
				.andExpect(status().isCreated());

		assertThat(row("I01f2")).containsEntry("name", "髙橋 ①");
	}

	@Test
	@DisplayName("引用符で囲んだ値（中のカンマ・改行）を読める。改行コードは LF・CR でもよい")
	void quotedValuesAndLineBreaks() throws Exception {
		upload(HEADER + "\nI01g1,\"山田, 太郎\",g1@i01.example.com,\rI01g2,\"鈴木\n花子\",g2@i01.example.com,")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));

		assertThat(row("I01g1")).containsEntry("name", "山田, 太郎");
		assertThat(row("I01g2")).containsEntry("name", "鈴木\n花子");
	}

	@Test
	@DisplayName("' で始まる値は、外さずにそのまま読む（12章の No.14）")
	void leadingQuoteIsKept() throws Exception {
		upload(csv("I01h1,'=山田,h1@i01.example.com,")).andExpect(status().isCreated());

		assertThat(row("I01h1")).containsEntry("name", "'=山田");
	}

	// ---------- ファイルのエラー ----------

	@Test
	@DisplayName("file がない：400。file の欄に「ファイルを選んでください」")
	void noFile() throws Exception {
		expectFileError(send(multipart(URL), SOUMU), CHOOSE_FILE);
	}

	@Test
	@DisplayName("ファイルを選ばずに送った（ファイル名が空）：「ファイルを選んでください」")
	void emptyFileName() throws Exception {
		expectFileError(send(multipart(URL).file(file("", new byte[0])), SOUMU), CHOOSE_FILE);
	}

	@ParameterizedTest
	@ValueSource(strings = { "file", "file.x", "file[0]" })
	@DisplayName("ファイルの代わりに文字を送った：500 や英語の文にせず、「ファイルを選んでください」")
	void textInsteadOfFile(String name) throws Exception {
		expectFileError(send((MockMultipartHttpServletRequestBuilder) multipart(URL).param(name, "abc"), SOUMU),
				CHOOSE_FILE);
	}

	@ParameterizedTest
	@ValueSource(strings = { "a.txt", "a.xlsx", "csv", "a.csv.bak" })
	@DisplayName("拡張子が .csv でない：「CSVファイルを選んでください」")
	void notCsv(String name) throws Exception {
		expectFileError(send(multipart(URL).file(file(name, bytes(HEADER))), SOUMU), NOT_CSV);
	}

	@Test
	@DisplayName("拡張子は大文字（.CSV）でもよい")
	void upperCaseExtension() throws Exception {
		send(multipart(URL).file(file("A.CSV", bytes(HEADER))), SOUMU).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("大きさ：ちょうど 1MB は取り込める。1MB と 1バイトは「ファイルが大きすぎます（1MBまで）」")
	void size() throws Exception {
		upload(ofSize(ONE_MB)).andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdCount").value(1));
		expectFileError(upload(ofSize(ONE_MB + 1)), TOO_LARGE);
	}

	@Test
	@DisplayName("ファイルのチェックは、最初の1つだけ（拡張子が違って大きすぎる → 拡張子の文）")
	void onlyFirstFileError() throws Exception {
		expectFileError(send(multipart(URL).file(file("a.txt", new byte[ONE_MB + 1])), SOUMU), NOT_CSV);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"",
			"ユーザID,氏名,メールアドレス\r\n",
			"ユーザID,メールアドレス,氏名,権限\r\n",
			"ユーザID,氏名,メールアドレス,権限,備考\r\n",
			"ユーザID ,氏名,メールアドレス,権限\r\n",
			"\r\nユーザID,氏名,メールアドレス,権限\r\n",
			"I01x1,山田,x1@i01.example.com,\r\n",
			"ユーザID,氏名,メールアドレス,権限\r\n\"I01x1,山田,x1@i01.example.com,\r\n",
			"ユーザID,氏名,メールアドレス,権限\r\n\"I01x1\"x,山田,x1@i01.example.com,\r\n" })
	@DisplayName("0バイト、1行目が違う、引用符が閉じていない・後ろに文字がある：file の欄の「1行目の列名が違います。…」。何も登録しない")
	void wrongHeader(String content) throws Exception {
		long users = count("SELECT COUNT(*) FROM users");

		expectFileError(upload(content), WRONG_HEADER);

		assertThat(count("SELECT COUNT(*) FROM users")).isEqualTo(users);
	}

	@Test
	@DisplayName("UTF-8 としても CP932 としても読めないバイトがある：「1行目の列名が違います。…」")
	void unreadableEncoding() throws Exception {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		content.writeBytes(bytes(HEADER + "\r\n"));
		content.writeBytes(new byte[] { (byte) 0x81, 0x20, '\r', '\n' });

		expectFileError(upload(content.toByteArray()), WRONG_HEADER);
	}

	// ---------- 行のエラー：形のチェック ----------

	static List<Object[]> formErrors() {
		String code30 = "A".repeat(30);
		String name51 = "あ".repeat(51);
		String local = "a".repeat(64);
		String email255 = local + "@" + ("b".repeat(60) + ".").repeat(3) + "c".repeat(3) + ".com";
		assertThat(email255).hasSize(255);
		return List.of(
				new Object[] { ",山田,a@i01.example.com,", List.of(CODE_REQUIRED) },
				new Object[] { "　,山田,a@i01.example.com,", List.of(CODE_REQUIRED) },
				new Object[] { code30 + "A,山田,a@i01.example.com,", List.of(CODE_TOO_LONG) },
				new Object[] { "Ａ１,山田,a@i01.example.com,", List.of(CODE_NOT_ALNUM) },
				new Object[] { "I01-1,山田,a@i01.example.com,", List.of(CODE_NOT_ALNUM) },
				new Object[] { code30 + "-,山田,a@i01.example.com,", List.of(CODE_TOO_LONG, CODE_NOT_ALNUM) },
				new Object[] { "I01y1,,a@i01.example.com,", List.of(NAME_REQUIRED) },
				new Object[] { "I01y1," + name51 + ",a@i01.example.com,", List.of(NAME_TOO_LONG) },
				new Object[] { "I01y1,山田,,", List.of(EMAIL_REQUIRED) },
				new Object[] { "I01y1,山田,abc,", List.of(EMAIL_WRONG) },
				new Object[] { "I01y1,山田," + email255 + ",", List.of(EMAIL_WRONG) },
				new Object[] { "I01y1,山田," + "a".repeat(260) + ",", List.of(EMAIL_WRONG) });
	}

	@ParameterizedTest
	@MethodSource("formErrors")
	@DisplayName("形の誤り：400。行の番号と文を、1件ずつ返す。field は null、managementNo は出さない。何も登録しない")
	void formError(String line, List<String> messages) throws Exception {
		long users = count("SELECT COUNT(*) FROM users");

		ResultActions result = upload(csv(line));

		expectRowErrors(result, messages.stream().map(message -> error(2, message)).toList());
		assertThat(count("SELECT COUNT(*) FROM users")).isEqualTo(users);
	}

	@Test
	@DisplayName("境目：ユーザID 30文字・氏名 50文字・メールアドレス 254文字は通る")
	void boundariesPass() throws Exception {
		String email254 = "a".repeat(64) + "@" + ("b".repeat(60) + ".").repeat(3) + "c".repeat(2) + ".com";
		assertThat(email254).hasSize(254);

		upload(csv("A".repeat(30) + "," + "あ".repeat(50) + "," + email254 + ",")).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("1行の誤りはすべて返す。順は ユーザID → 氏名 → メールアドレス → 権限")
	void allErrorsInOneRow() throws Exception {
		expectRowErrors(upload(csv(",,bad,ない権限")),
				List.of(error(2, CODE_REQUIRED), error(2, NAME_REQUIRED), error(2, EMAIL_WRONG), error(2, NO_ROLE)));
	}

	@Test
	@DisplayName("行番号は、見出しを1行目とした表の行の番号。飛ばした行も数え、引用符の中の改行は数えない。行の順に返す")
	void rowNumbers() throws Exception {
		expectRowErrors(upload(HEADER + "\r\n\r\nI01z1,\"山田\r\n太郎\",z1@i01.example.com,\r\n,,,\r\nI01z2,,z2@i01.example.com,\r\n"
				+ "I01z3,鈴木,bad,\r\n"), List.of(error(5, NAME_REQUIRED), error(6, EMAIL_WRONG)));
	}

	// ---------- 行のエラー：重なり・権限 ----------

	@Test
	@DisplayName("ファイルの中の同じユーザID：当てはまる行のすべてに出す")
	void duplicatedUserCodeInFile() throws Exception {
		expectRowErrors(upload(csv("I01i1,山田,i1@i01.example.com,", "I01i2,鈴木,i2@i01.example.com,",
				"I01i1,佐藤,i3@i01.example.com,")), List.of(error(2, CODE_IN_FILE), error(4, CODE_IN_FILE)));
	}

	@Test
	@DisplayName("ファイルの中の同じメールアドレス（大文字・小文字と前後の空白だけ違う）：当てはまる行のすべてに出す")
	void duplicatedEmailInFile() throws Exception {
		expectRowErrors(upload(csv("I01j1,山田,j@i01.example.com,", "I01j2,鈴木, J@I01.EXAMPLE.COM ,")),
				List.of(error(2, EMAIL_IN_FILE), error(3, EMAIL_IN_FILE)));
	}

	@Test
	@DisplayName("ユーザIDは、大文字と小文字が違えば別のID（ファイルの中でも、今のユーザとの間でも）")
	void userCodeIsCaseSensitive() throws Exception {
		upload(csv("I01k1,山田,k1@i01.example.com,", "i01k1,鈴木,k2@i01.example.com,", "s00001,佐藤,k3@i01.example.com,"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(3));
	}

	@Test
	@DisplayName("削除されていないユーザのユーザID・メールアドレス（大文字で入れても）：すでに使われています。何も登録しない")
	void alreadyUsed() throws Exception {
		long users = count("SELECT COUNT(*) FROM users");

		expectRowErrors(upload(csv("I01l1,山田,l1@i01.example.com,", "S00001,鈴木,SOUMU@Example.com,")),
				List.of(error(3, CODE_USED), error(3, EMAIL_USED)));

		assertThat(count("SELECT COUNT(*) FROM users")).isEqualTo(users);
	}

	@Test
	@DisplayName("ファイルの中の重なりと、今のユーザとの重なりの両方なら、両方出す")
	void duplicatedInFileAndUsed() throws Exception {
		expectRowErrors(upload(csv("S00001,山田,soumu@example.com,", "S00001,鈴木,soumu@example.com,")),
				List.of(error(2, CODE_IN_FILE), error(2, CODE_USED), error(2, EMAIL_IN_FILE), error(2, EMAIL_USED),
						error(3, CODE_IN_FILE), error(3, CODE_USED), error(3, EMAIL_IN_FILE), error(3, EMAIL_USED)));
	}

	@Test
	@DisplayName("形の誤りがあるユーザID・メールアドレスは、重なりを確かめない")
	void duplicatesAreNotCheckedForWrongForm() throws Exception {
		expectRowErrors(upload(csv("I01-m,山田,bad,", "I01-m,鈴木,bad,")),
				List.of(error(2, CODE_NOT_ALNUM), error(2, EMAIL_WRONG), error(3, CODE_NOT_ALNUM), error(3, EMAIL_WRONG)));
	}

	@Test
	@DisplayName("削除されたユーザのユーザID・メールアドレスは、使える")
	void deletedUserValuesCanBeUsed() throws Exception {
		insertUser("I01n1", "n1@i01.example.com", IPPAN_ROLE_ID);
		jdbc.update("UPDATE users SET deleted_at = NOW() WHERE user_code = 'I01n1'");

		upload(csv("I01n1,山田,n1@i01.example.com,")).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("権限の名前：ない名前・削除された権限・大文字と小文字が違う名前は「この名前の権限はありません」")
	void unknownRole() throws Exception {
		insertRole("I01 Sales", null);
		insertRole("I01削除", "NOW()");

		expectRowErrors(
				upload(csv("I01o1,山田,o1@i01.example.com,ない権限", "I01o2,鈴木,o2@i01.example.com,I01削除",
						"I01o3,佐藤,o3@i01.example.com,I01 sales", "I01o4,田中,o4@i01.example.com,I01 Sales")),
				List.of(error(2, NO_ROLE), error(3, NO_ROLE), error(4, NO_ROLE)));
	}

	@Test
	@DisplayName("確かめたあとに同じ値が登録されていた（重複禁止に当たった）：その行の行のエラーにする（5章の No.7）")
	void duplicateKeyBecomesRowError() throws Exception {
		doReturn(List.of()).when(userCriteria).listByUserCodes(anyCollection());
		doReturn(List.of()).when(userCriteria).listByEmails(anyCollection());

		expectRowErrors(upload(csv("I01p1,山田,p1@i01.example.com,", "S00001,鈴木,p2@i01.example.com,")),
				List.of(error(3, CODE_USED)));

		// 読みの確かめ（Validator）ではなく、INSERT の重複禁止で見つけたこと
		verify(userCriteria, times(2)).insert(any());
	}

	@Test
	@DisplayName("重複禁止がメールアドレスのときは、メールアドレスの文")
	void duplicateEmailKeyBecomesRowError() throws Exception {
		doReturn(List.of()).when(userCriteria).listByEmails(anyCollection());

		expectRowErrors(upload(csv("I01p3,山田,soumu@example.com,")), List.of(error(2, EMAIL_USED)));

		verify(userCriteria, times(1)).insert(any());
	}

	@Test
	@DisplayName("一般社員の権限が見つからない：500（状態の不整合。9章の No.7）。何も登録しない")
	void defaultRoleMissing() throws Exception {
		long users = count("SELECT COUNT(*) FROM users");
		doReturn(null).when(roleCriteria).findDefault();

		upload(csv("I01q1,山田,q1@i01.example.com,"))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.message")
						.value("問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。"));

		assertThat(count("SELECT COUNT(*) FROM users")).isEqualTo(users);
	}

	@Test
	@DisplayName("ログ：行のエラーで登録しなかったときは、取り込みのログを残さない（12章の No.13）")
	void noLogWhenRowError(CapturedOutput output) throws Exception {
		upload(csv("I01u1,山田,u1@i01.example.com,", "I01u2,,u2@i01.example.com,")).andExpect(status().isBadRequest());

		assertThat(output.getAll()).doesNotContain("ユーザのCSVを取り込みました");
	}

	@Test
	@DisplayName("どの重複禁止か分からない例外は、行のエラーにせず 500（5章の No.7）")
	void unknownDuplicateKey() throws Exception {
		doThrow(new DuplicateKeyException("ほかの重複禁止（テスト用）")).when(userCriteria).insert(any());

		upload(csv("I01v1,山田,v1@i01.example.com,"))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("一般社員の権限の行を押さえられない：500（状態の不整合。9章の No.7）")
	void defaultRoleCannotBeLocked() throws Exception {
		doReturn(null).when(roleCriteria).findIdByIdForUpdate(IPPAN_ROLE_ID);

		upload(csv("I01v2,山田,v2@i01.example.com,")).andExpect(status().isInternalServerError());

		assertNotRegistered("I01v2");
	}

	@Test
	@DisplayName("一覧を読んだあと、行を押さえる前に消えていた権限は、ない名前として扱う（8章。削除されていない権限だけを押さえる）")
	void roleDisappearedBeforeLock() throws Exception {
		long roleId = insertRole("I01消える", null);
		doReturn(null).when(roleCriteria).findIdByIdForUpdate(roleId);

		expectRowErrors(upload(csv("I01v3,山田,v3@i01.example.com,I01消える")), List.of(error(2, NO_ROLE)));
	}

	@Test
	@DisplayName("行を押さえる順：一般社員の権限（順番の行）が最初、そのあと、ほかの権限を ID の小さい順（8章）")
	void lockOrder() throws Exception {
		// 名前の順と ID の順が逆になる2つ
		long first = insertRole("I01順B", null);
		long second = insertRole("I01順A", null);

		upload(csv("I01w1,山田,w1@i01.example.com,")).andExpect(status().isCreated());

		InOrder order = inOrder(roleCriteria, userCriteria);
		order.verify(roleCriteria).findIdByIdForUpdate(IPPAN_ROLE_ID);
		order.verify(roleCriteria).findIdByIdForUpdate(SOUMU_ROLE_ID);
		order.verify(roleCriteria).findIdByIdForUpdate(first);
		order.verify(roleCriteria).findIdByIdForUpdate(second);
		// 全部押さえてから、ユーザを足す
		order.verify(userCriteria).insert(any());
	}

	// ---------- 認証・認可 ----------

	@Test
	@DisplayName("ログインしていない：401")
	void notLoggedIn() throws Exception {
		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv("I01r1,山田,r1@i01.example.com,"))))
				.with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"));

		assertNotRegistered("I01r1");
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403")
	void noCsrfToken() throws Exception {
		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv("I01r2,山田,r2@i01.example.com,"))))
				.with(loginAt(SOUMU)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));

		assertNotRegistered("I01r2");
	}

	@Test
	@DisplayName("一般社員は使えない：403。何も登録しない")
	void forbiddenForGeneralEmployee() throws Exception {
		expectDenied(send(multipart(URL).file(file("a.csv", bytes(csv("I01r3,山田,r3@i01.example.com,")))), IPPAN));

		assertNotRegistered("I01r3");
	}

	@Test
	@DisplayName("USER_CREATE のほかの権限項目を全部持っていても使えない：403")
	void forbiddenWithAllOtherPermissions() throws Exception {
		String email = userWith("I01 ほか全部", ALL_CODES, "USER_CREATE");

		expectDenied(send(multipart(URL).file(file("a.csv", bytes(csv("I01r4,山田,r4@i01.example.com,")))), email));

		assertNotRegistered("I01r4");
	}

	@Test
	@DisplayName("PERMISSION_MANAGE がない人の取り込み：権限の列を見ず（ない名前でも）、全員が一般社員")
	void withoutPermissionManage() throws Exception {
		String email = userWith("I01 登録だけ", new String[] { "USER_CREATE" }, "");

		send(multipart(URL).file(file("a.csv",
				bytes(csv("I01s1,山田,s1@i01.example.com,総務", "I01s2,鈴木,s2@i01.example.com,ない権限")))), email)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));

		assertThat(row("I01s1")).containsEntry("role_id", (long) IPPAN_ROLE_ID);
		assertThat(row("I01s2")).containsEntry("role_id", (long) IPPAN_ROLE_ID);
	}

	@Test
	@DisplayName("USER_CREATE がない人がファイルなしで送ると、403 より先に 400（12章の No.15）")
	void invalidFileWithoutPermission() throws Exception {
		expectFileError(send(multipart(URL), IPPAN), CHOOSE_FILE);
	}

	// ---------- 道具 ----------

	private ResultActions upload(String content) throws Exception {
		return upload(bytes(content));
	}

	private ResultActions upload(byte[] content) throws Exception {
		return send(multipart(URL).file(file("a.csv", content)), SOUMU);
	}

	private ResultActions send(MockMultipartHttpServletRequestBuilder request, String email) throws Exception {
		return mockMvc.perform(request.with(loginAt(email)).with(CsrfTestHelper.csrfToken(mockMvc)));
	}

	private RequestPostProcessor loginAt(String email) {
		return authentication(new UsernamePasswordAuthenticationToken(
				new LoginUser(userId(email), LocalDateTime.now(clock)), null, List.of()));
	}

	private static MockMultipartFile file(String name, byte[] content) {
		return new MockMultipartFile("file", name, "text/csv", content);
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	/** 見出しと、渡した行（どの行も CRLF で終わる） */
	private static String csv(String... lines) {
		StringBuilder builder = new StringBuilder(HEADER).append("\r\n");
		for (String line : lines) {
			builder.append(line).append("\r\n");
		}
		return builder.toString();
	}

	/** ちょうど size バイトの、1人分の CSV（使わない5列目を長くする） */
	private static byte[] ofSize(int size) {
		byte[] head = bytes(HEADER + "\r\nI01t1,山田,t1@i01.example.com,,");
		byte[] content = new byte[size];
		java.util.Arrays.fill(content, (byte) 'x');
		System.arraycopy(head, 0, content, 0, head.length);
		return content;
	}

	/** 行のエラーの1件を、「行番号:文」にしたもの */
	private static String error(int row, String message) {
		return row + ":" + message;
	}

	private void expectRowErrors(ResultActions result, List<String> expected) throws Exception {
		result.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(ROW_ERROR))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors.length()").value(expected.size()))
				.andExpect(jsonPath("$.errors[0].field").value(nullValue()))
				.andExpect(jsonPath("$.errors[0].managementNo").doesNotExist());
		List<String> actual = new ArrayList<>();
		String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		for (int i = 0; i < expected.size(); i++) {
			Integer row = com.jayway.jsonpath.JsonPath.read(body, "$.errors[" + i + "].row");
			String message = com.jayway.jsonpath.JsonPath.read(body, "$.errors[" + i + "].message");
			actual.add(error(row, message));
		}
		assertThat(actual).containsExactlyElementsOf(expected);
	}

	private void expectFileError(ResultActions result, String message) throws Exception {
		result.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(INPUT_ERROR))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("file"))
				.andExpect(jsonPath("$.errors[0].message").value(message));
	}

	private void expectDenied(ResultActions result) throws Exception {
		result.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	/** codes のうち except でないものを持つ権限のユーザを作り、メールアドレスを返す。 */
	private String userWith(String roleName, String[] codes, String except) {
		long roleId = insertRole(roleName, null);
		for (String code : codes) {
			if (!code.equals(except)) {
				insertRolePermission(roleId, code);
			}
		}
		String email = "operator@i01.example.com";
		insertUser("I01op", email, roleId);
		return email;
	}

	private Map<String, Object> row(String userCode) {
		return jdbc.queryForMap("SELECT * FROM users WHERE user_code = ? AND deleted_at IS NULL", userCode);
	}

	private void assertNotRegistered(String userCode) {
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE user_code = ?", Integer.class, userCode))
				.isZero();
	}

	private long count(String sql) {
		return jdbc.queryForObject(sql, Long.class);
	}
}

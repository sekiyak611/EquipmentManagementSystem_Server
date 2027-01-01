package jp.co.highjunk.equipment.api.equipment.management.importer.itemonloan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.calls;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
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

import com.jayway.jsonpath.JsonPath;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.RoleApiTestBase;

/**
 * I-03 今貸出中の情報のCSVを取り込む（詳細設計 equipment/management/I-03_貸出中のCSV取り込み.md、画面設計 21.3）の API のテスト。
 * このテストが足す備品の管理番号は「I03-」で始める。借用者は、このテストが足すユーザ「借用 花子」。
 * 時計は、日本の時刻の 2031/01/01 00:30（UTC では前の日）に止める。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("I-03 今貸出中の情報のCSVを取り込む")
class EquipmentManagementImporterItemOnLoanApiTest extends RoleApiTestBase {

	static final String URL = "/api/imports/loans";

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String HEADER = "管理番号,借用者,貸出日,返却予定日";

	static final String BORROWER = "借用 花子";

	static final String BORROWER_EMAIL = "hanako@i03.example.com";

	static final LocalDateTime FIXED_NOW = LocalDateTime.of(2031, 1, 1, 0, 30);

	static final int ONE_MB = 1024 * 1024;

	static final String SUCCESS = "処理が正常に完了しました。";
	static final String INPUT_ERROR = "入力内容に誤りがあります。";
	static final String ROW_ERROR = "エラーがあったため、登録していません。直してからもう一度アップロードしてください。";
	static final String DENIED = "この操作を行う権限がありません。";
	static final String SERVER_ERROR = "問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。";

	static final String CHOOSE_FILE = "ファイルを選んでください";
	static final String NOT_CSV = "CSVファイルを選んでください";
	static final String TOO_LARGE = "ファイルが大きすぎます（1MBまで）";
	static final String WRONG_HEADER = "1行目の列名が違います。" + HEADER + " の順にしてください";

	static final String NO_REQUIRED = "管理番号を入力してください";
	static final String NO_IN_FILE = "同じ管理番号が複数の行にあります（今のExcelの履歴不備の可能性があります）";
	static final String NOT_FOUND = "管理番号が見つかりません";
	static final String NOT_MANAGED = "管理中でない備品は貸し出せません。";
	static final String ALREADY_LENT = "この備品はすでに貸し出されています";
	static final String BORROWER_REQUIRED = "借用者を入力してください";
	static final String NO_USER = "この氏名のユーザがいません";
	static final String SAME_NAME = "同じ氏名のユーザが複数います";
	static final String LENT_ON_REQUIRED = "貸出日を入力してください";
	static final String LENT_ON_FORMAT = "貸出日の形が正しくありません（例：2026/11/02）";
	static final String LENT_ON_FUTURE = "貸出日は今日以前の日付を入力してください";
	static final String DUE_ON_FORMAT = "返却予定日の形が正しくありません（例：2026/11/02）";
	static final String DUE_ON_BEFORE = "返却予定日は貸出日以降の日付を入力してください";

	@TestBean
	Clock clock;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	@MockitoSpyBean
	UserCriteria userCriteria;

	static Clock clock() {
		return Clock.fixed(Instant.parse("2030-12-31T15:30:00Z"), ZoneId.of("Asia/Tokyo"));
	}

	// ---------- 成功 ----------

	@Test
	@DisplayName("成功：201。data は createdCount だけ。行ごとに、備品・借用者・貸出日・返却予定日の貸出ができる")
	void success() throws Exception {
		borrower();
		long first = equipment("I03-1");
		long second = equipment("I03-2");

		upload(csv("I03-1," + BORROWER + ",2030/12/01,2031/02/01", "I03-2,開発 一般,2030/12/02,"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value(201))
				.andExpect(jsonPath("$.message").value(SUCCESS))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data.createdCount").value(2));

		assertThat(loan(first)).containsEntry("user_id", userId(BORROWER_EMAIL)).containsEntry("lent_on", "2030-12-01")
				.containsEntry("due_on", "2031-02-01").containsEntry("returned_on", null);
		assertThat(loan(second)).containsEntry("user_id", userId(IPPAN)).containsEntry("lent_on", "2030-12-02")
				.containsEntry("due_on", null);
		assertThat(loanCount()).isEqualTo(2);
	}

	@Test
	@DisplayName("足す行の中身：返却日・メモ・削除は空、version は 0。作った・変えた日時は今（Clock）、人はログインしている人")
	void columns() throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");

		upload(csv(line("I03-1"))).andExpect(status().isCreated());

		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM loans WHERE equipment_id = ?", equipmentId);
		assertThat(row.get("returned_on")).isNull();
		assertThat(row.get("memo")).isNull();
		assertThat(row.get("deleted_at")).isNull();
		assertThat(row.get("version")).isEqualTo(0);
		assertThat(row.get("created_at")).isEqualTo(FIXED_NOW);
		assertThat(row.get("updated_at")).isEqualTo(FIXED_NOW);
		assertThat(((Number) row.get("created_by")).longValue()).isEqualTo(userId(SOUMU));
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(userId(SOUMU));
	}

	@Test
	@DisplayName("備品の行は書き換えない：最終確認日・version・更新日時はそのまま（要件定義書 R-04 の例外）")
	void equipmentIsNotChanged() throws Exception {
		borrower();
		long confirmed = equipment("I03-1");
		long unconfirmed = equipment("I03-2");
		jdbc.update("UPDATE equipment SET last_confirmed_on = '2030-10-01', version = 3 WHERE id = ?", confirmed);
		Map<String, Object> before1 = jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", confirmed);
		Map<String, Object> before2 = jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", unconfirmed);

		upload(csv(line("I03-1"), line("I03-2"))).andExpect(status().isCreated());

		assertThat(jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", confirmed)).isEqualTo(before1);
		assertThat(jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", unconfirmed)).isEqualTo(before2);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2030/11/02", "2030/11/2", "2030-11-02" })
	@DisplayName("日付の形：yyyy/MM/dd・yyyy/M/d・yyyy-MM-dd を読む（貸出日・返却予定日）")
	void dateForms(String date) throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");

		upload(csv("I03-1," + BORROWER + "," + date + "," + date)).andExpect(status().isCreated());

		assertThat(loan(equipmentId)).containsEntry("lent_on", "2030-11-02").containsEntry("due_on", "2030-11-02");
	}

	@Test
	@DisplayName("境目：貸出日が今日（2031/01/01。UTC では前の日）、返却予定日が貸出日と同じ日は登録できる")
	void todayIsAccepted() throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");

		upload(csv("I03-1," + BORROWER + ",2031/01/01,2031/01/01")).andExpect(status().isCreated());

		assertThat(loan(equipmentId)).containsEntry("lent_on", "2031-01-01").containsEntry("due_on", "2031-01-01");
	}

	@Test
	@DisplayName("境目：貸出日が、いちばん新しい返却日と同じ日は登録できる。取り消した履歴の返却日は見ない")
	void sameDayAsPreviousReturn() throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");
		returnedLoan(equipmentId, "2030-06-01", "2030-06-30", null);
		returnedLoan(equipmentId, "2030-07-01", "2030-07-31", null);
		returnedLoan(equipmentId, "2030-08-01", "2030-12-31", "NOW()");

		upload(csv("I03-1," + BORROWER + ",2030/07/31,")).andExpect(status().isCreated());

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL "
				+ "AND deleted_at IS NULL", Integer.class, equipmentId)).isEqualTo(1);
	}

	@Test
	@DisplayName("前回の返却日は、貸出履歴が読める順にかかわらず、いちばん新しい返却日")
	void previousReturnedOnIsNewestInAnyOrder() throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");
		returnedLoan(equipmentId, "2030-06-01", "2030-06-30", null);
		returnedLoan(equipmentId, "2030-07-01", "2030-07-31", null);
		// 読める順を逆にする（新しい返却日が先）
		doAnswer(invocation -> {
			List<?> loans = new ArrayList<>((List<?>) invocation.callRealMethod());
			Collections.reverse(loans);
			return loans;
		}).when(loanCriteria).listByEquipmentIds(anyCollection());

		expectRowErrors(upload(csv("I03-1," + BORROWER + ",2030/07/30,")),
				List.of(error(2, "I03-1", "貸出日は、前回の返却日（2030/07/31）以降にしてください")));
	}

	@Test
	@DisplayName("取り消した貸出中の履歴がある備品は、貸出中ではないので登録できる")
	void cancelledActiveLoanIsIgnored() throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");
		activeLoan(equipmentId, "NOW()");

		upload(csv(line("I03-1"))).andExpect(status().isCreated());
	}

	@ParameterizedTest
	@ValueSource(strings = { "借用花子", "借用　花子", "借 用 花 子", "借用\t花子", "\"借用\n花子\"" })
	@DisplayName("氏名は、空白（半角・全角、間、タブ、引用符の中の改行）を除いて照らし合わせる")
	void nameIgnoresSpaces(String name) throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");

		upload(csv("I03-1," + name + ",2030/12/01,")).andExpect(status().isCreated());

		assertThat(loan(equipmentId)).containsEntry("user_id", userId(BORROWER_EMAIL));
	}

	@Test
	@DisplayName("ユーザの氏名の側の空白も除く：空白なしで登録されたユーザに、空白ありで書いても当てはまる")
	void userNameSpacesAreIgnored() throws Exception {
		long userId = user("I03-u1", "空白　なし", "u1@i03.example.com", null);
		jdbc.update("UPDATE users SET name = '空白なし' WHERE id = ?", userId);
		long equipmentId = equipment("I03-1");

		upload(csv("I03-1,空白 なし,2030/12/01,")).andExpect(status().isCreated());

		assertThat(loan(equipmentId)).containsEntry("user_id", userId);
	}

	@Test
	@DisplayName("ロックされているユーザも借用者にできる。削除されたユーザは数えない（同じ氏名でも、残る1人に決まる）")
	void lockedAndDeletedUsers() throws Exception {
		long locked = user("I03-u1", BORROWER, BORROWER_EMAIL, null);
		jdbc.update("UPDATE users SET locked_at = NOW(), failed_login_count = 5 WHERE id = ?", locked);
		user("I03-u2", BORROWER, "gone@i03.example.com", "NOW()");
		long equipmentId = equipment("I03-1");

		upload(csv(line("I03-1"))).andExpect(status().isCreated());

		assertThat(loan(equipmentId)).containsEntry("user_id", locked);
	}

	@Test
	@DisplayName("どの列も前後の空白（全角も）を取り除く。5列目より右の値は見ない。1行目の右の空の列は無視する。足りない列は空")
	void stripSpacesAndExtraColumns() throws Exception {
		borrower();
		long first = equipment("I03-1");
		long second = equipment("I03-2");

		upload(HEADER + ",,\r\n　I03-1 ,　" + BORROWER + "　, 2030/12/01　,　2031/1/5 ,右の値\r\nI03-2," + BORROWER
				+ ",2030/12/01\r\n")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));

		assertThat(loan(first)).containsEntry("lent_on", "2030-12-01").containsEntry("due_on", "2031-01-05");
		assertThat(loan(second)).containsEntry("due_on", null);
	}

	@Test
	@DisplayName("4列の値がすべて空の行は飛ばす（5列目にだけ値がある行も）")
	void blankRows() throws Exception {
		borrower();
		equipment("I03-1");

		upload(HEADER + "\r\n\r\n,,,\r\n 　,　,,\r\n,,,,右だけ\r\n" + line("I03-1") + "\r\n\r\n")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(1));
	}

	@ParameterizedTest
	@ValueSource(strings = { HEADER, HEADER + "\r\n", HEADER + "\r\n,,,\r\n\r\n" })
	@DisplayName("見出しだけ（空の行だけ）：201 で 0件。何も読み書きしない（4章の6）")
	void headerOnly(String content) throws Exception {
		upload(content).andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdCount").value(0));

		verify(equipmentCriteria, never()).listByManagementNos(anyCollection());
		verify(equipmentCriteria, never()).listByIdsForUpdate(any());
		verify(loanCriteria, never()).listByEquipmentIds(anyCollection());
		verify(userCriteria, never()).listAll();
		verify(loanCriteria, never()).insert(any());
	}

	@Test
	@DisplayName("BOM 付きの UTF-8 を読める")
	void utf8WithBom() throws Exception {
		borrower();
		equipment("I03-1");
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		content.writeBytes(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF });
		content.writeBytes(bytes(csv(line("I03-1"))));

		upload(content.toByteArray()).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(1));
	}

	@Test
	@DisplayName("Shift_JIS（CP932）を読める")
	void shiftJis() throws Exception {
		user("I03-u1", "髙橋 ①", BORROWER_EMAIL, null);
		long equipmentId = equipment("I03-1");

		upload(csv("I03-1,髙橋①,2030/12/01,").getBytes(Charset.forName("windows-31j")))
				.andExpect(status().isCreated());

		assertThat(loan(equipmentId)).containsEntry("user_id", userId(BORROWER_EMAIL));
	}

	@Test
	@DisplayName("改行コードは LF・CR でもよい。引用符で囲んだ値を読める")
	void lineBreaksAndQuotes() throws Exception {
		borrower();
		equipment("I03-1");
		equipment("I03-2");

		upload(HEADER + "\n\"I03-1\",\"" + BORROWER + "\",\"2030/12/01\",\"\"\r" + line("I03-2"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));
	}

	@Test
	@DisplayName("ログ：管理番号の一覧と件数を INFO で1行。氏名は残さない（12章の No.11）")
	void log(CapturedOutput output) throws Exception {
		borrower();
		equipment("I03-1");
		equipment("I03-2");

		upload(csv(line("I03-1"), line("I03-2"))).andExpect(status().isCreated());

		assertThat(output.getAll().lines().filter(line -> line.contains("今貸出中の情報のCSVを取り込みました")))
				.singleElement().asString()
				.contains(" INFO ")
				.endsWith("今貸出中の情報のCSVを取り込みました（managementNo [I03-1, I03-2]、2件）");
		assertThat(output.getAll()).doesNotContain(BORROWER).doesNotContain("借用花子");
	}

	@Test
	@DisplayName("ログ：行のエラーで登録しなかったときは、取り込みのログを残さない")
	void noLogWhenRowError(CapturedOutput output) throws Exception {
		upload(csv(line("I03-none"))).andExpect(status().isBadRequest());

		assertThat(output.getAll()).doesNotContain("今貸出中の情報のCSVを取り込みました");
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
		borrower();
		equipment("I03-1");

		expectFileError(upload(ofSize(ONE_MB + 1)), TOO_LARGE);
		upload(ofSize(ONE_MB)).andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdCount").value(1));
	}

	@Test
	@DisplayName("ファイルのチェックは、最初の1つだけ（拡張子が違って大きすぎる → 拡張子の文）")
	void onlyFirstFileError() throws Exception {
		expectFileError(send(multipart(URL).file(file("a.txt", new byte[ONE_MB + 1])), SOUMU), NOT_CSV);
	}

	static List<String> wrongHeaders() {
		String row = "\r\nI03-1,借用 花子,2030/12/01,\r\n";
		return List.of(
				"",
				"管理番号,借用者,貸出日" + row,
				"管理番号,貸出日,借用者,返却予定日" + row,
				HEADER + ",返却日" + row,
				"管理番号 ,借用者,貸出日,返却予定日" + row,
				"\r\n" + HEADER + row,
				"I03-1,借用 花子,2030/12/01,\r\n",
				HEADER + "\r\n\"I03-1,借用 花子,2030/12/01,\r\n",
				HEADER + "\r\n\"I03-1\"x,借用 花子,2030/12/01,\r\n");
	}

	@ParameterizedTest
	@MethodSource("wrongHeaders")
	@DisplayName("0バイト、1行目が違う、引用符が閉じていない・後ろに文字がある：file の欄の「1行目の列名が違います。…」。何も登録しない")
	void wrongHeader(String content) throws Exception {
		borrower();
		equipment("I03-1");

		expectFileError(upload(content), WRONG_HEADER);

		assertThat(loanCount()).isZero();
	}

	@Test
	@DisplayName("UTF-8 としても CP932 としても読めないバイトがある：「1行目の列名が違います。…」")
	void unreadableEncoding() throws Exception {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		content.writeBytes(bytes(HEADER + "\r\n"));
		content.writeBytes(new byte[] { (byte) 0x81, 0x20, '\r', '\n' });

		expectFileError(upload(content.toByteArray()), WRONG_HEADER);
	}

	// ---------- 行のエラー ----------

	static List<Object[]> rowErrors() {
		return List.of(
				new Object[] { ",借用 花子,2030/12/01,", null, NO_REQUIRED },
				new Object[] { "I03-none,借用 花子,2030/12/01,", "I03-none", NOT_FOUND },
				new Object[] { "i03-1,借用 花子,2030/12/01,", "i03-1", NOT_FOUND },
				new Object[] { "I03-deleted,借用 花子,2030/12/01,", "I03-deleted", NOT_FOUND },
				new Object[] { "I03-disposed,借用 花子,2030/12/01,", "I03-disposed", NOT_MANAGED },
				new Object[] { "I03-missing,借用 花子,2030/12/01,", "I03-missing", NOT_MANAGED },
				new Object[] { "I03-lent,借用 花子,2030/12/01,", "I03-lent", ALREADY_LENT },
				new Object[] { "I03-1,,2030/12/01,", "I03-1", BORROWER_REQUIRED },
				new Object[] { "I03-1,　 ,2030/12/01,", "I03-1", BORROWER_REQUIRED },
				new Object[] { "I03-1,借用 太郎,2030/12/01,", "I03-1", NO_USER },
				new Object[] { "I03-1,削除 済子,2030/12/01,", "I03-1", NO_USER },
				new Object[] { "I03-1,abc def,2030/12/01,", "I03-1", NO_USER },
				new Object[] { "I03-1,ＡＢＣ DEF,2030/12/01,", "I03-1", NO_USER },
				new Object[] { "I03-1,同名 次郎,2030/12/01,", "I03-1", SAME_NAME },
				new Object[] { "I03-1,借用 花子,,", "I03-1", LENT_ON_REQUIRED },
				new Object[] { "I03-1,借用 花子,2030年12月1日,", "I03-1", LENT_ON_FORMAT },
				new Object[] { "I03-1,借用 花子,2030/2/30,", "I03-1", LENT_ON_FORMAT },
				new Object[] { "I03-1,借用 花子,2031/01/02,", "I03-1", LENT_ON_FUTURE },
				new Object[] { "I03-returned,借用 花子,2030/07/30,", "I03-returned", "貸出日は、前回の返却日（2030/07/31）以降にしてください" },
				new Object[] { "I03-1,借用 花子,2030/12/01,12/10", "I03-1", DUE_ON_FORMAT },
				new Object[] { "I03-1,借用 花子,2030/12/01,2030/11/30", "I03-1", DUE_ON_BEFORE });
	}

	/** rowErrors の行が使う備品とユーザ */
	private void rowErrorData() {
		borrower();
		equipment("I03-1");
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", equipment("I03-deleted"));
		jdbc.update("UPDATE equipment SET status = 'DISPOSED' WHERE id = ?", equipment("I03-disposed"));
		jdbc.update("UPDATE equipment SET status = 'MISSING' WHERE id = ?", equipment("I03-missing"));
		activeLoan(equipment("I03-lent"), null);
		long returned = equipment("I03-returned");
		returnedLoan(returned, "2030-07-01", "2030-07-31", null);
		returnedLoan(returned, "2030-06-01", "2030-06-30", null);
		user("I03-u2", "削除 済子", "deleted@i03.example.com", "NOW()");
		user("I03-u3", "ABC DEF", "abc@i03.example.com", null);
		user("I03-u4", "同名 次郎", "jiro1@i03.example.com", null);
		user("I03-u5", "同名次郎", "jiro2@i03.example.com", null);
	}

	@ParameterizedTest
	@MethodSource("rowErrors")
	@DisplayName("行のエラーの文（画面設計 21.3・メッセージ一覧のとおり）。何も登録しない")
	void rowErrorMessages(String line, String managementNo, String message) throws Exception {
		rowErrorData();
		long before = loanCount();

		expectRowErrors(upload(csv(line)), List.of(error(2, managementNo, message)));

		assertThat(loanCount()).isEqualTo(before);
	}

	@Test
	@DisplayName("1行の中の誤りは、表の順にすべて返す。行番号の順に並び、空の行も数え、引用符の中の改行は数えない。正しい行があっても、何も登録しない")
	void allErrorsInOrder() throws Exception {
		rowErrorData();
		long before = loanCount();

		expectRowErrors(upload(HEADER + "\r\n"
				+ "I03-1,\"借用\n花子\",2030/12/01,\r\n"
				+ "\r\n"
				+ "I03-disposed,,bad,bad\r\n"
				+ ",借用 太郎,,2030/12/01\r\n"),
				List.of(error(4, "I03-disposed", NOT_MANAGED),
						error(4, "I03-disposed", BORROWER_REQUIRED),
						error(4, "I03-disposed", LENT_ON_FORMAT),
						error(4, "I03-disposed", DUE_ON_FORMAT),
						error(5, null, NO_REQUIRED),
						error(5, null, NO_USER),
						error(5, null, LENT_ON_REQUIRED)));

		assertThat(loanCount()).isEqualTo(before);
	}

	@Test
	@DisplayName("ファイルの中の同じ管理番号は、当てはまる行のすべてに出す。備品がない番号でも、ほかの誤りと一緒に出す")
	void sameNumberInFile() throws Exception {
		borrower();
		equipment("I03-1");
		equipment("I03-2");

		expectRowErrors(upload(csv(line("I03-1"), line("I03-none"), line("I03-2"), line("I03-1"), line("I03-none"))),
				List.of(error(2, "I03-1", NO_IN_FILE),
						error(3, "I03-none", NO_IN_FILE), error(3, "I03-none", NOT_FOUND),
						error(5, "I03-1", NO_IN_FILE),
						error(6, "I03-none", NO_IN_FILE), error(6, "I03-none", NOT_FOUND)));

		assertThat(loanCount()).isZero();
	}

	@Test
	@DisplayName("管理中でなく貸出中でもある行は、両方返す。貸出日が今日より後でも、返却予定日の前後は確かめる（12章の No.9）")
	void bothErrors() throws Exception {
		borrower();
		long equipmentId = equipment("I03-1");
		activeLoan(equipmentId, null);
		jdbc.update("UPDATE equipment SET status = 'MISSING' WHERE id = ?", equipmentId);

		expectRowErrors(upload(csv("I03-1," + BORROWER + ",2031/01/02,2031/01/01")),
				List.of(error(2, "I03-1", NOT_MANAGED), error(2, "I03-1", ALREADY_LENT),
						error(2, "I03-1", LENT_ON_FUTURE), error(2, "I03-1", DUE_ON_BEFORE)));
	}

	@Test
	@DisplayName("足すときに二重貸出の重複禁止に当たった：その行の行のエラーにする（5章の No.8）")
	void duplicateKeyBecomesRowError() throws Exception {
		borrower();
		equipment("I03-1");
		activeLoan(equipment("I03-lent"), null);
		// 読みの確かめ（Validator）では貸出中と分からないようにして、INSERT で重複禁止に当てる
		doReturn(List.of()).when(loanCriteria).listByEquipmentIds(anyCollection());

		expectRowErrors(upload(csv(line("I03-1"), line("I03-lent"))), List.of(error(3, "I03-lent", ALREADY_LENT)));

		verify(loanCriteria, times(2)).insert(any());
	}

	@Test
	@DisplayName("二重貸出のほかの重複禁止の例外は、行のエラーにせず 500")
	void unknownDuplicateKey() throws Exception {
		borrower();
		equipment("I03-1");
		doThrow(new DuplicateKeyException("ほかの重複禁止（テスト用）")).when(loanCriteria).insert(any());

		upload(csv(line("I03-1")))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.message").value(SERVER_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("順番：管理番号で ID を知る → ID の小さい順に備品を押さえる → 貸出履歴とユーザを読む → ID の小さい順に足す（4章の7〜11、8章）")
	void lockOrder() throws Exception {
		borrower();
		// 管理番号の順と、ID の順を逆にする
		long z = equipment("I03-z");
		long a = equipment("I03-a");

		upload(csv(line("I03-a"), line("I03-z"))).andExpect(status().isCreated());

		InOrder order = inOrder(equipmentCriteria, loanCriteria, userCriteria);
		order.verify(equipmentCriteria, calls(1)).listByManagementNos(anyCollection());
		order.verify(equipmentCriteria, calls(1)).listByIdsForUpdate(List.of(z, a));
		order.verify(loanCriteria, calls(1)).listByEquipmentIds(anyCollection());
		order.verify(userCriteria, calls(1)).listAll();
		order.verify(loanCriteria, calls(2)).insert(any());

		ArgumentCaptor<jp.co.highjunk.equipment.dao.entity.Loan> loans = ArgumentCaptor
				.forClass(jp.co.highjunk.equipment.dao.entity.Loan.class);
		verify(loanCriteria, times(2)).insert(loans.capture());
		assertThat(loans.getAllValues()).extracting(jp.co.highjunk.equipment.dao.entity.Loan::getEquipmentId)
				.containsExactly(z, a);
	}

	// ---------- 認証・認可 ----------

	@Test
	@DisplayName("ログインしていない：401")
	void notLoggedIn() throws Exception {
		borrower();
		equipment("I03-1");

		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv(line("I03-1")))))
				.with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"));

		assertThat(loanCount()).isZero();
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403")
	void noCsrfToken() throws Exception {
		borrower();
		equipment("I03-1");

		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv(line("I03-1"))))).with(loginAt(SOUMU)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));

		assertThat(loanCount()).isZero();
	}

	@Test
	@DisplayName("一般社員は使えない：403。何も登録しない")
	void forbiddenForGeneralEmployee() throws Exception {
		borrower();
		equipment("I03-1");

		expectDenied(send(multipart(URL).file(file("a.csv", bytes(csv(line("I03-1"))))), IPPAN));

		assertThat(loanCount()).isZero();
	}

	@Test
	@DisplayName("LOAN_MANAGE のほかの権限項目を全部持っていても使えない：403")
	void forbiddenWithAllOtherPermissions() throws Exception {
		borrower();
		equipment("I03-1");
		String email = userWith("I03 ほか全部",
				Arrays.stream(ALL_CODES).filter(code -> !code.equals("LOAN_MANAGE")).toList());

		expectDenied(send(multipart(URL).file(file("a.csv", bytes(csv(line("I03-1"))))), email));

		assertThat(loanCount()).isZero();
	}

	@Test
	@DisplayName("LOAN_MANAGE だけを持つ人は使える：201")
	void allowedWithOnlyLoanManage() throws Exception {
		borrower();
		equipment("I03-1");
		String email = userWith("I03 貸出管理だけ", List.of("LOAN_MANAGE"));

		send(multipart(URL).file(file("a.csv", bytes(csv(line("I03-1"))))), email).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("LOAN_MANAGE がない人がファイルなしで送ると、403 より先に 400（12章の No.12）")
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

	/** 誤りのない1行（借用者は BORROWER、貸出日は 2030/12/01、返却予定日はなし） */
	private static String line(String managementNo) {
		return managementNo + "," + BORROWER + ",2030/12/01,";
	}

	/** ちょうど size バイトの、1件分の CSV（見ない5列目を長くする） */
	private static byte[] ofSize(int size) {
		byte[] head = bytes(HEADER + "\r\n" + line("I03-1") + ",");
		byte[] content = new byte[size];
		Arrays.fill(content, (byte) 'x');
		System.arraycopy(head, 0, content, 0, head.length);
		return content;
	}

	private static String error(int row, String managementNo, String message) {
		return row + "|" + managementNo + "|" + message;
	}

	/** errors が、expected の順のとおりであること。管理番号のない行は、managementNo の項目がない。 */
	private void expectRowErrors(ResultActions result, List<String> expected) throws Exception {
		result.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(ROW_ERROR))
				.andExpect(jsonPath("$.data").value(nullValue()));
		List<Map<String, Object>> errors = JsonPath
				.read(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.errors");
		List<String> actual = new ArrayList<>();
		for (Map<String, Object> item : errors) {
			assertThat(item.get("field")).isNull();
			if (item.containsKey("managementNo")) {
				assertThat(item.get("managementNo")).isNotNull();
			}
			actual.add(error((Integer) item.get("row"), (String) item.get("managementNo"), (String) item.get("message")));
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

	/** codes の権限項目を持つ権限のユーザを作り、メールアドレスを返す。 */
	private String userWith(String roleName, List<String> codes) {
		long roleId = insertRole(roleName, null);
		codes.forEach(code -> insertRolePermission(roleId, code));
		String email = "operator@i03.example.com";
		insertUser("I03op", email, roleId);
		return email;
	}

	/** 借用者のユーザ「借用 花子」を足す。 */
	private long borrower() {
		return user("I03-u1", BORROWER, BORROWER_EMAIL, null);
	}

	/** 一般社員のユーザを1人足して、ID を返す。deletedAt は SQL の値（null なら削除されていない）。 */
	private long user(String userCode, String name, String email, String deletedAt) {
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, deleted_at, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, " + (deletedAt == null ? "NULL" : deletedAt) + ", " + NOW + ", " + NOW + ")",
				userCode, name, email, IPPAN_ROLE_ID);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** 種別 A の、管理中の備品を1件足して、ID を返す。 */
	private long equipment(String managementNo) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at) "
				+ "VALUES (?, 1, 'MANAGED', " + NOW + ", " + NOW + ")", managementNo);
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	/** 貸出中の履歴を足す。deletedAt は SQL の値（null なら取り消していない）。 */
	private void activeLoan(long equipmentId, String deletedAt) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, deleted_at, created_at, updated_at) "
				+ "VALUES (?, ?, '2030-11-01', " + (deletedAt == null ? "NULL" : deletedAt) + ", " + NOW + ", " + NOW + ")",
				equipmentId, userId(IPPAN));
	}

	/** 返却した履歴を足す。deletedAt は SQL の値（null なら取り消していない）。 */
	private void returnedLoan(long equipmentId, String lentOn, String returnedOn, String deletedAt) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, deleted_at, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, " + (deletedAt == null ? "NULL" : deletedAt) + ", " + NOW + ", " + NOW + ")",
				equipmentId, userId(IPPAN), lentOn, returnedOn);
	}

	/** 備品の、貸出中（取り消していない）の貸出。日付は、文字（yyyy-MM-dd）で返す。 */
	private Map<String, Object> loan(long equipmentId) {
		return jdbc.queryForMap("SELECT user_id, CAST(lent_on AS CHAR) AS lent_on, CAST(due_on AS CHAR) AS due_on, "
				+ "returned_on FROM loans WHERE equipment_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				equipmentId);
	}

	private long loanCount() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM loans", Long.class);
	}
}

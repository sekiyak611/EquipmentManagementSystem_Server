package jp.co.highjunk.equipment.api.equipment.management.importer.confirmation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;

/**
 * E-02 確認日を入れたCSVを取り込む（詳細設計 equipment/management/E-02_確認日のCSV取り込み.md）のテスト。
 * 備品・貸出履歴・権限は、テストごとに入れて、終わったら元に戻す（@Transactional。docs/テスト方針.md 4章）。
 * 時計は、日本時間の 2031-01-01 00:30（UTC では 2030-12-31）に止める。「今日」は 2031-01-01。
 * 最初のデータ（V2）の種別：1 PC。総務 soumu@example.com は CONFIRM_CSV を持ち、一般社員 ippan@example.com は持たない。
 * このテストが入れる備品の管理番号は、頭を「ZI」にする（最初のデータやほかのテストと重ならないように）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("E-02 確認日を入れたCSVを取り込む")
class EquipmentManagementImporterConfirmationApiTest {

	static final String URL = "/api/confirmation-csv";

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String HEADER = "管理番号,種別,メーカー,モデル,前回の最終確認日,確認日";

	static final LocalDate TODAY = LocalDate.of(2031, 1, 1);

	static final LocalDateTime NOW = LocalDateTime.of(2031, 1, 1, 0, 30);

	static final String ROW_ERROR_MESSAGE = "エラーがあったため、更新していません。直してからもう一度アップロードしてください。";

	static final String VALIDATION_ERROR = "入力内容に誤りがあります。";

	static final String DENIED = "この操作を行う権限がありません。";

	static final String NOT_FOUND = "管理番号が見つかりません";

	static final String DISPOSED = "廃棄した備品です";

	static final String MISSING = "不明の備品です。見つかった場合は、備品の編集で管理状態を管理中に戻してください";

	static final String BAD_DATE = "確認日の形が正しくありません（例：2026/11/02）";

	static final String FUTURE = "確認日に未来の日付は入れられません";

	static final String DUPLICATED = "同じ管理番号が複数の行にあります";

	static final String CHOOSE_FILE = "ファイルを選んでください";

	static final String NOT_CSV = "CSVファイルを選んでください";

	static final String TOO_LARGE = "ファイルが大きすぎます（1MBまで）";

	static final String WRONG_TEMPLATE = "テンプレートの形と違います。テンプレートをダウンロードして使ってください";

	static final int ONE_MB = 1024 * 1024;

	@TestBean
	Clock clock;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	static Clock clock() {
		return Clock.fixed(Instant.parse("2030-12-31T15:30:00Z"), ZoneId.of("Asia/Tokyo"));
	}

	// ---------- 成功 ----------

	@Test
	@DisplayName("成功：件数（更新・空・古い）を返す。更新した備品は、最終確認日・version（+1）・更新日時・更新した人が変わる。空の行と古い行の備品は変わらない")
	void success() throws Exception {
		long older = equipment("ZI001", "MANAGED", LocalDate.of(2030, 1, 1));
		long never = equipment("ZI002", "MANAGED", null);
		long newer = equipment("ZI003", "MANAGED", LocalDate.of(2030, 12, 1));
		long blank = equipment("ZI004", "MANAGED", LocalDate.of(2030, 1, 1));
		long soumu = userId(SOUMU);

		upload(csv(line("ZI001", "2030/11/02"), line("ZI002", "2030/11/03"), line("ZI003", "2030/11/30"),
				line("ZI004", "")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data.updatedCount").value(2))
				.andExpect(jsonPath("$.data.blankCount").value(1))
				.andExpect(jsonPath("$.data.olderCount").value(1))
				.andExpect(jsonPath("$.errors").value(nullValue()));

		assertUpdated(older, "2030-11-02", soumu);
		assertUpdated(never, "2030-11-03", soumu);
		assertNotUpdated(newer, "2030-12-01");
		assertNotUpdated(blank, "2030-01-01");
	}

	@Test
	@DisplayName("確認日が今の最終確認日と同じ日：更新する（古いには数えない）。1日前は、古いに数えて更新しない")
	void sameDayIsUpdated() throws Exception {
		long same = equipment("ZI001", "MANAGED", LocalDate.of(2030, 6, 15));
		long dayBefore = equipment("ZI002", "MANAGED", LocalDate.of(2030, 6, 15));

		expectCounts(upload(csv(line("ZI001", "2030/6/15"), line("ZI002", "2030/6/14"))), 1, 0, 1);

		assertUpdated(same, "2030-06-15", userId(SOUMU));
		assertNotUpdated(dayBefore, "2030-06-15");
	}

	@Test
	@DisplayName("貸出中の備品も受け付ける。貸出履歴は変わらない")
	void lentEquipment() throws Exception {
		long id = equipment("ZI001", "MANAGED", null);
		long loanId = loan(id, userId(IPPAN));
		Map<String, Object> before = jdbc.queryForMap("SELECT * FROM loans WHERE id = ?", loanId);

		expectCounts(upload(csv(line("ZI001", "2030/11/02"))), 1, 0, 0);

		assertUpdated(id, "2030-11-02", userId(SOUMU));
		assertThat(jdbc.queryForMap("SELECT * FROM loans WHERE id = ?", loanId)).isEqualTo(before);
	}

	@Test
	@DisplayName("見出しだけのファイル：200 で、件数はすべて 0")
	void headerOnly() throws Exception {
		expectCounts(upload(HEADER + "\r\n"), 0, 0, 0);
	}

	@Test
	@DisplayName("ログ：更新した備品の管理番号と件数（更新・空・古い）を、INFO で1行残す。操作した人と、ファイルの中身は残さない")
	void log(CapturedOutput output) throws Exception {
		equipment("ZI001", "MANAGED", null);
		equipment("ZI002", "MANAGED", LocalDate.of(2030, 12, 1));

		upload(csv("ZI001,PC,ひみつのメーカー,,,2030/11/02", line("ZI002", "2030/11/02"), line("ZI003", "")))
				.andExpect(status().isOk());

		assertThat(output.getAll().lines().filter(line -> line.contains("確認日のCSVを取り込みました")))
				.singleElement().asString()
				.contains(" INFO ")
				.endsWith("確認日のCSVを取り込みました（managementNo=[ZI001]、更新=1件、空=1件、古い=1件）");
		assertThat(output.getAll()).doesNotContain("ひみつのメーカー").doesNotContain(SOUMU);
	}

	@Test
	@DisplayName("ログ：行のエラーで更新しなかったときは、取り込みのログを残さない")
	void noLogWhenRowError(CapturedOutput output) throws Exception {
		equipment("ZI001", "MANAGED", null);

		upload(csv(line("ZI001", "2030/11/02"), line("ZI999", "2030/11/02"))).andExpect(status().isBadRequest());

		assertThat(output.getAll()).doesNotContain("確認日のCSVを取り込みました");
	}

	// ---------- ファイルの読み方 ----------

	@ParameterizedTest
	@ValueSource(strings = { "UTF-8 BOM", "UTF-8", "windows-31j" })
	@DisplayName("文字コード：UTF-8（BOM あり・なし）と Shift_JIS（CP932）の、どれでも読める")
	void encodings(String encoding) throws Exception {
		long id = equipment("ZI001", "MANAGED", null);
		String text = csv("ZI001,PC,㈱テスト,①号機,,2030/11/02");
		byte[] content = switch (encoding) {
			case "UTF-8 BOM" -> ("\uFEFF" + text).getBytes(StandardCharsets.UTF_8);
			case "UTF-8" -> text.getBytes(StandardCharsets.UTF_8);
			default -> text.getBytes(Charset.forName(encoding));
		};

		expectCounts(upload(content), 1, 0, 0);

		assertUpdated(id, "2030-11-02", userId(SOUMU));
	}

	@ParameterizedTest
	@ValueSource(strings = { "\r\n", "\n", "\r" })
	@DisplayName("改行は CRLF・LF・CR のどれでもよい（最後の行の改行がなくてもよい）")
	void lineBreaks(String lineBreak) throws Exception {
		equipment("ZI001", "MANAGED", null);
		equipment("ZI002", "MANAGED", null);

		expectCounts(upload(String.join(lineBreak, HEADER, line("ZI001", "2030/11/02"), line("ZI002", "2030/11/02"))),
				2, 0, 0);
	}

	@Test
	@DisplayName("引用符の中のカンマ・改行・\"\" は値の一部。引用符の中の改行は、行を増やさない（エラーの行番号は、表の行の番号）")
	void quotedValues() throws Exception {
		equipment("ZI001", "MANAGED", null);

		upload(csv("ZI001,PC,\"A,B\",\"1行目\r\n2行目 \"\"x\"\"\",,2030/11/02", line("ZI999", "2030/11/02")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].row").value(3))
				.andExpect(jsonPath("$.errors[0].managementNo").value("ZI999"));
	}

	@Test
	@DisplayName("2〜5列目が書き換えられていても見ない。7列目より右の値と、見出しの右の空の列は無視する")
	void ignoresOtherColumns() throws Exception {
		long id = equipment("ZI001", "MANAGED", LocalDate.of(2030, 1, 1));

		expectCounts(upload(HEADER + ",,\r\nZI001,ちがう種別,x,y,2099/99/99,2030/11/02,よけい,な値\r\n"), 1, 0, 0);

		assertUpdated(id, "2030-11-02", userId(SOUMU));
	}

	@Test
	@DisplayName("列が足りない行（管理番号だけ）は、確認日が空に数える")
	void shortRows() throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		expectCounts(upload(HEADER + "\r\nZI001\r\n"), 0, 1, 0);

		assertNotUpdated(id, null);
	}

	@Test
	@DisplayName("全部の値が空（空白だけ）の行は、件数に数えずに読み飛ばす。行番号には数える")
	void skipsBlankRows() throws Exception {
		equipment("ZI001", "MANAGED", null);

		expectCounts(upload(csv(",,,,,", "", "　, ,,,,", line("ZI001", ""))), 0, 1, 0);

		upload(csv(",,,,,", "", line("ZI999", "2030/11/02")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].row").value(4));
	}

	// ---------- 管理番号と確認日の直し方 ----------

	@ParameterizedTest
	@CsvSource(textBlock = """
			'　 ZI001 　', ZI001
			'''-ZI1', -ZI1
			'''=ZI1', =ZI1
			'''+ZI1', +ZI1
			'''@ZI1', @ZI1
			'''''=ZI1', '''=ZI1'
			'''ZI1', '''ZI1'
			-ZI1, -ZI1
			""", quoteCharacter = '\'')
	@DisplayName("管理番号：前後の空白（全角も）を取る。' のあとに = + - @ がある形は、先頭の ' を1つ外す。ほかの ' は、そのまま")
	void normalizesManagementNo(String written, String registered) throws Exception {
		long id = equipment(registered, "MANAGED", null);

		expectCounts(upload(csv(line(written, "2030/11/02"))), 1, 0, 0);

		assertUpdated(id, "2030-11-02", userId(SOUMU));
	}

	@Test
	@DisplayName("管理番号は、大文字・小文字を区別する（違えば「見つかりません」）")
	void managementNoIsCaseSensitive() throws Exception {
		long id = equipment("ZIab", "MANAGED", null);

		expectRowErrors(upload(csv(line("ZIAB", "2030/11/02"))), tuple(2, "ZIAB", NOT_FOUND));

		assertNotUpdated(id, null);
	}

	@ParameterizedTest
	@CsvSource({
			"2030/1/5, 2030-01-05",
			"2030-1-5, 2030-01-05",
			"2030/01/05, 2030-01-05",
			"2030-12-31, 2030-12-31",
			"2028/2/29, 2028-02-29",
			"2031/1/1, 2031-01-01",
			"'　 2030/11/02 ', 2030-11-02",
			"0026/11/02, 0026-11-02" })
	@DisplayName("確認日：yyyy/M/d・yyyy-M-d（月日は1〜2桁）と前後の空白を受け付ける。今日（日本時間）は入る。年の下限はない")
	void acceptedDates(String written, String saved) throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		expectCounts(upload(csv(line("ZI001", written))), 1, 0, 0);

		assertThat(lastConfirmedOn(id)).isEqualTo(saved);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2030/2/30", "2029/2/29", "2030/13/1", "2030/0/1", "２０３０/１１/０２", "2030/11-02",
			"2030-11/02", "30/11/02", "20301102", "2030/011/02", "2030/11/005", "2030.11.02", "2030年11月2日",
			"2030/11/02 9:00", "abc" })
	@DisplayName("確認日の形が違う・暦にない日・全角の数字：「確認日の形が正しくありません」")
	void badDates(String written) throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		expectRowErrors(upload(csv(line("ZI001", written))), tuple(2, "ZI001", BAD_DATE));

		assertNotUpdated(id, null);
	}

	@Test
	@DisplayName("確認日が明日（日本時間）：「確認日に未来の日付は入れられません」")
	void futureDate() throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		expectRowErrors(upload(csv(line("ZI001", TODAY.plusDays(1).toString()))), tuple(2, "ZI001", FUTURE));

		assertNotUpdated(id, null);
	}

	// ---------- 行のエラー ----------

	@Test
	@DisplayName("行のエラーは、行番号の順にすべて返す（row・managementNo・文。field はない）。1行でもエラーがあれば、正しい行も更新しない")
	void rowErrors() throws Exception {
		long valid = equipment("ZI001", "MANAGED", null);
		long disposed = equipment("ZI002", "DISPOSED", null);
		long missing = equipment("ZI003", "MISSING", null);
		equipment("ZI004", "MANAGED", null);
		equipment("ZI005", "MANAGED", null);
		long deleted = equipment("ZI006", "MANAGED", null);
		jdbc.update("UPDATE equipment SET deleted_at = ? WHERE id = ?", NOW, deleted);

		upload(csv(line("ZI001", "2030/11/02"), line("ZI002", "2030/11/02"), line("ZI003", "2030/11/02"),
				line("ZI004", "いつか"), line("ZI005", "2031/1/2"), line("ZI006", "2030/11/02"),
				line("", "2030/11/02")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(ROW_ERROR_MESSAGE))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors", hasSize(6)))
				.andExpect(jsonPath("$.errors[0].field").value(nullValue()))
				.andExpect(jsonPath("$.errors[0].row").value(3))
				.andExpect(jsonPath("$.errors[0].managementNo").value("ZI002"))
				.andExpect(jsonPath("$.errors[0].message").value(DISPOSED))
				.andExpect(jsonPath("$.errors[1].row").value(4))
				.andExpect(jsonPath("$.errors[1].managementNo").value("ZI003"))
				.andExpect(jsonPath("$.errors[1].message").value(MISSING))
				.andExpect(jsonPath("$.errors[2].row").value(5))
				.andExpect(jsonPath("$.errors[2].message").value(BAD_DATE))
				.andExpect(jsonPath("$.errors[3].row").value(6))
				.andExpect(jsonPath("$.errors[3].message").value(FUTURE))
				.andExpect(jsonPath("$.errors[4].row").value(7))
				.andExpect(jsonPath("$.errors[4].managementNo").value("ZI006"))
				.andExpect(jsonPath("$.errors[4].message").value(NOT_FOUND))
				.andExpect(jsonPath("$.errors[5].row").value(8))
				.andExpect(jsonPath("$.errors[5].managementNo").value(""))
				.andExpect(jsonPath("$.errors[5].message").value(NOT_FOUND));

		assertNotUpdated(valid, null);
		assertNotUpdated(disposed, null);
		assertNotUpdated(missing, null);
	}

	@Test
	@DisplayName("1行につき最初の1件だけ：廃棄・不明は日付の誤りより先。重複は日付の誤りより先。廃棄は重複より先。ない番号は、重複や日付より先")
	void firstErrorPerRow() throws Exception {
		equipment("ZI001", "DISPOSED", null);
		equipment("ZI002", "MISSING", null);
		equipment("ZI003", "MANAGED", null);

		expectRowErrors(upload(csv(line("ZI001", "abc"), line("ZI002", "2031/1/2"), line("ZI003", "abc"),
				line("ZI003", "2031/1/2"), line("ZI001", "2030/11/02"), line("ZI999", "abc"),
				line("ZI999", "2030/11/02"), line("ZI002", "2030/11/02"))),
				tuple(2, "ZI001", DISPOSED), tuple(3, "ZI002", MISSING), tuple(4, "ZI003", DUPLICATED),
				tuple(5, "ZI003", DUPLICATED), tuple(6, "ZI001", DISPOSED), tuple(7, "ZI999", NOT_FOUND),
				tuple(8, "ZI999", NOT_FOUND), tuple(9, "ZI002", MISSING));
	}

	@Test
	@DisplayName("今の最終確認日より古い日付の行も、行のチェックをする（廃棄は「廃棄した備品です」。重複は、片方が古くても両方の行に出す）")
	void olderRowsAreCheckedFirst() throws Exception {
		long disposed = equipment("ZI001", "DISPOSED", LocalDate.of(2030, 12, 1));
		long duplicated = equipment("ZI002", "MANAGED", LocalDate.of(2030, 6, 15));

		expectRowErrors(upload(csv(line("ZI001", "2030/11/02"), line("ZI002", "2030/1/1"), line("ZI002", "2030/11/02"))),
				tuple(2, "ZI001", DISPOSED), tuple(3, "ZI002", DUPLICATED), tuple(4, "ZI002", DUPLICATED));

		assertNotUpdated(disposed, "2030-12-01");
		assertNotUpdated(duplicated, "2030-06-15");
	}

	@Test
	@DisplayName("同じ管理番号が、直したあとで同じになる行も、重複。当てはまるすべての行に出す")
	void duplicatedAfterNormalization() throws Exception {
		long id = equipment("-ZI1", "MANAGED", null);

		expectRowErrors(upload(csv(line("-ZI1", "2030/11/02"), line("'-ZI1", "2030/11/03"), line(" -ZI1 ", "2030/11/04"))),
				tuple(2, "-ZI1", DUPLICATED), tuple(3, "-ZI1", DUPLICATED), tuple(4, "-ZI1", DUPLICATED));

		assertNotUpdated(id, null);
	}

	@Test
	@DisplayName("確認日が空の行は、管理番号のチェックをしない（ない・廃棄・不明・重複でも、エラーにしないで数える）")
	void blankRowsAreNotChecked() throws Exception {
		long id = equipment("ZI001", "MANAGED", null);
		equipment("ZI002", "DISPOSED", null);
		equipment("ZI003", "MISSING", null);

		expectCounts(upload(csv(line("ZI001", "2030/11/02"), line("ZI001", ""), line("ZI002", ""), line("ZI003", "　"),
				line("ZI999", ""), line("", " "))
				+ "x,,,,,\r\n"), 1, 6, 0);

		assertUpdated(id, "2030-11-02", userId(SOUMU));
	}

	// ---------- E-01 の出したファイル ----------

	@Test
	@DisplayName("E-01 が出したテンプレートの確認日を埋めて、そのまま取り込める（BOM・見出し・引用符・数式の無害化の ' を含む）")
	void roundTripWithTemplate() throws Exception {
		long plain = equipment("ZI001", "MANAGED", LocalDate.of(2030, 1, 1));
		long formula = equipment("=ZI2", "MANAGED", null);
		long comma = equipment("ZI,3", "MANAGED", null);
		byte[] template = mockMvc.perform(get(URL + "/template").with(login(SOUMU)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsByteArray();
		String text = new String(template, StandardCharsets.UTF_8);
		assertThat(text).startsWith("\uFEFF" + HEADER + "\r\n").contains("'=ZI2,").contains("\"ZI,3\",");
		// テンプレートの行は、確認日の列（最後）が空で終わる。このテストの3行にだけ、日付を足す
		String filled = String.join("\r\n", Arrays.stream(text.split("\r\n"))
				.map(row -> row.startsWith("ZI001,") || row.startsWith("'=ZI2,") || row.startsWith("\"ZI,3\",")
						? row + "2030/11/02" : row)
				.toList()) + "\r\n";

		upload(filled)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.updatedCount").value(3))
				.andExpect(jsonPath("$.data.olderCount").value(0));

		long soumu = userId(SOUMU);
		assertUpdated(plain, "2030-11-02", soumu);
		assertUpdated(formula, "2030-11-02", soumu);
		assertUpdated(comma, "2030-11-02", soumu);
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
	@DisplayName("ファイルの代わりに文字を送った（file・file.x・file[0]）：500 や英語の文にせず、「ファイルを選んでください」")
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
		send(multipart(URL).file(file("A.CSV", bytes(HEADER))), SOUMU).andExpect(status().isOk());
	}

	@Test
	@DisplayName("大きさ：ちょうど 1MB は取り込める。1MB と 1バイトは「ファイルが大きすぎます（1MBまで）」")
	void size() throws Exception {
		equipment("ZI001", "MANAGED", null);

		upload(csvOfSize(ONE_MB))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.updatedCount").value(1));
		expectFileError(upload(csvOfSize(ONE_MB + 1)), TOO_LARGE);
	}

	@Test
	@DisplayName("ファイルのチェックは、最初の1つだけ（拡張子が違って大きすぎる → 拡張子の文）")
	void onlyFirstFileError() throws Exception {
		expectFileError(send(multipart(URL).file(file("a.txt", new byte[ONE_MB + 1])), SOUMU), NOT_CSV);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"",
			"管理番号,種別,メーカー,モデル,前回の最終確認日\r\n",
			"管理番号,種別,メーカー,モデル,確認日,前回の最終確認日\r\n",
			"管理番号,種別,メーカー,モデル,前回の最終確認日,確認日,備考\r\n",
			"\r\n管理番号,種別,メーカー,モデル,前回の最終確認日,確認日\r\n",
			"ZI001,PC,,,,2030/11/02\r\n",
			"管理番号,種別,メーカー,モデル,前回の最終確認日,確認日\r\n\"ZI001,PC,,,,2030/11/02\r\n",
			"管理番号,種別,メーカー,モデル,前回の最終確認日,確認日\r\n\"ZI001\"x,PC,,,,2030/11/02\r\n" })
	@DisplayName("0バイト、1行目が違う、引用符が閉じていない・後ろに文字がある：「テンプレートの形と違います」")
	void wrongTemplate(String content) throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		expectFileError(upload(content), WRONG_TEMPLATE);

		assertNotUpdated(id, null);
	}

	@Test
	@DisplayName("UTF-8 としても CP932 としても読めないバイトがある：「テンプレートの形と違います」")
	void unreadableEncoding() throws Exception {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		content.writeBytes(bytes(HEADER + "\r\n"));
		content.writeBytes(new byte[] { (byte) 0x81, 0x20, '\r', '\n' });

		expectFileError(upload(content.toByteArray()), WRONG_TEMPLATE);
	}

	// ---------- 認証・認可 ----------

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」")
	void notLoggedIn() throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv(line("ZI001", "2030/11/02")))))
				.with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"));

		assertNotUpdated(id, null);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。何も更新しない")
	void noCsrfToken() throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv(line("ZI001", "2030/11/02")))))
				.with(login(SOUMU)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));

		assertNotUpdated(id, null);
	}

	@Test
	@DisplayName("一般社員は使えない：403。何も更新しない")
	void forbiddenForGeneralEmployee() throws Exception {
		long id = equipment("ZI001", "MANAGED", null);

		expectDenied(send(multipart(URL).file(file("a.csv", bytes(csv(line("ZI001", "2030/11/02"))))), IPPAN));

		assertNotUpdated(id, null);
	}

	@Test
	@DisplayName("CONFIRM_CSV のほかの権限項目を全部持っていても使えない：403")
	void forbiddenWithAllOtherPermissions() throws Exception {
		long role = role("E02 確かめ 1");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code)"
				+ " SELECT ?, code FROM permissions WHERE code <> 'CONFIRM_CSV'", role);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM role_permissions WHERE role_id = ?", Integer.class, role))
				.isPositive();

		expectDenied(send(multipart(URL).file(file("a.csv", bytes(HEADER))), userWithRole(role)));
	}

	@Test
	@DisplayName("CONFIRM_CSV だけで使える")
	void onlyConfirmCsv() throws Exception {
		long role = role("E02 確かめ 2");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'CONFIRM_CSV')", role);

		send(multipart(URL).file(file("a.csv", bytes(HEADER))), userWithRole(role)).andExpect(status().isOk());
	}

	// ---------- 道具 ----------

	private ResultActions upload(String content) throws Exception {
		return upload(bytes(content));
	}

	private ResultActions upload(byte[] content) throws Exception {
		return send(multipart(URL).file(file("a.csv", content)), SOUMU);
	}

	private ResultActions send(MockMultipartHttpServletRequestBuilder request, String email) throws Exception {
		return mockMvc.perform(request.with(login(email)).with(CsrfTestHelper.csrfToken(mockMvc)));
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

	/** 管理番号と確認日だけを入れた行 */
	private static String line(String managementNo, String confirmedOn) {
		return managementNo + ",PC,,,," + confirmedOn;
	}

	/** ZI001 の1行を持つ、ちょうど size バイトのファイル（使わない2列目を長くする） */
	private static byte[] csvOfSize(int size) {
		int rest = size - bytes(csv("ZI001,,,,,2030/11/02")).length;
		byte[] content = bytes(csv("ZI001," + "a".repeat(rest) + ",,,,2030/11/02"));
		assertThat(content).hasSize(size);
		return content;
	}

	private static void expectCounts(ResultActions actions, int updated, int blank, int older) throws Exception {
		actions.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.updatedCount").value(updated))
				.andExpect(jsonPath("$.data.blankCount").value(blank))
				.andExpect(jsonPath("$.data.olderCount").value(older));
	}

	private static void expectRowErrors(ResultActions actions, org.assertj.core.groups.Tuple... expected)
			throws Exception {
		String body = actions.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(ROW_ERROR_MESSAGE))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		List<Map<String, Object>> errors = JsonPath.read(body, "$.errors");
		assertThat(errors).extracting(e -> e.get("row"), e -> e.get("managementNo"), e -> e.get("message"))
				.containsExactly(expected);
	}

	private static void expectFileError(ResultActions actions, String message) throws Exception {
		actions.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(VALIDATION_ERROR))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("file"))
				.andExpect(jsonPath("$.errors[0].message").value(message));
	}

	private static void expectDenied(ResultActions actions) throws Exception {
		actions.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	/** 最終確認日が変わり、version が1つ増え、更新日時（止めた時計）と更新した人が入っている */
	private void assertUpdated(long equipmentId, String lastConfirmedOn, long updatedBy) {
		Map<String, Object> row = jdbc.queryForMap("SELECT version, updated_by, updated_at FROM equipment WHERE id = ?",
				equipmentId);
		assertThat(lastConfirmedOn(equipmentId)).isEqualTo(lastConfirmedOn);
		assertThat(row.get("version")).isEqualTo(1);
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(updatedBy);
		assertThat(row.get("updated_at")).isEqualTo(NOW);
	}

	/** 最終確認日・version・更新した人が、入れたときのまま */
	private void assertNotUpdated(long equipmentId, String lastConfirmedOn) {
		Map<String, Object> row = jdbc.queryForMap("SELECT version, updated_by FROM equipment WHERE id = ?", equipmentId);
		assertThat(lastConfirmedOn(equipmentId)).isEqualTo(lastConfirmedOn);
		assertThat(row.get("version")).isEqualTo(0);
		assertThat(row.get("updated_by")).isNull();
	}

	private String lastConfirmedOn(long equipmentId) {
		return jdbc.queryForObject("SELECT CAST(last_confirmed_on AS CHAR) FROM equipment WHERE id = ?", String.class,
				equipmentId);
	}

	private RequestPostProcessor login(String email) {
		return authentication(new UsernamePasswordAuthenticationToken(
				new LoginUser(userId(email), LocalDateTime.now(clock)), null, List.of()));
	}

	private long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	private long equipment(String managementNo, String status, LocalDate lastConfirmedOn) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, last_confirmed_on, created_at,"
				+ " updated_at) VALUES (?, 1, ?, ?, NOW(), NOW())", managementNo, status, lastConfirmedOn);
		return lastId();
	}

	private long loan(long equipmentId, long userId) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at)"
				+ " VALUES (?, ?, ?, NOW(), NOW())", equipmentId, userId, LocalDate.of(2030, 9, 1));
		return lastId();
	}

	private long role(String name) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())",
				name);
		return lastId();
	}

	private String userWithRole(long roleId) {
		String email = "e02-role@example.com";
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at)"
				+ " VALUES ('E02ROLE1', 'E-02 の確かめ', ?, 'x', ?, NOW(), NOW())", email, roleId);
		return email;
	}

	private long lastId() {
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}
}

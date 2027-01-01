package jp.co.highjunk.equipment.api.equipment.management.importer.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.calls;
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
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.RoleApiTestBase;

/**
 * I-02 備品のCSVを取り込む（詳細設計 equipment/management/I-02_備品のCSV取り込み.md、画面設計 21章）の API のテスト。
 * このテストが足す備品の管理番号は、種別の頭文字のあとに「I02」を付ける。
 * 最初のデータの種別は、ID 1＝A（PC）、2＝B、3＝C、4＝D、5＝E（モニター）、6＝F。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("I-02 備品のCSVを取り込む")
class EquipmentManagementImporterItemApiTest extends RoleApiTestBase {

	static final String URL = "/api/imports/equipment";

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final String HEADER = "管理番号,メーカー,モデル,シリアルNo,サイズ,解像度,昇降,ピボット,購入日,保証期日,廃棄日,管理状態,最終確認日,備考";

	/** 列の位置 */
	static final int MAKER = 1;
	static final int MODEL = 2;
	static final int SERIAL_NO = 3;
	static final int SIZE = 4;
	static final int RESOLUTION = 5;
	static final int HEIGHT = 6;
	static final int PIVOT = 7;
	static final int PURCHASED = 8;
	static final int WARRANTY = 9;
	static final int DISPOSED = 10;
	static final int STATUS = 11;
	static final int CONFIRMED = 12;
	static final int NOTE = 13;

	/** 止めた時計の日時（日本の時刻。UTC では前の日なので、時刻帯の扱いも確かめられる） */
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
	static final String NO_TOO_LONG = "管理番号は30文字以内で入力してください";
	static final String NO_CATEGORY = "管理番号の頭文字に合う種別がありません";
	static final String NO_IN_FILE = "同じ管理番号が複数の行にあります";
	static final String NO_USED = "この管理番号はすでに登録されています";
	static final String STATUS_REQUIRED = "管理状態を入力してください";

	@TestBean
	Clock clock;

	@MockitoSpyBean
	CategoryCriteria categoryCriteria;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	static Clock clock() {
		return Clock.fixed(Instant.parse("2030-12-31T15:30:00Z"), ZoneId.of("Asia/Tokyo"));
	}

	// ---------- 成功 ----------

	@Test
	@DisplayName("成功：201。data は createdCount だけ。ファイルの値が、そのまま各列に入る。種別は管理番号の頭文字で決まる")
	void success() throws Exception {
		upload(csv("AI02-1,Dell,U2720Q,SN-1,27インチ,3840x2160,○,×,2026/01/05,2029/01/04,,管理中,2026/11/02,メモ",
				"EI02-2,LG,27UP,SN-2,27,4K,×,○,2020/04/01,2023/03/31,2026/10/01,廃棄,2026/09/30,廃棄した",
				line("FI02-3", STATUS, "不明")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value(201))
				.andExpect(jsonPath("$.message").value(SUCCESS))
				.andExpect(jsonPath("$.errors").value(nullValue()))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data.createdCount").value(3));

		assertThat(row("AI02-1")).containsEntry("category_id", 1L).containsEntry("maker", "Dell")
				.containsEntry("model", "U2720Q").containsEntry("serial_no", "SN-1").containsEntry("size", "27インチ")
				.containsEntry("resolution", "3840x2160").containsEntry("height_adjustable", true)
				.containsEntry("pivot", false).containsEntry("purchased_on", "2026-01-05")
				.containsEntry("warranty_until", "2029-01-04").containsEntry("status", "MANAGED")
				.containsEntry("disposed_on", null).containsEntry("last_confirmed_on", "2026-11-02")
				.containsEntry("note", "メモ");
		assertThat(row("EI02-2")).containsEntry("category_id", 5L).containsEntry("height_adjustable", false)
				.containsEntry("pivot", true).containsEntry("status", "DISPOSED")
				.containsEntry("disposed_on", "2026-10-01").containsEntry("last_confirmed_on", "2026-09-30");
		assertThat(row("FI02-3")).containsEntry("category_id", 6L).containsEntry("status", "MISSING");
	}

	@Test
	@DisplayName("空の列は null。最終確認日が空なら空のまま（登録した日を入れない）")
	void emptyColumns() throws Exception {
		upload(csv(line("AI02-1"))).andExpect(status().isCreated());

		Map<String, Object> row = row("AI02-1");
		for (String column : List.of("maker", "model", "serial_no", "size", "resolution", "height_adjustable", "pivot",
				"purchased_on", "warranty_until", "disposed_on", "last_confirmed_on", "note")) {
			assertThat(row.get(column)).as(column).isNull();
		}
	}

	@Test
	@DisplayName("足す行の中身：削除は空、version は 0。作った・変えた日時は今（Clock）、人はログインしている人")
	void columns() throws Exception {
		upload(csv(line("AI02-1"))).andExpect(status().isCreated());

		long soumu = userId(SOUMU);
		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM equipment WHERE management_no = 'AI02-1'");
		assertThat(row.get("deleted_at")).isNull();
		assertThat(row.get("version")).isEqualTo(0);
		assertThat(row.get("created_at")).isEqualTo(FIXED_NOW);
		assertThat(row.get("updated_at")).isEqualTo(FIXED_NOW);
		assertThat(((Number) row.get("created_by")).longValue()).isEqualTo(soumu);
		assertThat(((Number) row.get("updated_by")).longValue()).isEqualTo(soumu);
	}

	@Test
	@DisplayName("日付がどれも今日（時計を止めた 2031/01/01。UTC では前の日）：201。保証期日・廃棄日は購入日と同じ日でもよい")
	void todayIsAccepted() throws Exception {
		upload(csv(line("AI02-1", PURCHASED, "2031/01/01", WARRANTY, "2031/01/01", STATUS, "廃棄", DISPOSED,
				"2031/01/01", CONFIRMED, "2031/01/01"))).andExpect(status().isCreated());

		assertThat(row("AI02-1")).containsEntry("purchased_on", "2031-01-01").containsEntry("disposed_on", "2031-01-01")
				.containsEntry("last_confirmed_on", "2031-01-01");
	}

	@ParameterizedTest
	@CsvSource({ "○,true", "〇,true", "◯,true", "×,false", "✕,false" })
	@DisplayName("昇降・ピボットの記号：○の3つはあり、×の2つはなし")
	void marks(String mark, boolean expected) throws Exception {
		upload(csv(line("AI02-1", HEIGHT, mark, PIVOT, mark))).andExpect(status().isCreated());

		assertThat(row("AI02-1")).containsEntry("height_adjustable", expected).containsEntry("pivot", expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026/11/02", "2026/11/2", "2026-11-02" })
	@DisplayName("日付の形：yyyy/MM/dd・yyyy/M/d・yyyy-MM-dd を読む")
	void dateForms(String date) throws Exception {
		upload(csv(line("AI02-1", PURCHASED, date))).andExpect(status().isCreated());

		assertThat(row("AI02-1")).containsEntry("purchased_on", "2026-11-02");
	}

	@Test
	@DisplayName("どの列も、前後の空白（全角も）を取り除く")
	void stripSpaces() throws Exception {
		upload(csv("　AI02-1 , Dell　,　M,S ,27 , 4K,　○, × ,　2026/1/5 , 2029/1/4 ,, 管理中　,　2026/11/2, メモ　"))
				.andExpect(status().isCreated());

		assertThat(row("AI02-1")).containsEntry("maker", "Dell").containsEntry("model", "M")
				.containsEntry("serial_no", "S").containsEntry("size", "27").containsEntry("resolution", "4K")
				.containsEntry("height_adjustable", true).containsEntry("pivot", false)
				.containsEntry("purchased_on", "2026-01-05").containsEntry("last_confirmed_on", "2026-11-02")
				.containsEntry("note", "メモ");
	}

	@Test
	@DisplayName("「＃」「#」で始まる列は、どこにあっても除いて読む。「＃」の列だけに値がある行は飛ばす")
	void sharpColumns() throws Exception {
		upload("＃貸出状態," + HEADER.replace("モデル,", "モデル,#借用者,") + ",＃履歴不備\r\n"
				+ "貸出中,AI02-1,Dell,M1,山田,S1,,,,,,,,管理中,,メモ,あり\r\n"
				+ "保管中,,,,佐藤,,,,,,,,,,,,なし\r\n")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(1));

		assertThat(row("AI02-1")).containsEntry("maker", "Dell").containsEntry("model", "M1")
				.containsEntry("serial_no", "S1").containsEntry("note", "メモ");
	}

	@Test
	@DisplayName("値がすべて空の行は飛ばす。足りない列は空。14列より右は見ない。1行目の右の空の列は無視する")
	void blankRowsAndColumns() throws Exception {
		upload(HEADER + ",,\r\n\r\n,,,\r\n 　,　,,\r\n" + ",".repeat(14) + "右だけ\r\n"
				+ "AI02-1,Dell,,,,,,,,,,管理中\r\n" + line("AI02-2") + ",右の値\r\n")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));
	}

	@ParameterizedTest
	@ValueSource(strings = { HEADER, HEADER + "\r\n", HEADER + "\r\n,,,\r\n\r\n" })
	@DisplayName("見出しだけ（空の行だけ）：201 で 0件。何も読み書きしない（4章の6）")
	void headerOnly(String content) throws Exception {
		upload(content).andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdCount").value(0));

		verify(categoryCriteria, never()).listAllOrdered();
		verify(equipmentCriteria, never()).listByManagementNos(anyCollection());
		verify(equipmentCriteria, never()).insert(any());
	}

	@Test
	@DisplayName("BOM 付きの UTF-8 を読める")
	void utf8WithBom() throws Exception {
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		content.writeBytes(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF });
		content.writeBytes(bytes(csv(line("AI02-1"))));

		upload(content.toByteArray()).andExpect(status().isCreated());

		assertThat(row("AI02-1")).containsEntry("status", "MANAGED");
	}

	@Test
	@DisplayName("Shift_JIS（CP932）を読める")
	void shiftJis() throws Exception {
		upload(csv(line("AI02-1", MAKER, "髙橋 ①")).getBytes(Charset.forName("windows-31j")))
				.andExpect(status().isCreated());

		assertThat(row("AI02-1")).containsEntry("maker", "髙橋 ①");
	}

	@Test
	@DisplayName("引用符で囲んだ値（中のカンマ・改行）を読める。改行コードは LF・CR でもよい")
	void quotedValuesAndLineBreaks() throws Exception {
		upload(HEADER + "\n" + line("AI02-1", NOTE, "\"赤,青\n2行目\"") + "\r" + line("AI02-2"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));

		assertThat(row("AI02-1")).containsEntry("note", "赤,青\n2行目");
	}

	@Test
	@DisplayName("' で始まる値は、外さずにそのまま読む（12章の No.13）")
	void leadingQuoteIsKept() throws Exception {
		upload(csv(line("AI02-1", MAKER, "'=Dell"))).andExpect(status().isCreated());

		assertThat(row("AI02-1")).containsEntry("maker", "'=Dell");
	}

	@Test
	@DisplayName("ログ：管理番号の一覧と件数を INFO で1行。ファイルの中身は残さない（12章の No.10）")
	void log(CapturedOutput output) throws Exception {
		upload(csv(line("AI02-1", NOTE, "ひみつのメモ"), line("AI02-2"))).andExpect(status().isCreated());

		assertThat(output.getAll().lines().filter(line -> line.contains("備品のCSVを取り込みました")))
				.singleElement().asString()
				.contains(" INFO ")
				.endsWith("備品のCSVを取り込みました（managementNo [AI02-1, AI02-2]、2件）");
		assertThat(output.getAll()).doesNotContain("ひみつのメモ");
	}

	@Test
	@DisplayName("ログ：行のエラーで登録しなかったときは、取り込みのログを残さない")
	void noLogWhenRowError(CapturedOutput output) throws Exception {
		upload(csv(line("AI02-1"), line(""))).andExpect(status().isBadRequest());

		assertThat(output.getAll()).doesNotContain("備品のCSVを取り込みました");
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

	static List<String> wrongHeaders() {
		String row = "\r\nAI02-1,,,,,,,,,,,管理中,,\r\n";
		return List.of(
				"",
				HEADER.replace(",備考", "") + row,
				HEADER.replace("メーカー,モデル", "モデル,メーカー") + row,
				HEADER + ",追加" + row,
				HEADER.replace("管理番号,", "管理番号 ,") + row,
				"\r\n" + HEADER + row,
				"AI02-1,,,,,,,,,,,管理中,,\r\n",
				HEADER + "\r\n\"AI02-1,,,,,,,,,,,管理中,,\r\n",
				HEADER + "\r\n\"AI02-1\"x,,,,,,,,,,,管理中,,\r\n");
	}

	@ParameterizedTest
	@MethodSource("wrongHeaders")
	@DisplayName("0バイト、1行目が違う、引用符が閉じていない・後ろに文字がある：file の欄の「1行目の列名が違います。…」。何も登録しない")
	void wrongHeader(String content) throws Exception {
		long before = equipmentCount();

		expectFileError(upload(content), WRONG_HEADER);

		assertThat(equipmentCount()).isEqualTo(before);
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
				new Object[] { line(""), NO_REQUIRED },
				new Object[] { line("A".repeat(31)), NO_TOO_LONG },
				new Object[] { line("ZI02-1"), NO_CATEGORY },
				new Object[] { line("AI02-1", MAKER, "m".repeat(51)), "メーカーは50文字以内で入力してください" },
				new Object[] { line("AI02-1", MODEL, "m".repeat(101)), "モデルは100文字以内で入力してください" },
				new Object[] { line("AI02-1", SERIAL_NO, "s".repeat(101)), "シリアルNoは100文字以内で入力してください" },
				new Object[] { line("AI02-1", SIZE, "s".repeat(21)), "サイズは20文字以内で入力してください" },
				new Object[] { line("AI02-1", RESOLUTION, "r".repeat(21)), "解像度は20文字以内で入力してください" },
				new Object[] { line("AI02-1", HEIGHT, "x"), "昇降は○か×で入力してください" },
				new Object[] { line("AI02-1", PIVOT, "あり"), "ピボットは○か×で入力してください" },
				new Object[] { line("AI02-1", PURCHASED, "2026年1月5日"), "購入日の形が正しくありません（例：2026/11/02）" },
				new Object[] { line("AI02-1", PURCHASED, "2031/01/02"), "購入日は今日以前の日付を入力してください" },
				new Object[] { line("AI02-1", WARRANTY, "2026/2/30"), "保証期日の形が正しくありません（例：2026/11/02）" },
				new Object[] { line("AI02-1", PURCHASED, "2026/1/5", WARRANTY, "2026/1/4"), "保証期日は購入日以降の日付を入力してください" },
				new Object[] { line("AI02-1", STATUS, "廃棄", DISPOSED, "26/1/5"), "廃棄日の形が正しくありません（例：2026/11/02）" },
				new Object[] { line("AI02-1", STATUS, "廃棄"), "廃棄日を入力してください" },
				new Object[] { line("AI02-1", DISPOSED, "2026/1/5"), "廃棄でない備品に廃棄日は入れられません" },
				new Object[] { line("AI02-1", STATUS, "廃棄", DISPOSED, "2031/01/02"), "廃棄日は今日以前の日付を入力してください" },
				new Object[] { line("AI02-1", STATUS, "廃棄", PURCHASED, "2026/1/5", DISPOSED, "2026/1/4"),
						"廃棄日は購入日以降の日付を入力してください" },
				new Object[] { line("AI02-1", STATUS, ""), STATUS_REQUIRED },
				new Object[] { line("AI02-1", STATUS, "MANAGED"), "管理状態は管理中・廃棄・不明のどれかにしてください" },
				new Object[] { line("AI02-1", CONFIRMED, "2026.1.5"), "最終確認日の形が正しくありません（例：2026/11/02）" },
				new Object[] { line("AI02-1", CONFIRMED, "2031/01/02"), "最終確認日に未来の日付は入れられません" },
				new Object[] { line("AI02-1", NOTE, "n".repeat(501)), "備考は500文字以内で入力してください" });
	}

	@ParameterizedTest
	@MethodSource("rowErrors")
	@DisplayName("行のエラーの文（画面設計・メッセージ一覧のとおり）。何も登録しない")
	void rowErrorMessages(String line, String message) throws Exception {
		long before = equipmentCount();
		String managementNo = line.substring(0, line.indexOf(','));

		expectRowErrors(upload(csv(line)), List.of(error(2, managementNo.isEmpty() ? null : managementNo, message)));

		assertThat(equipmentCount()).isEqualTo(before);
	}

	@Test
	@DisplayName("1行の中の誤りは、表の順にすべて返す。行番号の順に並び、空の行も行番号に数える。正しい行があっても、何も登録しない")
	void allErrorsInOrder() throws Exception {
		long before = equipmentCount();
		String bad = line("zI02-1", MAKER, "m".repeat(51), MODEL, "m".repeat(101), SERIAL_NO, "s".repeat(101), SIZE,
				"s".repeat(21), RESOLUTION, "r".repeat(21), HEIGHT, "x", PIVOT, "y", PURCHASED, "2099/1/1", WARRANTY,
				"2098/1/1", DISPOSED, "zz", CONFIRMED, "2099/1/1", NOTE, "n".repeat(501));

		expectRowErrors(upload(HEADER + "\r\n" + line("AI02-1") + "\r\n\r\n" + bad + "\r\n" + line("", MAKER, "m", STATUS, "", CONFIRMED, "2031/01/02") + "\r\n"),
				List.of(error(4, "zI02-1", NO_CATEGORY),
						error(4, "zI02-1", "メーカーは50文字以内で入力してください"),
						error(4, "zI02-1", "モデルは100文字以内で入力してください"),
						error(4, "zI02-1", "シリアルNoは100文字以内で入力してください"),
						error(4, "zI02-1", "サイズは20文字以内で入力してください"),
						error(4, "zI02-1", "解像度は20文字以内で入力してください"),
						error(4, "zI02-1", "昇降は○か×で入力してください"),
						error(4, "zI02-1", "ピボットは○か×で入力してください"),
						error(4, "zI02-1", "購入日は今日以前の日付を入力してください"),
						error(4, "zI02-1", "保証期日は購入日以降の日付を入力してください"),
						error(4, "zI02-1", "廃棄でない備品に廃棄日は入れられません"),
						error(4, "zI02-1", "最終確認日に未来の日付は入れられません"),
						error(4, "zI02-1", "備考は500文字以内で入力してください"),
						error(5, null, NO_REQUIRED),
						error(5, null, STATUS_REQUIRED),
						error(5, null, "最終確認日に未来の日付は入れられません")));

		assertThat(equipmentCount()).isEqualTo(before);
	}

	@Test
	@DisplayName("削除されていない備品の管理番号は登録できない。ファイルの中の重なりは、当てはまる行のすべてに出す。両方なら両方")
	void duplicates() throws Exception {
		insertEquipment("AI02-used", null);

		expectRowErrors(upload(csv(line("AI02-used"), line("AI02-twice"), line("AI02-used"), line("AI02-twice"))),
				List.of(error(2, "AI02-used", NO_IN_FILE), error(2, "AI02-used", NO_USED),
						error(3, "AI02-twice", NO_IN_FILE),
						error(4, "AI02-used", NO_IN_FILE), error(4, "AI02-used", NO_USED),
						error(5, "AI02-twice", NO_IN_FILE)));
	}

	@Test
	@DisplayName("削除された備品の管理番号は、使い直せる。大文字と小文字が違う番号は、別の番号")
	void deletedAndCaseDifferentNumbers() throws Exception {
		insertEquipment("AI02-old", "NOW()");
		insertEquipment("AI02-CASE", null);

		upload(csv(line("AI02-old"), line("AI02-case"))).andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.createdCount").value(2));
	}

	@Test
	@DisplayName("種別：削除された種別・頭文字のない種別の頭文字は「合う種別がありません」。大文字と小文字は区別する")
	void categoryRules() throws Exception {
		jdbc.update("UPDATE categories SET deleted_at = NOW() WHERE id = 6");
		jdbc.update("UPDATE categories SET initial = NULL WHERE id = 5");

		expectRowErrors(upload(csv(line("FI02-1"), line("EI02-2"), line("aI02-3"))),
				List.of(error(2, "FI02-1", NO_CATEGORY), error(3, "EI02-2", NO_CATEGORY),
						error(4, "aI02-3", NO_CATEGORY)));
	}

	@Test
	@DisplayName("一覧を読んだあと、押さえる前に削除された種別は、使わない（4章の7）")
	void categoryDisappearedBeforeLock() throws Exception {
		doReturn(null).when(categoryCriteria).findByIdForUpdate(5L);

		expectRowErrors(upload(csv(line("EI02-1"))), List.of(error(2, "EI02-1", NO_CATEGORY)));
	}

	@Test
	@DisplayName("順番の行が、押さえる前に削除された：次に ID が小さい行を順番の行にしてから、一覧を読み直す（4章の7）")
	void orderRowDisappearedBeforeLock() throws Exception {
		List<Long> ids = jdbc.queryForList("SELECT id FROM categories WHERE deleted_at IS NULL ORDER BY id", Long.class);
		doReturn(null).when(categoryCriteria).findByIdForUpdate(ids.get(0));

		upload(csv(line("EI02-1"))).andExpect(status().isCreated());

		InOrder order = inOrder(categoryCriteria);
		order.verify(categoryCriteria, calls(1)).findByIdForUpdate(ids.get(0));
		order.verify(categoryCriteria, calls(1)).findByIdForUpdate(ids.get(1));
		order.verify(categoryCriteria, calls(1)).listAllOrderedById();
	}

	@Test
	@DisplayName("足すときに重複禁止に当たった：その行の行のエラーにする（5章の No.8）")
	void duplicateKeyBecomesRowError() throws Exception {
		insertEquipment("AI02-used", null);
		doReturn(List.of()).when(equipmentCriteria).listByManagementNos(anyCollection());

		expectRowErrors(upload(csv(line("AI02-1"), line("AI02-used"))), List.of(error(3, "AI02-used", NO_USED)));

		// 読みの確かめ（Validator）ではなく、INSERT の重複禁止で見つけたこと
		verify(equipmentCriteria, times(2)).insert(any());
	}

	@Test
	@DisplayName("文字の組み立て方だけが違う2つの番号：データベースは同じとみなすので、後の行を行のエラーにする（5章の No.8 の備え）")
	void sameNumberForDatabaseOnly() throws Exception {
		// 「が」1文字と、「か」＋濁点
		String composed = "AI02-\u304c";
		String decomposed = "AI02-\u304b\u3099";

		expectRowErrors(upload(csv(line(composed), line(decomposed))), List.of(error(3, decomposed, NO_USED)));
	}

	@Test
	@DisplayName("管理番号のほかの重複禁止の例外は、行のエラーにせず 500")
	void unknownDuplicateKey() throws Exception {
		doThrow(new DuplicateKeyException("ほかの重複禁止（テスト用）")).when(equipmentCriteria).insert(any());

		upload(csv(line("AI02-1")))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.message").value(SERVER_ERROR))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("押さえる順：順番の行（ID がいちばん小さい種別）→ 一覧の読み直し → ID の小さい順 → 備品を読む → 足す（4章の7、8章）")
	void lockOrder() throws Exception {
		// 一覧（頭文字の順）では最後になるようにして、ID の順に押さえることを確かめる
		jdbc.update("UPDATE categories SET initial = NULL WHERE id = 1");
		List<Long> ids = jdbc.queryForList("SELECT id FROM categories WHERE deleted_at IS NULL ORDER BY id", Long.class);

		upload(csv(line("EI02-1"))).andExpect(status().isCreated());

		InOrder order = inOrder(categoryCriteria, equipmentCriteria);
		order.verify(categoryCriteria, calls(1)).listAllOrdered();
		order.verify(categoryCriteria, calls(1)).findByIdForUpdate(ids.get(0));
		order.verify(categoryCriteria, calls(1)).listAllOrderedById();
		for (Long id : ids) {
			order.verify(categoryCriteria, calls(1)).findByIdForUpdate(id);
		}
		order.verify(equipmentCriteria, calls(1)).listByManagementNos(anyCollection());
		order.verify(equipmentCriteria, calls(1)).insert(any());
	}

	// ---------- 認証・認可 ----------

	@Test
	@DisplayName("ログインしていない：401")
	void notLoggedIn() throws Exception {
		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv(line("AI02-1")))))
				.with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"));

		assertNotRegistered("AI02-1");
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403")
	void noCsrfToken() throws Exception {
		mockMvc.perform(multipart(URL).file(file("a.csv", bytes(csv(line("AI02-1"))))).with(loginAt(SOUMU)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value(DENIED));

		assertNotRegistered("AI02-1");
	}

	@Test
	@DisplayName("一般社員は使えない：403。何も登録しない")
	void forbiddenForGeneralEmployee() throws Exception {
		expectDenied(send(multipart(URL).file(file("a.csv", bytes(csv(line("AI02-1"))))), IPPAN));

		assertNotRegistered("AI02-1");
	}

	@Test
	@DisplayName("EQUIPMENT_CREATE のほかの権限項目を全部持っていても使えない：403")
	void forbiddenWithAllOtherPermissions() throws Exception {
		String email = userWith("I02 ほか全部",
				Arrays.stream(ALL_CODES).filter(code -> !code.equals("EQUIPMENT_CREATE")).toList());

		expectDenied(send(multipart(URL).file(file("a.csv", bytes(csv(line("AI02-1"))))), email));

		assertNotRegistered("AI02-1");
	}

	@Test
	@DisplayName("EQUIPMENT_CREATE だけを持つ人は使える：201")
	void allowedWithOnlyEquipmentCreate() throws Exception {
		String email = userWith("I02 登録だけ", List.of("EQUIPMENT_CREATE"));

		send(multipart(URL).file(file("a.csv", bytes(csv(line("AI02-1"))))), email).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("EQUIPMENT_CREATE がない人がファイルなしで送ると、403 より先に 400（12章の No.11）")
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

	/** 管理番号と、管理状態「管理中」だけの1行。changes は、列の位置と値の組。 */
	private static String line(String managementNo, Object... changes) {
		String[] values = new String[14];
		Arrays.fill(values, "");
		values[0] = managementNo;
		values[STATUS] = "管理中";
		for (int i = 0; i < changes.length; i += 2) {
			values[(Integer) changes[i]] = (String) changes[i + 1];
		}
		return String.join(",", values);
	}

	/** ちょうど size バイトの、1件分の CSV（見ない15列目を長くする） */
	private static byte[] ofSize(int size) {
		byte[] head = bytes(HEADER + "\r\n" + line("AI02-1") + ",");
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
		String email = "operator@i02.example.com";
		insertUser("I02op", email, roleId);
		return email;
	}

	/** 種別 A の備品を1件入れる。deletedAt は SQL の値（null なら削除されていない）。 */
	private void insertEquipment(String managementNo, String deletedAt) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, deleted_at, created_at, updated_at) "
				+ "VALUES (?, 1, 'MANAGED', " + (deletedAt == null ? "NULL" : deletedAt) + ", " + NOW + ", " + NOW + ")",
				managementNo);
	}

	/** 削除されていない備品の1件。日付は、文字（yyyy-MM-dd）で返す。 */
	private Map<String, Object> row(String managementNo) {
		return jdbc.queryForMap("SELECT category_id, maker, model, serial_no, size, resolution, height_adjustable, pivot, "
				+ "CAST(purchased_on AS CHAR) AS purchased_on, CAST(warranty_until AS CHAR) AS warranty_until, status, "
				+ "CAST(disposed_on AS CHAR) AS disposed_on, CAST(last_confirmed_on AS CHAR) AS last_confirmed_on, note "
				+ "FROM equipment WHERE management_no = ? AND deleted_at IS NULL", managementNo);
	}

	private long equipmentCount() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM equipment", Long.class);
	}

	private void assertNotRegistered(String managementNo) {
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE management_no = ?", Long.class,
				managementNo)).isZero();
	}
}

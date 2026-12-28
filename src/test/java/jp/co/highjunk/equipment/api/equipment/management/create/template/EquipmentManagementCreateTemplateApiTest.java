package jp.co.highjunk.equipment.api.equipment.management.create.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;

/**
 * E-01 テンプレートをダウンロードする（詳細設計 equipment/management/E-01_テンプレートのダウンロード.md）のテスト。
 * 備品・貸出履歴は、テストごとに入れて、終わったら元に戻す（@Transactional。docs/テスト方針.md 4章）。
 * 時計は、日本時間の 2031-01-01 00:30（UTC では前の日）に止める。
 * 最初のデータ（V2）の種別：1 PC、3 マウス、5 モニター。総務 soumu@example.com は CONFIRM_CSV を持ち、一般社員 ippan@example.com は持たない。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("E-01 テンプレートをダウンロードする")
class EquipmentManagementCreateTemplateApiTest {

	static final String URL = "/api/confirmation-csv/template";

	static final String SOUMU = "soumu@example.com";

	static final String IPPAN = "ippan@example.com";

	static final long PC = 1;

	static final long MOUSE = 3;

	static final long MONITOR = 5;

	static final String BOM = "\uFEFF";

	static final String HEADER = "管理番号,種別,メーカー,モデル,前回の最終確認日,確認日";

	static final String FILE_NAME = "確認用テンプレート_20310101.csv";

	@TestBean
	Clock clock;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	static Clock clock() {
		return Clock.fixed(Instant.parse("2030-12-31T15:30:00Z"), ZoneId.of("Asia/Tokyo"));
	}

	@Test
	@DisplayName("成功：200。見出しと、備品1件を1行。管理番号の順。日付は yyyy/MM/dd、値がない列と確認日は空")
	void csv() throws Exception {
		// 12月の末は、週の年（YYYY）と暦の年がずれる日。年の書き方の誤りに気づけるようにする
		equipment("D001", PC, "MANAGED", LocalDate.of(2025, 12, 29), null, null);
		equipment("C010", MOUSE, "MANAGED", null, null, null);
		equipment("C002", MOUSE, "MANAGED", null, null, null);
		equipment("B001", MONITOR, "MANAGED", LocalDate.of(2026, 10, 5), "EIZO", "EV2485, 24型");
		equipment("A001", PC, "MANAGED", LocalDate.of(2026, 1, 5), "DELL", "OptiPlex 7010");

		MockHttpServletResponse response = download(SOUMU);

		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(body(response)).isEqualTo(BOM + HEADER + "\r\n"
				+ "A001,PC,DELL,OptiPlex 7010,2026/01/05,\r\n"
				+ "B001,モニター,EIZO,\"EV2485, 24型\",2026/10/05,\r\n"
				+ "C002,マウス,,,,\r\n"
				+ "C010,マウス,,,,\r\n"
				+ "D001,PC,,,2025/12/29,\r\n");
	}

	@Test
	@DisplayName("ヘッダー：Content-Type は text/csv;charset=UTF-8。Content-Disposition は attachment で、ファイル名は日本時間の今日")
	void headers() throws Exception {
		MockHttpServletResponse response = download(SOUMU);

		assertThat(response.getHeader(HttpHeaders.CONTENT_TYPE)).isEqualTo("text/csv;charset=UTF-8");
		String disposition = response.getHeader(HttpHeaders.CONTENT_DISPOSITION);
		assertThat(disposition).startsWith("attachment;")
				.contains("filename=\"")
				.contains("filename*=UTF-8''" + URLEncoder.encode(FILE_NAME, StandardCharsets.UTF_8));
		assertThat(ContentDisposition.parse(disposition).getFilename()).isEqualTo(FILE_NAME);
	}

	@Test
	@DisplayName("ファイルの先頭は BOM（EF BB BF）")
	void startsWithBom() throws Exception {
		byte[] content = download(SOUMU).getContentAsByteArray();

		assertThat(Arrays.copyOf(content, 3)).containsExactly(0xEF, 0xBB, 0xBF);
	}

	@ParameterizedTest
	@ValueSource(strings = { "application/json", "*/*" })
	@DisplayName("Accept が application/json でも */* でも、200 で CSV が返る（406 にならない）")
	void acceptHeader(String accept) throws Exception {
		MockHttpServletResponse response = mockMvc.perform(get(URL).header(HttpHeaders.ACCEPT, accept).with(login(SOUMU)))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse();

		assertThat(response.getHeader(HttpHeaders.CONTENT_TYPE)).isEqualTo("text/csv;charset=UTF-8");
		assertThat(body(response)).startsWith(BOM + HEADER + "\r\n");
	}

	@Test
	@DisplayName("出すのは管理中で貸出中でない備品だけ：貸出中・廃棄・不明・削除済みは出さない。返却済み・取り消した貸出だけの備品は出す")
	void onlyManagedAndNotLent() throws Exception {
		long user = userId(IPPAN);
		equipment("A001", PC, "MANAGED", null, null, null);
		long lent = equipment("A002", PC, "MANAGED", null, null, null);
		loan(lent, user, null, null);
		long returned = equipment("A003", PC, "MANAGED", null, null, null);
		loan(returned, user, LocalDate.of(2026, 11, 1), null);
		long cancelled = equipment("A004", PC, "MANAGED", null, null, null);
		loan(cancelled, user, null, LocalDateTime.of(2026, 11, 1, 9, 0));
		long lentAgain = equipment("A005", PC, "MANAGED", null, null, null);
		loan(lentAgain, user, LocalDate.of(2026, 10, 1), null);
		loan(lentAgain, user, null, null);
		equipment("A006", PC, "DISPOSED", null, null, null);
		equipment("A007", PC, "MISSING", null, null, null);
		long deleted = equipment("A008", PC, "MANAGED", null, null, null);
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", deleted);

		assertThat(rows(download(SOUMU))).containsExactly("A001,PC,,,,", "A003,PC,,,,", "A004,PC,,,,");
	}

	@Test
	@DisplayName("備品が1件もない：200 で、見出しだけ")
	void noEquipment() throws Exception {
		MockHttpServletResponse response = download(SOUMU);

		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(body(response)).isEqualTo(BOM + HEADER + "\r\n");
	}

	@Test
	@DisplayName("対象が0件（備品はあるが、貸出中と廃棄だけ）：200 で、見出しだけ")
	void noTarget() throws Exception {
		long lent = equipment("A001", PC, "MANAGED", null, null, null);
		loan(lent, userId(IPPAN), null, null);
		equipment("A002", PC, "DISPOSED", null, null, null);

		MockHttpServletResponse response = download(SOUMU);

		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(body(response)).isEqualTo(BOM + HEADER + "\r\n");
	}

	@Test
	@DisplayName("数式の無害化：= + - @ で始まる管理番号・種別・メーカー・モデルは ' を付ける。' のあとに続く値にも1つ足す")
	void neutralizesFormulas() throws Exception {
		long category = category("@種別");
		equipment("=1+1", category, "MANAGED", null, "+maker", "-model");
		equipment("'=1", PC, "MANAGED", null, "@maker", "=a,b");

		assertThat(rows(download(SOUMU))).containsExactlyInAnyOrder(
				"'=1+1,'@種別,'+maker,'-model,,",
				"''=1,PC,'@maker,\"'=a,b\",,");
	}

	@Test
	@DisplayName("無害化しない値：全角の ＝ で始まる値と、途中に = がある値は、そのまま")
	void leavesOtherValues() throws Exception {
		equipment("A001", PC, "MANAGED", null, "＝maker", "A=1");

		assertThat(rows(download(SOUMU))).containsExactly("A001,PC,＝maker,A=1,,");
	}

	@Test
	@DisplayName("引用符：値に \" や改行があるときは \" で囲み、中の \" は2つにする")
	void quotes() throws Exception {
		equipment("A001", PC, "MANAGED", null, "A\r\nB", "24\" モニター");

		assertThat(body(download(SOUMU)))
				.isEqualTo(BOM + HEADER + "\r\n" + "A001,PC,\"A\r\nB\",\"24\"\" モニター\",,\r\n");
	}

	@Test
	@DisplayName("種別が削除済みでも、種別の名前を出す")
	void deletedCategory() throws Exception {
		long category = category("古い種別");
		equipment("A001", category, "MANAGED", null, null, null);
		jdbc.update("UPDATE categories SET deleted_at = NOW() WHERE id = ?", category);

		assertThat(rows(download(SOUMU))).containsExactly("A001,古い種別,,,,");
	}

	@Test
	@DisplayName("ログインしていない：401「ログインしてください。」。data・errors は null")
	void notLoggedIn() throws Exception {
		mockMvc.perform(get(URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("CONFIRM_CSV がない（一般社員）：403「この操作を行う権限がありません。」")
	void forbiddenForGeneralEmployee() throws Exception {
		mockMvc.perform(get(URL).with(login(IPPAN)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	@Test
	@DisplayName("CONFIRM_CSV のほかの権限項目を全部持っていても：403")
	void forbiddenWithAllOtherPermissions() throws Exception {
		long role = role("CSV以外の全部");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code)"
				+ " SELECT ?, code FROM permissions WHERE code <> 'CONFIRM_CSV'", role);
		String email = userWithRole(role);

		mockMvc.perform(get(URL).with(login(email)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	@Test
	@DisplayName("権限項目が CONFIRM_CSV だけでも：200")
	void onlyConfirmCsv() throws Exception {
		long role = role("CSVだけ");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'CONFIRM_CSV')", role);
		String email = userWithRole(role);

		assertThat(download(email).getStatus()).isEqualTo(200);
	}

	@Test
	@DisplayName("サーバーの不具合：500。2.4 の形の JSON で、決まった文を返す")
	void serverError() throws Exception {
		doThrow(new IllegalStateException("テスト用の失敗")).when(loanCriteria).listLent();

		mockMvc.perform(get(URL).header(HttpHeaders.ACCEPT, "application/json").with(login(SOUMU)))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.status").value(500))
				.andExpect(jsonPath("$.message")
						.value("問題が発生しました。時間をおいて、もう一度お試しください。続く場合は総務に連絡してください。"))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	MockHttpServletResponse download(String email) throws Exception {
		return mockMvc.perform(get(URL).with(login(email))).andReturn().getResponse();
	}

	static String body(MockHttpServletResponse response) {
		return new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	/** 見出しを除いた行（値の中に改行があるテストでは使わない） */
	static List<String> rows(MockHttpServletResponse response) {
		assertThat(response.getStatus()).isEqualTo(200);
		List<String> lines = Arrays.asList(body(response).split("\r\n"));
		assertThat(lines.get(0)).isEqualTo(BOM + HEADER);
		return lines.subList(1, lines.size());
	}

	RequestPostProcessor login(String email) {
		return authentication(new UsernamePasswordAuthenticationToken(
				new LoginUser(userId(email), LocalDateTime.now(clock)), null, List.of()));
	}

	long userId(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	long equipment(String managementNo, long categoryId, String status, LocalDate lastConfirmedOn, String maker,
			String model) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, last_confirmed_on, maker, model,"
				+ " created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, NOW(), NOW())", managementNo, categoryId,
				status, lastConfirmedOn, maker, model);
		return lastId();
	}

	void loan(long equipmentId, long userId, LocalDate returnedOn, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, deleted_at, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, ?, NOW(), NOW())", equipmentId, userId, LocalDate.of(2026, 9, 1), returnedOn,
				deletedAt);
	}

	long category(String name) {
		jdbc.update("INSERT INTO categories (name, created_at, updated_at) VALUES (?, NOW(), NOW())", name);
		return lastId();
	}

	long role(String name) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())",
				name);
		return lastId();
	}

	String userWithRole(long roleId) {
		String email = "e01-role@example.com";
		jdbc.update("INSERT INTO users (user_code, name, email, password_hash, role_id, created_at, updated_at)"
				+ " VALUES ('E01ROLE1', 'E-01 の確かめ', ?, 'x', ?, NOW(), NOW())", email, roleId);
		return email;
	}

	long lastId() {
		return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}
}

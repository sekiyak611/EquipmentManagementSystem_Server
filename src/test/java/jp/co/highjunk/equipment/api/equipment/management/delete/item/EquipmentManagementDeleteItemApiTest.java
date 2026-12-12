package jp.co.highjunk.equipment.api.equipment.management.delete.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentCategoryApiTestBase;

/**
 * C-05 備品を削除する（API設計 3.3、詳細設計 equipment/management/C-05_備品を削除する.md）のテスト。
 * ログインのしかたと最初のデータは testsupport.EquipmentCategoryApiTestBase（種別：1 PC。書き込みは、テストが終わるたびに元に戻る）。
 * 総務 soumu@example.com は EQUIPMENT_DELETE を持ち、一般社員 ippan@example.com は持たない。
 * 同時に操作されたときの守りは EquipmentManagementDeleteItemLockTest。
 */
@DisplayName("C-05 備品を削除する")
class EquipmentManagementDeleteItemApiTest extends EquipmentCategoryApiTestBase {

	static final String OK = "処理が正常に完了しました。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String INVALID = "入力内容に誤りがあります。";

	static final String LENT = "貸出中の備品は削除できません。先に返却を登録してください。";

	static final String WARNING_DISPOSED = "この備品は『廃棄』になっています。廃棄した備品は、削除せずに残しておくことをおすすめします。それでも削除しますか？";

	static final String WARNING_MISSING = "この備品は『不明』になっています。見つかったときのために、削除せずに残しておくことをおすすめします。それでも削除しますか？";

	@Autowired
	Clock clock;

	/** 削除する備品（管理番号 E001、PC、管理中、version 0。作った人・更新した人は一般社員、作った日時・更新日時は 2026-01-01 09:00:00） */
	long id;

	@BeforeEach
	void setUp() {
		id = insertEquipment("E001", "MANAGED");
	}

	// ---- ①成功（削除する） ----

	@Test
	@DisplayName("管理中の備品：200、data は null。論理削除（deleted_at に今・version が1増える・更新者）で、行は残り、ほかの列は変わらない")
	void managedIsDeleted() throws Exception {
		remove(SOUMU, id, "")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value(OK))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		Map<String, Object> row = row(id);
		LocalDateTime now = LocalDateTime.now(clock);
		assertThat((LocalDateTime) row.get("deleted_at")).isBetween(now.minusMinutes(1), now.plusMinutes(1));
		assertThat((LocalDateTime) row.get("updated_at")).isBetween(now.minusMinutes(1), now.plusMinutes(1));
		// 削除した日時と更新した日時は、どちらも同じ「Clock の今」（C-05 の4章 6）
		assertThat(row.get("deleted_at")).isEqualTo(row.get("updated_at"));
		assertThat(row.get("version")).isEqualTo(1);
		assertThat(row.get("updated_by")).isEqualTo(userId(SOUMU));
		// 物理的には消さない（行は残り、ほかの列は変わらない）
		assertThat(row.get("management_no")).isEqualTo("E001");
		assertThat(row.get("category_id")).isEqualTo(1L);
		assertThat(row.get("status")).isEqualTo("MANAGED");
		assertThat(row.get("created_by")).isEqualTo(userId(IPPAN));
		assertThat(row.get("created_at").toString()).isEqualTo("2026-01-01T09:00");
	}

	@Test
	@DisplayName("削除するとき、いまの version に1を足す（version が 5 なら 6）")
	void versionIncrementsFromCurrent() throws Exception {
		jdbc.update("UPDATE equipment SET version = 5 WHERE id = ?", id);
		remove(SOUMU, id, "").andExpect(status().isOk());
		assertThat(row(id).get("version")).isEqualTo(6);
	}

	@ParameterizedTest(name = "管理中の備品は、{0} でも、警告なしでそのまま削除する")
	@ValueSource(strings = { "", "?warningConfirmed=false", "?warningConfirmed=true" })
	@DisplayName("管理中の備品は、warningConfirmed を付けても付けなくても、警告なしでそのまま削除する")
	void managedIgnoresWarningConfirmed(String query) throws Exception {
		remove(SOUMU, id, query)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").value(nullValue()));
		assertThat(row(id).get("deleted_at")).isNotNull();
	}

	@ParameterizedTest(name = "管理状態 {0}：warningConfirmed=true なら、警告を出さずに削除する")
	@ValueSource(strings = { "DISPOSED", "MISSING" })
	@DisplayName("廃棄・不明の備品も、warningConfirmed=true なら、警告を出さずに削除する")
	void confirmedDeletesDisposedAndMissing(String status) throws Exception {
		jdbc.update("UPDATE equipment SET status = ?, disposed_on = ? WHERE id = ?", status,
				"DISPOSED".equals(status) ? "2026-12-01" : null, id);
		remove(SOUMU, id, "?warningConfirmed=true")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.message").value(OK))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		Map<String, Object> row = row(id);
		assertThat(row.get("deleted_at")).isNotNull();
		assertThat(row.get("version")).isEqualTo(1);
		assertThat(row.get("status")).isEqualTo(status);
	}

	@Test
	@DisplayName("貸出履歴・催促履歴は消さずに残す（返却済み・取り消し済みの貸出履歴と、催促した備品の記録）")
	void historiesAreKept() throws Exception {
		long returned = insertLoan(id, userId(IPPAN), "'2026-12-05'", "NULL");
		long cancelled = insertLoan(id, userId(IPPAN), "NULL", "NOW()");
		jdbc.update("INSERT INTO reminder_runs (target_month, started_at, success_count, failure_count)"
				+ " VALUES ('2020-01', NOW(), 1, 0)");
		long runId = jdbc.queryForObject("SELECT MAX(id) FROM reminder_runs", Long.class);
		jdbc.update("INSERT INTO reminder_logs (run_id, user_id, sent_at, result) VALUES (?, ?, NOW(), 'SUCCESS')", runId,
				userId(IPPAN));
		long logId = jdbc.queryForObject("SELECT MAX(id) FROM reminder_logs", Long.class);
		jdbc.update("INSERT INTO reminder_log_items (log_id, equipment_id) VALUES (?, ?)", logId, id);

		remove(SOUMU, id, "").andExpect(status().isOk());

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE id IN (?, ?)", Integer.class, returned, cancelled))
				.isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND deleted_at IS NULL",
				Integer.class, id)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reminder_log_items WHERE equipment_id = ?", Integer.class, id))
				.isEqualTo(1);
	}

	@Test
	@DisplayName("返却済みの貸出履歴・取り消し済みの貸出履歴だけがある備品は、貸出中ではないので削除できる")
	void returnedAndCancelledLoansDoNotBlock() throws Exception {
		insertLoan(id, userId(IPPAN), "'2026-12-05'", "NULL");
		insertLoan(id, userId(IPPAN), "NULL", "NOW()");
		remove(SOUMU, id, "").andExpect(status().isOk());
		assertThat(row(id).get("deleted_at")).isNotNull();
	}

	@Test
	@DisplayName("削除した備品の管理番号は、ほかの備品で使い直せる（削除前は重複で入れられない）")
	void managementNoCanBeReused() throws Exception {
		assertThatThrownBy(() -> insertEquipment("E001", "MANAGED")).isInstanceOf(DuplicateKeyException.class);
		remove(SOUMU, id, "").andExpect(status().isOk());
		long reused = insertEquipment("E001", "MANAGED");
		assertThat(reused).isNotEqualTo(id);
		assertThat(row(reused).get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("ほかの備品は削除されない。削除した備品は、C-02（1件を見る）で 404 になり、もう一度削除しても 404")
	void onlyTheTargetIsDeleted() throws Exception {
		long other = insertEquipment("E002", "MANAGED");
		remove(SOUMU, id, "").andExpect(status().isOk());
		assertThat(row(other).get("deleted_at")).isNull();
		assertThat(row(other).get("version")).isEqualTo(0);
		mockMvc.perform(get("/api/equipment/" + id).with(login(SOUMU))).andExpect(status().isNotFound());
		remove(SOUMU, id, "").andExpect(status().isNotFound());
		mockMvc.perform(get("/api/equipment/" + other).with(login(SOUMU))).andExpect(status().isOk());
	}

	// ---- 警告（200。削除しない） ----

	@ParameterizedTest(name = "廃棄の備品：{0} は、警告を返して削除しない")
	@ValueSource(strings = { "", "?warningConfirmed=false" })
	@DisplayName("廃棄の備品で warningConfirmed が false（省略を含む）：200 と警告（W00088 の文）。削除せず、何も書き換えない")
	void disposedWarns(String query) throws Exception {
		jdbc.update("UPDATE equipment SET status = 'DISPOSED', disposed_on = '2026-12-01' WHERE id = ?", id);
		remove(SOUMU, id, query)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value(OK))
				.andExpect(jsonPath("$.data.length()").value(2))
				.andExpect(jsonPath("$.data.warning").value(true))
				.andExpect(jsonPath("$.data.messages").value(contains(WARNING_DISPOSED)))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
	}

	@ParameterizedTest(name = "不明の備品：{0} は、警告を返して削除しない")
	@ValueSource(strings = { "", "?warningConfirmed=false" })
	@DisplayName("不明の備品で warningConfirmed が false（省略を含む）：200 と警告（W00089 の文）。削除せず、何も書き換えない")
	void missingWarns(String query) throws Exception {
		jdbc.update("UPDATE equipment SET status = 'MISSING' WHERE id = ?", id);
		remove(SOUMU, id, query)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.message").value(OK))
				.andExpect(jsonPath("$.data.length()").value(2))
				.andExpect(jsonPath("$.data.warning").value(true))
				.andExpect(jsonPath("$.data.messages").value(contains(WARNING_MISSING)))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
	}

	@Test
	@DisplayName("警告を見て、warningConfirmed=true で呼び直すと削除する。そのあと、もう一度呼ぶと 404")
	void warnThenConfirm() throws Exception {
		jdbc.update("UPDATE equipment SET status = 'DISPOSED', disposed_on = '2026-12-01' WHERE id = ?", id);
		remove(SOUMU, id, "").andExpect(jsonPath("$.data.warning").value(true));
		assertNotChanged(id);
		remove(SOUMU, id, "?warningConfirmed=true")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").value(nullValue()));
		assertThat(row(id).get("deleted_at")).isNotNull();
		assertThat(row(id).get("version")).isEqualTo(1);
		remove(SOUMU, id, "?warningConfirmed=true").andExpect(status().isNotFound());
	}

	// ---- 貸出中（400） ----

	@ParameterizedTest(name = "借りている人 {0}：貸出中の管理中の備品は、削除できない")
	@ValueSource(strings = { "soumu@example.com", "ippan@example.com" })
	@DisplayName("貸出中の備品（管理中）：400（貸出中の文）。errors は null。借りている人がだれでも同じ。削除しない")
	void lentIsRejected(String borrower) throws Exception {
		insertLoan(id, userId(borrower), "NULL", "NULL");
		remove(SOUMU, id, "")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(LENT))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
	}

	@ParameterizedTest(name = "管理状態 {0}、{1}：貸出中なら、警告ではなく貸出中のエラー（400）")
	@CsvSource({ "DISPOSED,''", "MISSING,''", "DISPOSED,?warningConfirmed=true", "MISSING,?warningConfirmed=true",
			"MANAGED,?warningConfirmed=true" })
	@DisplayName("貸出中の廃棄・不明の備品：warningConfirmed が false でも true でも、警告より先に貸出中のエラー（400）。削除しない")
	void lentBeforeWarning(String status, String query) throws Exception {
		jdbc.update("UPDATE equipment SET status = ?, disposed_on = ? WHERE id = ?", status,
				"DISPOSED".equals(status) ? "2026-12-01" : null, id);
		insertLoan(id, userId(IPPAN), "NULL", "NULL");
		remove(SOUMU, id, query)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(LENT))
				.andExpect(jsonPath("$.data").value(nullValue()))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(row(id).get("deleted_at")).isNull();
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	@Test
	@DisplayName("返却済みの貸出履歴があっても、いま貸出中の履歴が1つでもあれば削除できない")
	void returnedPlusLent() throws Exception {
		insertLoan(id, userId(IPPAN), "'2026-12-05'", "NULL");
		insertLoan(id, userId(IPPAN), "NULL", "NULL");
		remove(SOUMU, id, "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(LENT));
		assertNotChanged(id);
	}

	// ---- 見つからない（404） ----

	@Test
	@DisplayName("ない備品：404（対象が見つかりません。）。errors は null。warningConfirmed=true でも同じ")
	void notFound() throws Exception {
		remove(SOUMU, 999_999, "")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		remove(SOUMU, 999_999, "?warningConfirmed=true").andExpect(status().isNotFound());
	}

	@ParameterizedTest(name = "備品の ID {0}：404")
	@ValueSource(strings = { "0", "-1" })
	@DisplayName("ID が 0 や負の数：ある備品ではないので 404（形が数なので 400 ではない）")
	void zeroOrNegativeIdIs404(String idText) throws Exception {
		int before = countAlive();
		mockMvc.perform(delete("/api/equipment/" + idText).with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND));
		assertThat(countAlive()).isEqualTo(before);
	}

	@Test
	@DisplayName("削除済みの備品：404。廃棄でも警告は出さず、貸出中の履歴が残っていても貸出中のエラーではなく 404（ないが先）")
	void deletedIsNotFoundFirst() throws Exception {
		jdbc.update("UPDATE equipment SET status = 'DISPOSED', disposed_on = '2026-12-01', deleted_at = NOW() WHERE id = ?", id);
		insertLoan(id, userId(IPPAN), "NULL", "NULL");
		remove(SOUMU, id, "")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.data").value(nullValue()));
		remove(SOUMU, id, "?warningConfirmed=true").andExpect(status().isNotFound());
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	// ---- 入力の誤り（400） ----

	@ParameterizedTest(name = "備品の ID {0}：400")
	@ValueSource(strings = { "abc", "1.5", "99999999999999999999" })
	@DisplayName("ID が数でない：400（入力内容に誤りがあります。）。errors は null。何も削除しない")
	void idIsNotANumber(String idText) throws Exception {
		int before = countAlive();
		mockMvc.perform(delete("/api/equipment/" + idText).with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
		assertThat(countAlive()).as("削除されていない備品の数は変わらない").isEqualTo(before);
	}

	@ParameterizedTest(name = "warningConfirmed={0}：400")
	@ValueSource(strings = { "abc", "maybe", "2x" })
	@DisplayName("warningConfirmed が真偽（true・false）でない：400（入力内容に誤りがあります。）。errors は null。削除しない")
	void warningConfirmedIsNotBoolean(String value) throws Exception {
		remove(SOUMU, id, "?warningConfirmed=" + value)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
	}

	// ---- ③401・④403 ----

	@Test
	@DisplayName("ログインしていない：401（ログインしてください。）。削除しない")
	void notLoggedIn() throws Exception {
		mockMvc.perform(delete("/api/equipment/" + id).with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
	}

	@Test
	@DisplayName("権限項目 EQUIPMENT_DELETE がない（一般社員）：403。削除しない。警告も出さない")
	void noPermission() throws Exception {
		remove(IPPAN, id, "")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.status").value(403))
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
		jdbc.update("UPDATE equipment SET status = 'DISPOSED', disposed_on = '2026-12-01' WHERE id = ?", id);
		remove(IPPAN, id, "").andExpect(status().isForbidden()).andExpect(jsonPath("$.data").value(nullValue()));
		remove(IPPAN, id, "?warningConfirmed=true").andExpect(status().isForbidden());
		assertThat(row(id).get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("権限がない人が、ない備品・貸出中の備品を指定しても 403（備品があるかを教えない）")
	void noPermissionHidesExistence() throws Exception {
		insertLoan(id, userId(IPPAN), "NULL", "NULL");
		remove(IPPAN, 999_999, "").andExpect(status().isForbidden());
		remove(IPPAN, id, "").andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
	}

	@Test
	@DisplayName("EQUIPMENT_DELETE だけがない人（ほかの権限は持つ）：403。権限項目 EQUIPMENT_DELETE を確かめている（別の権限項目では通らない）")
	void onlyDeletePermissionMissing() throws Exception {
		jdbc.update("DELETE FROM role_permissions WHERE role_id = (SELECT role_id FROM users WHERE email = ?)"
				+ " AND permission_code = 'EQUIPMENT_DELETE'", SOUMU);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM role_permissions WHERE role_id = (SELECT role_id FROM users WHERE email = ?)"
				+ " AND permission_code = 'EQUIPMENT_UPDATE'", Integer.class, SOUMU)).isEqualTo(1);
		remove(SOUMU, id, "")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"));
		assertNotChanged(id);
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。削除しない")
	void noCsrf() throws Exception {
		mockMvc.perform(delete("/api/equipment/" + id).with(login(SOUMU)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertNotChanged(id);
	}

	// ---- 道具 ----

	ResultActions remove(String email, long equipmentId, String query) throws Exception {
		return mockMvc.perform(delete("/api/equipment/" + equipmentId + query).with(login(email))
				.with(CsrfTestHelper.csrfToken(mockMvc)));
	}

	Map<String, Object> row(long equipmentId) {
		return jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", equipmentId);
	}

	/** 削除されておらず、version・更新者・更新日時が、作ったときのまま（何も書き換えていない）ことを確かめる。 */
	void assertNotChanged(long equipmentId) {
		Map<String, Object> row = row(equipmentId);
		assertThat(row.get("deleted_at")).isNull();
		assertThat(row.get("version")).isEqualTo(0);
		assertThat(row.get("updated_by")).isEqualTo(userId(IPPAN));
		assertThat(row.get("updated_at").toString()).isEqualTo("2026-01-01T09:00");
	}

	/** 削除されていない備品の数 */
	int countAlive() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM equipment WHERE deleted_at IS NULL", Integer.class);
	}

	long insertEquipment(String managementNo, String status) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, last_confirmed_on, created_at, created_by,"
				+ " updated_at, updated_by) VALUES (?, 1, ?, '2026-11-11', '2026-01-01 09:00:00', ?, '2026-01-01 09:00:00', ?)",
				managementNo, status, userId(IPPAN), userId(IPPAN));
		return jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = ? AND deleted_at IS NULL", Long.class,
				managementNo);
	}

	/** 貸出履歴を足す。returnedOn・deletedAt は SQL の書き方（日付は '2026-12-05'、空は NULL、今は NOW()）。足した貸出履歴の ID を返す */
	long insertLoan(long equipmentId, long userId, String returnedOn, String deletedAt) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, created_at, updated_at, deleted_at)"
				+ " VALUES (?, ?, '2026-12-01', " + returnedOn + ", NOW(), NOW(), " + deletedAt + ")", equipmentId, userId);
		return jdbc.queryForObject("SELECT MAX(id) FROM loans", Long.class);
	}
}

package jp.co.highjunk.equipment.api.equipment.management.update.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentCategoryApiTestBase;

/**
 * C-04 備品を変える（API設計 3.3、詳細設計 equipment/management/C-04_備品を変える.md）のテスト。
 * ログインのしかたと最初のデータは testsupport.EquipmentCategoryApiTestBase（種別：1 PC、3 マウス。書き込みは、テストが終わるたびに元に戻る）。
 * 今日は、アプリの時計（Clock）の今日。総務 soumu@example.com は EQUIPMENT_UPDATE を持ち、一般社員 ippan@example.com は持たない。
 * 同時に操作されたときの守りは EquipmentManagementUpdateItemLockTest、確かめのあとに変えられたときは EquipmentManagementUpdateItemRaceApiTest。
 */
@DisplayName("C-04 備品を変える")
class EquipmentManagementUpdateItemApiTest extends EquipmentCategoryApiTestBase {

	static final String CONFLICT = "ほかの人が先にこの備品を更新しました。画面を開き直して、最新の内容を確かめてください。";

	static final String NOT_FOUND = "対象が見つかりません。";

	static final String INVALID = "入力内容に誤りがあります。";

	static final String LENT_DISPOSE = "貸出中の備品は廃棄にできません。先に返却を登録してください";

	@Autowired
	Clock clock;

	LocalDate today;

	/** 変える備品（管理番号 E001、PC、管理中、version 0。最終確認日 2026-11-11、作った人は一般社員、作った日時 2026-01-01 09:00:00） */
	long id;

	@BeforeEach
	void setUp() {
		today = LocalDate.now(clock);
		id = insertEquipment("E001", 1, "MANAGED");
	}

	// ---- ①成功 ----

	@Test
	@DisplayName("すべての項目：200。data は C-01 の1件と同じ10項目。種別・項目が変わり、version が1増え、更新者・更新日時が入る")
	void allFields() throws Exception {
		update(SOUMU, id, """
				{"categoryId":3,"maker":"EIZO","model":"EV2485","serialNo":"SN-1","size":"24インチ","resolution":"1920×1200",
				 "heightAdjustable":true,"pivot":false,"purchasedOn":"2024-04-01","warrantyUntil":"2027-03-31",
				 "status":"MANAGED","note":"会議室用","version":0}
				""")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value(200))
				.andExpect(jsonPath("$.message").value("処理が正常に完了しました。"))
				.andExpect(jsonPath("$.data.length()").value(10))
				.andExpect(jsonPath("$.data.id").value(id))
				.andExpect(jsonPath("$.data.managementNo").value("E001"))
				.andExpect(jsonPath("$.data.categoryName").value("マウス"))
				.andExpect(jsonPath("$.data.maker").value("EIZO"))
				.andExpect(jsonPath("$.data.model").value("EV2485"))
				.andExpect(jsonPath("$.data.status").value("MANAGED"))
				.andExpect(jsonPath("$.data.loanStatus").value("IN_STOCK"))
				.andExpect(jsonPath("$.data.borrowerName").value(nullValue()))
				.andExpect(jsonPath("$.data.lastConfirmedOn").value("2026-11-11"))
				.andExpect(jsonPath("$.data.confirmedThisMonth").value(false))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		Map<String, Object> row = row(id);
		assertThat(row.get("category_id")).isEqualTo(3L);
		assertThat(row.get("maker")).isEqualTo("EIZO");
		assertThat(row.get("model")).isEqualTo("EV2485");
		assertThat(row.get("serial_no")).isEqualTo("SN-1");
		assertThat(row.get("size")).isEqualTo("24インチ");
		assertThat(row.get("resolution")).isEqualTo("1920×1200");
		assertThat(row.get("height_adjustable")).isEqualTo(true);
		assertThat(row.get("pivot")).isEqualTo(false);
		assertThat(row.get("purchased_on").toString()).isEqualTo("2024-04-01");
		assertThat(row.get("warranty_until").toString()).isEqualTo("2027-03-31");
		assertThat(row.get("status")).isEqualTo("MANAGED");
		assertThat(row.get("disposed_on")).isNull();
		assertThat(row.get("note")).isEqualTo("会議室用");
		assertThat(row.get("version")).isEqualTo(1);
		assertThat(row.get("updated_by")).isEqualTo(userId(SOUMU));
		// 更新日時は、アプリの時計の今（作ったときの 2026-01-01 09:00 のままではない）
		LocalDateTime now = LocalDateTime.now(clock);
		assertThat((LocalDateTime) row.get("updated_at")).isBetween(now.minusMinutes(1), now.plusMinutes(1));
		assertThat(row.get("deleted_at")).isNull();
	}

	@Test
	@DisplayName("管理番号・最終確認日・作った日時・作った人は変えない。送られた managementNo・lastConfirmedOn・知らない項目は使わない")
	void unchangedColumns() throws Exception {
		update(SOUMU, id, "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":0,\"managementNo\":\"ZZZ999\","
				+ "\"lastConfirmedOn\":\"2020-01-01\",\"unknown\":\"x\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.managementNo").value("E001"))
				.andExpect(jsonPath("$.data.lastConfirmedOn").value("2026-11-11"));
		Map<String, Object> row = row(id);
		assertThat(row.get("management_no")).isEqualTo("E001");
		assertThat(row.get("last_confirmed_on").toString()).isEqualTo("2026-11-11");
		assertThat(row.get("created_by")).isEqualTo(userId(IPPAN));
		assertThat(row.get("created_at").toString()).isEqualTo("2026-01-01T09:00");
	}

	@Test
	@DisplayName("送られなかった任意の項目は空（null）に変わる（PUT は、変えられる項目をすべて送り直す形）")
	void omittedOptionalsBecomeNull() throws Exception {
		jdbc.update("UPDATE equipment SET maker='A', model='B', serial_no='C', size='D', resolution='E', height_adjustable=1,"
				+ " pivot=1, purchased_on='2024-04-01', warranty_until='2027-03-31', note='N' WHERE id = ?", id);
		update(SOUMU, id, "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":0}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.maker").value(nullValue()))
				.andExpect(jsonPath("$.data.model").value(nullValue()));
		Map<String, Object> row = row(id);
		for (String column : List.of("maker", "model", "serial_no", "size", "resolution", "height_adjustable", "pivot",
				"purchased_on", "warranty_until", "note")) {
			assertThat(row.get(column)).as(column).isNull();
		}
	}

	@Test
	@DisplayName("文字の項目は前後の空白（全角も）を取り除き、空・空白だけなら null にする")
	void strip() throws Exception {
		update(SOUMU, id, "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":0,\"maker\":\" Lenovo \",\"model\":\"  \","
				+ "\"serialNo\":\"\",\"note\":\"　\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.maker").value("Lenovo"))
				.andExpect(jsonPath("$.data.model").value(nullValue()));
		Map<String, Object> row = row(id);
		assertThat(row.get("serial_no")).isNull();
		assertThat(row.get("note")).isNull();
	}

	@Test
	@DisplayName("文字数の上限ちょうどは保存できる")
	void maxLengths() throws Exception {
		update(SOUMU, id, "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":0,\"maker\":\"" + "あ".repeat(50)
				+ "\",\"model\":\"" + "m".repeat(100) + "\",\"serialNo\":\"" + "s".repeat(100) + "\",\"size\":\""
				+ "z".repeat(20) + "\",\"resolution\":\"" + "r".repeat(20) + "\",\"note\":\"" + "備".repeat(500) + "\"}")
				.andExpect(status().isOk());
		Map<String, Object> row = row(id);
		assertThat((String) row.get("maker")).hasSize(50);
		assertThat((String) row.get("model")).hasSize(100);
		assertThat((String) row.get("serial_no")).hasSize(100);
		assertThat((String) row.get("size")).hasSize(20);
		assertThat((String) row.get("resolution")).hasSize(20);
		assertThat((String) row.get("note")).hasSize(500);
	}

	@Test
	@DisplayName("保存のたびに version を1増やす。同じ version でもう一度送ると 409、新しい version なら保存できる")
	void versionIncrements() throws Exception {
		update(SOUMU, id, body("")).andExpect(status().isOk());
		assertThat(row(id).get("version")).isEqualTo(1);
		update(SOUMU, id, body("")).andExpect(status().isConflict());
		assertThat(row(id).get("version")).isEqualTo(1);
		update(SOUMU, id, body("").replace("\"version\":0", "\"version\":1")).andExpect(status().isOk());
		assertThat(row(id).get("version")).isEqualTo(2);
	}

	@Test
	@DisplayName("貸出中の備品を保存すると、data は貸出中（LENT）と借用者の氏名。貸出履歴は変えない")
	void lentEquipment() throws Exception {
		insertLoan(id, userId(IPPAN), null, null);
		String borrower = jdbc.queryForObject("SELECT name FROM users WHERE email = ?", String.class, IPPAN);
		update(SOUMU, id, "{\"categoryId\":3,\"status\":\"MANAGED\",\"version\":0,\"maker\":\"EIZO\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"))
				.andExpect(jsonPath("$.data.borrowerName").value(borrower));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL",
				Integer.class, id)).isEqualTo(1);
	}

	// ---- ③401・④403 ----

	@Test
	@DisplayName("ログインしていない：401")
	void notLoggedIn() throws Exception {
		mockMvc.perform(put("/api/equipment/" + id).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body(",\"maker\":\"X\"")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("ログインしてください。"))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(row(id).get("maker")).isNull();
	}

	@Test
	@DisplayName("CSRF の合言葉がない：403。変えない")
	void noCsrf() throws Exception {
		mockMvc.perform(put("/api/equipment/" + id).with(login(SOUMU))
				.contentType(MediaType.APPLICATION_JSON).content(body(",\"maker\":\"X\"")))
				.andExpect(status().isForbidden());
		assertThat(row(id).get("maker")).isNull();
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	@Test
	@DisplayName("EQUIPMENT_UPDATE がない（一般社員）：403。変えない")
	void forbidden() throws Exception {
		update(IPPAN, id, body(",\"maker\":\"X\""))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("この操作を行う権限がありません。"))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(row(id).get("version")).isEqualTo(0);
		assertThat(row(id).get("maker")).isNull();
	}

	// ---- ②入力の誤り（400） ----

	static Stream<Arguments> invalidInputs() {
		return Stream.of(
				Arguments.of("種別がない", "categoryId", "{\"status\":\"MANAGED\",\"version\":0}", "種別を選んでください"),
				Arguments.of("メーカーが51文字", "maker", extra(",\"maker\":\"" + "M".repeat(51) + "\""), "メーカーは50文字以内で入力してください"),
				Arguments.of("モデルが101文字", "model", extra(",\"model\":\"" + "m".repeat(101) + "\""), "モデルは100文字以内で入力してください"),
				Arguments.of("シリアルNoが101文字", "serialNo", extra(",\"serialNo\":\"" + "s".repeat(101) + "\""), "シリアルNoは100文字以内で入力してください"),
				Arguments.of("サイズが21文字", "size", extra(",\"size\":\"" + "S".repeat(21) + "\""), "サイズは20文字以内で入力してください"),
				Arguments.of("解像度が21文字", "resolution", extra(",\"resolution\":\"" + "R".repeat(21) + "\""), "解像度は20文字以内で入力してください"),
				Arguments.of("備考が501文字", "note", extra(",\"note\":\"" + "n".repeat(501) + "\""), "備考は500文字以内で入力してください"));
	}

	static String extra(String more) {
		return "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":0" + more + "}";
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidInputs")
	@DisplayName("入力の誤り：400。errors に入力欄ごとの文（画面設計 12章）。変えない")
	void invalid(String name, String field, String json, String message) throws Exception {
		update(SOUMU, id, json)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value(field))
				.andExpect(jsonPath("$.errors[0].message").value(message));
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("brokenJsonCases")
	@DisplayName("JSON が読めない（status・version がない、status が3つ以外、日付・真偽の形でない、JSON が壊れている）：400、errors は null")
	void brokenJson(String name, String json) throws Exception {
		update(SOUMU, id, json)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	static Stream<Arguments> brokenJsonCases() {
		return Stream.of(
				Arguments.of("status がない", "{\"categoryId\":1,\"version\":0}"),
				Arguments.of("status が null", "{\"categoryId\":1,\"status\":null,\"version\":0}"),
				Arguments.of("status が3つ以外", "{\"categoryId\":1,\"status\":\"BROKEN\",\"version\":0}"),
				Arguments.of("version がない", "{\"categoryId\":1,\"status\":\"MANAGED\"}"),
				Arguments.of("version が null", "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":null}"),
				Arguments.of("日付の形でない", extra(",\"purchasedOn\":\"2026/11/01\"")),
				Arguments.of("真偽でない", extra(",\"pivot\":\"はい\"")),
				Arguments.of("JSON が壊れている", "{\"categoryId\":"));
	}

	@Test
	@DisplayName("パスの ID が数でない：400、errors は null")
	void pathNotNumber() throws Exception {
		mockMvc.perform(put("/api/equipment/abc").with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(body("")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors").value(nullValue()));
	}

	// ---- ⑤決まりに合わない・ぶつかった ----

	@Test
	@DisplayName("備品がない・削除済み：404「対象が見つかりません。」")
	void notFound() throws Exception {
		update(SOUMU, 999_999, body(""))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value(NOT_FOUND))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", id);
		update(SOUMU, id, body("")).andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value(NOT_FOUND));
	}

	@Test
	@DisplayName("version が今と違う（先に保存されていた）：409 の文。変えない。今より大きい version も 409")
	void versionMismatch() throws Exception {
		jdbc.update("UPDATE equipment SET version = 3 WHERE id = ?", id);
		update(SOUMU, id, body(",\"maker\":\"X\"").replace("\"version\":0", "\"version\":2"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.message").value(CONFLICT))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		update(SOUMU, id, body(",\"maker\":\"X\"").replace("\"version\":0", "\"version\":4")).andExpect(status().isConflict());
		Map<String, Object> row = row(id);
		assertThat(row.get("version")).isEqualTo(3);
		assertThat(row.get("maker")).isNull();
	}

	@Test
	@DisplayName("ない種別・削除された種別：400、categoryId の欄に「種別を選んでください」。変えない")
	void category() throws Exception {
		update(SOUMU, id, body("").replace("\"categoryId\":1", "\"categoryId\":999"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("categoryId"))
				.andExpect(jsonPath("$.errors[0].message").value("種別を選んでください"));
		jdbc.update("UPDATE categories SET deleted_at = NOW() WHERE id = 3");
		update(SOUMU, id, body("").replace("\"categoryId\":1", "\"categoryId\":3"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("categoryId"))
				.andExpect(jsonPath("$.errors[0].message").value("種別を選んでください"));
		assertThat(row(id).get("category_id")).isEqualTo(1L);
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	@Test
	@DisplayName("今の種別が削除されていても、有効な種別に変えれば保存できる。種別を変えないで、削除された種別のままなら 400")
	void currentCategoryDeleted() throws Exception {
		jdbc.update("UPDATE categories SET deleted_at = NOW() WHERE id = 1");
		update(SOUMU, id, body("")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("categoryId"));
		update(SOUMU, id, body("").replace("\"categoryId\":1", "\"categoryId\":3")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("貸出中の備品を廃棄にする：400、status の欄に「貸出中の備品は廃棄にできません。先に返却を登録してください」。変えない")
	void disposeWhileLent() throws Exception {
		insertLoan(id, userId(IPPAN), null, null);
		update(SOUMU, id, disposed("2026-12-01"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value(INVALID))
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("status"))
				.andExpect(jsonPath("$.errors[0].message").value(LENT_DISPOSE));
		assertThat(row(id).get("status")).isEqualTo("MANAGED");
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	@Test
	@DisplayName("貸出中でも、不明（MISSING）にはできる。返却済み・取り消された貸出履歴だけなら、廃棄にできる")
	void missingWhileLentAndDisposeWhenNotLent() throws Exception {
		long loan = insertLoan(id, userId(IPPAN), null, null);
		update(SOUMU, id, body("").replace("MANAGED", "MISSING"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("MISSING"))
				.andExpect(jsonPath("$.data.loanStatus").value("LENT"));
		// 返却済み
		jdbc.update("UPDATE loans SET returned_on = '2026-12-05' WHERE id = ?", loan);
		update(SOUMU, id, disposed("2026-12-06").replace("\"version\":0", "\"version\":1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("DISPOSED"))
				.andExpect(jsonPath("$.data.loanStatus").value("IN_STOCK"));
		// 取り消された貸出（返却日が空でも、貸出中ではない）
		jdbc.update("UPDATE equipment SET status = 'MANAGED', disposed_on = NULL WHERE id = ?", id);
		jdbc.update("UPDATE loans SET returned_on = NULL, deleted_at = NOW() WHERE id = ?", loan);
		update(SOUMU, id, disposed("2026-12-06").replace("\"version\":0", "\"version\":2")).andExpect(status().isOk());
	}

	// ---- 日付の決まり（Validator） ----

	@Test
	@DisplayName("購入日：今日は保存でき、明日は「購入日は今日以前の日付を入力してください」")
	void purchasedOn() throws Exception {
		update(SOUMU, id, body(",\"purchasedOn\":\"" + today + "\"")).andExpect(status().isOk());
		update(SOUMU, id, body(",\"purchasedOn\":\"" + today.plusDays(1) + "\"").replace("\"version\":0", "\"version\":1"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("purchasedOn"))
				.andExpect(jsonPath("$.errors[0].message").value("購入日は今日以前の日付を入力してください"));
		assertThat(row(id).get("version")).isEqualTo(1);
	}

	@Test
	@DisplayName("保証期日：購入日と同じ日は保存でき、前の日は「保証期日は購入日以降の日付を入力してください」。購入日がなければ確かめない")
	void warrantyUntil() throws Exception {
		update(SOUMU, id, body(",\"purchasedOn\":\"2026-04-01\",\"warrantyUntil\":\"2026-04-01\"")).andExpect(status().isOk());
		update(SOUMU, id, body(",\"purchasedOn\":\"2026-04-01\",\"warrantyUntil\":\"2026-03-31\"").replace("\"version\":0", "\"version\":1"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("warrantyUntil"))
				.andExpect(jsonPath("$.errors[0].message").value("保証期日は購入日以降の日付を入力してください"));
		update(SOUMU, id, body(",\"warrantyUntil\":\"2000-01-01\"").replace("\"version\":0", "\"version\":1"))
				.andExpect(status().isOk());
	}

	@Test
	@DisplayName("廃棄にするとき、廃棄日がなければ「廃棄日を入力してください」")
	void disposedOnRequired() throws Exception {
		update(SOUMU, id, body("").replace("MANAGED", "DISPOSED"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("disposedOn"))
				.andExpect(jsonPath("$.errors[0].message").value("廃棄日を入力してください"));
		assertThat(row(id).get("status")).isEqualTo("MANAGED");
	}

	@Test
	@DisplayName("廃棄日：今日は保存でき、明日は「廃棄日は今日以前の日付を入力してください」")
	void disposedOnFuture() throws Exception {
		update(SOUMU, id, disposed(today.toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("DISPOSED"));
		assertThat(row(id).get("disposed_on").toString()).isEqualTo(today.toString());
		update(SOUMU, id, disposed(today.plusDays(1).toString()).replace("\"version\":0", "\"version\":1"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("disposedOn"))
				.andExpect(jsonPath("$.errors[0].message").value("廃棄日は今日以前の日付を入力してください"));
	}

	@Test
	@DisplayName("廃棄日：購入日と同じ日は保存でき、前の日は「廃棄日は購入日以降の日付を入力してください」。購入日がなければ確かめない")
	void disposedOnBeforePurchase() throws Exception {
		update(SOUMU, id, disposed("2025-05-01").replace("}", ",\"purchasedOn\":\"2025-05-01\"}")).andExpect(status().isOk());
		update(SOUMU, id, disposed("2025-04-30").replace("}", ",\"purchasedOn\":\"2025-05-01\"}").replace("\"version\":0", "\"version\":1"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("disposedOn"))
				.andExpect(jsonPath("$.errors[0].message").value("廃棄日は購入日以降の日付を入力してください"));
		update(SOUMU, id, disposed("1999-01-01").replace("\"version\":0", "\"version\":1")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("廃棄以外の管理状態では、送られた廃棄日を使わず、空にして保存する（廃棄日の誤りも確かめない）。廃棄から戻すと廃棄日が空になる")
	void disposedOnClearedWhenNotDisposed() throws Exception {
		update(SOUMU, id, "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":0,\"disposedOn\":\"" + today.plusDays(5) + "\"}")
				.andExpect(status().isOk());
		assertThat(row(id).get("disposed_on")).isNull();
		update(SOUMU, id, disposed("2026-12-01").replace("\"version\":0", "\"version\":1")).andExpect(status().isOk());
		assertThat(row(id).get("disposed_on").toString()).isEqualTo("2026-12-01");
		update(SOUMU, id, "{\"categoryId\":1,\"status\":\"MISSING\",\"version\":2,\"disposedOn\":\"2026-12-01\"}")
				.andExpect(status().isOk());
		assertThat(row(id).get("disposed_on")).isNull();
		assertThat(row(id).get("status")).isEqualTo("MISSING");
	}

	@Test
	@DisplayName("不明（MISSING）から管理中に戻しても、最終確認日はそのまま（確認したことにはならない）。廃棄日は空のまま")
	void backToManagedKeepsLastConfirmed() throws Exception {
		jdbc.update("UPDATE equipment SET status = 'MISSING' WHERE id = ?", id);
		update(SOUMU, id, body("")).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("MANAGED"))
				.andExpect(jsonPath("$.data.lastConfirmedOn").value("2026-11-11"))
				.andExpect(jsonPath("$.data.confirmedThisMonth").value(false));
		assertThat(row(id).get("last_confirmed_on").toString()).isEqualTo("2026-11-11");
		assertThat(row(id).get("disposed_on")).isNull();
	}

	@Test
	@DisplayName("廃棄日の誤りは1つだけ返す：購入日が今日より先で、廃棄日がそれより前の今日より先でも、廃棄日の誤りは「今日以前」の1つだけ（購入日以降の文は出ない）")
	void disposedOnOnlyOneError() throws Exception {
		update(SOUMU, id, disposed(today.plusDays(2).toString()).replace("}", ",\"purchasedOn\":\"" + today.plusDays(5) + "\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(2))
				.andExpect(jsonPath("$.errors[0].field").value("purchasedOn"))
				.andExpect(jsonPath("$.errors[1].field").value("disposedOn"))
				.andExpect(jsonPath("$.errors[1].message").value("廃棄日は今日以前の日付を入力してください"));
	}

	@Test
	@DisplayName("形式の誤り（400）は、権限の確かめより先に返る：権限がない人が上限を超えて送っても 400")
	void formatErrorBeforeAuthority() throws Exception {
		update(IPPAN, id, extra(",\"maker\":\"" + "M".repeat(51) + "\""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("maker"));
	}

	@Test
	@DisplayName("入力欄の誤り（形式）があれば、DB のチェックはしない：備品がなくても、version が違っても、400 で形式の誤りだけを返す")
	void formatErrorSkipsDbChecks() throws Exception {
		update(SOUMU, 999_999, extra(",\"maker\":\"" + "M".repeat(51) + "\""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("maker"));
		update(SOUMU, id, extra(",\"maker\":\"" + "M".repeat(51) + "\"").replace("\"version\":0", "\"version\":9"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("maker"));
	}

	// ---- 誤りの返す順番 ----

	@Test
	@DisplayName("備品がない（404）は、version 違いや種別の誤りより先に返す")
	void notFoundFirst() throws Exception {
		update(SOUMU, 999_999, body("").replace("\"categoryId\":1", "\"categoryId\":999").replace("\"version\":0", "\"version\":7"))
				.andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("version 違い（409）は、種別・貸出中の廃棄の誤り（400）より先に返す")
	void conflictBeforeFieldErrors() throws Exception {
		insertLoan(id, userId(IPPAN), null, null);
		update(SOUMU, id, disposed("2026-12-01").replace("\"categoryId\":1", "\"categoryId\":999").replace("\"version\":0", "\"version\":5"))
				.andExpect(status().isConflict());
	}

	@Test
	@DisplayName("種別と貸出中の廃棄の誤りが重なると、まとめて返す（categoryId、status の順）")
	void categoryAndStatusTogether() throws Exception {
		insertLoan(id, userId(IPPAN), null, null);
		update(SOUMU, id, disposed("2026-12-01").replace("\"categoryId\":1", "\"categoryId\":999"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[*].field").value(contains("categoryId", "status")));
	}

	@Test
	@DisplayName("DB との整合性の誤り（種別）が先。それが直ってから日付の誤り（購入日・保証期日・廃棄日の順にまとめて）を返す")
	void serviceInDtoErrorsBeforeDateErrors() throws Exception {
		String dates = ",\"purchasedOn\":\"" + today.plusDays(1) + "\",\"warrantyUntil\":\"" + today + "\"";
		update(SOUMU, id, disposed("2026-12-01").replace("\"categoryId\":1", "\"categoryId\":999").replace("}", dates + "}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[*].field").value(contains("categoryId")));
		update(SOUMU, id, disposed(today.plusDays(2).toString()).replace("}", dates + "}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[*].field").value(contains("purchasedOn", "warrantyUntil", "disposedOn")));
		assertThat(row(id).get("version")).isEqualTo(0);
	}

	// ---- 道具 ----

	ResultActions update(String email, long equipmentId, String json) throws Exception {
		return mockMvc.perform(put("/api/equipment/" + equipmentId).with(login(email)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	/** 種別 1・管理中・version 0 の本文。more は、閉じる前に足す項目（先頭にカンマ） */
	String body(String more) {
		return "{\"categoryId\":1,\"status\":\"MANAGED\",\"version\":0" + more + "}";
	}

	/** 種別 1・廃棄・version 0・廃棄日 disposedOn の本文 */
	String disposed(String disposedOn) {
		return "{\"categoryId\":1,\"status\":\"DISPOSED\",\"version\":0,\"disposedOn\":\"" + disposedOn + "\"}";
	}

	Map<String, Object> row(long equipmentId) {
		return jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", equipmentId);
	}

	long insertEquipment(String managementNo, long categoryId, String status) {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, last_confirmed_on, created_at, created_by,"
				+ " updated_at, updated_by) VALUES (?, ?, ?, '2026-11-11', '2026-01-01 09:00:00', ?, '2026-01-01 09:00:00', ?)",
				managementNo, categoryId, status, userId(IPPAN), userId(IPPAN));
		return jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = ?", Long.class, managementNo);
	}

	/** 貸出履歴を足す。returnedOn が null なら貸出中。deleted が非 null なら取り消し済み。足した貸出履歴の ID を返す */
	long insertLoan(long equipmentId, long userId, String returnedOn, String deletedAt) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, created_at, updated_at, deleted_at)"
				+ " VALUES (?, ?, '2026-12-01', ?, NOW(), NOW(), " + (deletedAt == null ? "NULL" : deletedAt) + ")",
				equipmentId, userId, returnedOn);
		return jdbc.queryForObject("SELECT MAX(id) FROM loans", Long.class);
	}
}

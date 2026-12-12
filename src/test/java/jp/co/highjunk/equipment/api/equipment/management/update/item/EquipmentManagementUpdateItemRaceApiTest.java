package jp.co.highjunk.equipment.api.equipment.management.update.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentCategoryApiTestBase;

/**
 * C-04 の、確かめ（ServiceInDto のチェック。ServiceInDtoChecker）のあとで、ほかの人が先に変えた・消していた場合
 * （詳細設計 equipment/management/C-04_備品を変える.md の4章の8・9章の No.7）のテスト。
 * 確かめを偽物にして素通りさせ、保存する UPDATE（version を条件に入れた楽観ロック）に当てる。
 */
@DisplayName("C-04 備品を変える：確かめのあとに、ほかの人が先に変えていたとき")
class EquipmentManagementUpdateItemRaceApiTest extends EquipmentCategoryApiTestBase {

	static final String CONFLICT = "ほかの人が先にこの備品を更新しました。画面を開き直して、最新の内容を確かめてください。";

	@MockitoBean
	ServiceInDtoChecker serviceInDtoChecker;

	long id;

	@BeforeEach
	void setUp() {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, version, created_at, updated_at)"
				+ " VALUES ('R001', 1, 'MANAGED', 3, NOW(), NOW())");
		id = jdbc.queryForObject("SELECT id FROM equipment WHERE management_no = 'R001'", Long.class);
	}

	@Test
	@DisplayName("version が今と違う（確かめのあとに、ほかの人が保存した）：UPDATE が 0件になり、409。変えない")
	void versionChanged() throws Exception {
		update("{\"categoryId\":3,\"status\":\"MANAGED\",\"version\":2,\"maker\":\"X\"}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.message").value(CONFLICT))
				.andExpect(jsonPath("$.errors").value(nullValue()));
		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM equipment WHERE id = ?", id);
		assertThat(row.get("version")).isEqualTo(3);
		assertThat(row.get("category_id")).isEqualTo(1L);
		assertThat(row.get("maker")).isNull();
	}

	@Test
	@DisplayName("備品が削除された（確かめのあとに、ほかの人が消した）：読み直しても備品がなく 409（同じ文）。復活させない")
	void deleted() throws Exception {
		jdbc.update("UPDATE equipment SET deleted_at = NOW() WHERE id = ?", id);
		update("{\"categoryId\":3,\"status\":\"MANAGED\",\"version\":3}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value(CONFLICT));
		assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class, id))
				.isTrue();
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, id)).isEqualTo(3);
	}

	ResultActions update(String json) throws Exception {
		return mockMvc.perform(put("/api/equipment/" + id).with(login(SOUMU)).with(CsrfTestHelper.csrfToken(mockMvc))
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}
}

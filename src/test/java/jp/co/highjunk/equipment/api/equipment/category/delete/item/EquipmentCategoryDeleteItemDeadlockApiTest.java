package jp.co.highjunk.equipment.api.equipment.category.delete.item;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import jp.co.highjunk.equipment.testsupport.EquipmentCategoryApiTestBase;

/**
 * デッドロックが、ServiceInDto のチェック（Bean Validation の ConstraintValidator の中。ValidationException に包まれて届く）で
 * 起きたときも、503 と専用の文で返ること（詳細設計 common.md 3.6）のテスト。K-04 の `@CategoryExists(forUpdate = true)` を、
 * 偽物の CategoryCriteria（DeadlockLoserDataAccessException を投げる）で動かして確かめる。
 */
@DisplayName("K-04 種別を消す：チェックの中でデッドロックが起きたとき")
class EquipmentCategoryDeleteItemDeadlockApiTest extends EquipmentCategoryApiTestBase {

	@MockitoBean
	CategoryCriteria categoryCriteria;

	@Test
	@DisplayName("チェックの中のデッドロック（包まれて届く）も、503 と専用の文。詳しい中身は返さない")
	void deadlockInsideCheck() throws Exception {
		when(categoryCriteria.findByIdForUpdate(anyLong()))
				.thenThrow(new DeadlockLoserDataAccessException("画面に出してはいけない詳しい中身", null));

		mockMvc.perform(delete("/api/categories/" + MOUSE_ID)
				.with(login(SOUMU))
				.with(CsrfTestHelper.csrfToken(mockMvc)))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.status").value(503))
				.andExpect(jsonPath("$.message").value("ただいま操作が重なっています。時間をおいて、もう一度お試しください。"))
				.andExpect(jsonPath("$.data").doesNotExist())
				.andExpect(jsonPath("$.errors").doesNotExist());
	}
}

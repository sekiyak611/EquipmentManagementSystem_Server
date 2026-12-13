package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.entity.custom.AvailableEquipmentSearchCondition;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;

/**
 * B-05 の、読まなくてよいときは読まないこと（詳細設計 equipment/mine/B-05_借りられる備品を探す.md の4章の5・6、12章の No.5）のテスト。
 * 結果だけを見ても、読んだかどうかは分からない（読んでも空になる）ので、本物の Criteria の一部を、呼ばれた回数が分かる
 * 「見張り役つきの本物」（@MockitoSpyBean）に替えて確かめる。
 */
@DisplayName("B-05 借りられる備品を探す：読まなくてよいときは読まない")
class EquipmentMineSearchAvailableItemSkipReadApiTest extends EquipmentMineApiTestBase {

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	@MockitoSpyBean
	CategoryCriteria categoryCriteria;

	@Test
	@DisplayName("最後のページより後ろ：数だけ読み、備品も種別も読まない。page が int の最大でも同じ")
	void beyondLastPage() throws Exception {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at)"
				+ " VALUES ('ZS001', 1, 'MANAGED', NOW(), NOW())");

		for (int page : new int[] { 2, Integer.MAX_VALUE }) {
			// 自分の備品だけに絞る（データベースに、ほかの備品が残っていても、この結果が変わらないように）
			mockMvc.perform(get("/api/me/available-equipment").param("keyword", "zs001")
					.param("page", String.valueOf(page)).with(login(IPPAN)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.items.length()").value(0))
					.andExpect(jsonPath("$.data.totalCount").value(1));
		}

		verify(equipmentCriteria, never()).listAvailableBySearch(any(AvailableEquipmentSearchCondition.class));
		verify(categoryCriteria, never()).listByIdsIncludingDeleted(any());
	}

	@Test
	@DisplayName("借りられる備品が0件：備品も種別も読まない")
	void noEquipment() throws Exception {
		mockMvc.perform(get("/api/me/available-equipment").param("keyword", "この言葉の備品はない").with(login(IPPAN)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalCount").value(0));

		verify(equipmentCriteria, never()).listAvailableBySearch(any(AvailableEquipmentSearchCondition.class));
		verify(categoryCriteria, never()).listByIdsIncludingDeleted(any());
	}

	@Test
	@DisplayName("このページに備品がある：備品を読み、種別の名前は1回でまとめて読む")
	void readsOnceWhenPageHasEquipment() throws Exception {
		jdbc.update("INSERT INTO equipment (management_no, category_id, status, created_at, updated_at)"
				+ " VALUES ('ZS010', 1, 'MANAGED', NOW(), NOW()), ('ZS011', 1, 'MANAGED', NOW(), NOW()),"
				+ " ('ZS012', 2, 'MANAGED', NOW(), NOW())");

		mockMvc.perform(get("/api/me/available-equipment").param("keyword", "zs01").with(login(IPPAN)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items.length()").value(3));

		verify(equipmentCriteria).listAvailableBySearch(any(AvailableEquipmentSearchCondition.class));
		verify(categoryCriteria).listByIdsIncludingDeleted(any());
	}
}

package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerServiceInDto;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * C-08 の、途中で失敗したときの動き（詳細設計 equipment/management/C-08_総務の返却登録.md の7章の更新した件数の見方、8章）のテスト。
 * 本物の Criteria クラスの一部を、決まった失敗をさせる「見張り役つきの本物」（@MockitoSpyBean）に替えて動かす。
 * 「貸出履歴を書き換えたあとに失敗したら、書き換えも元に戻る」ことを確かめるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * 設計 9章 No.9（デッドロック：503）・No.10（サーバーの不具合：500）の、HTTP の状態コードと文は、共通の GlobalExceptionHandlerApiTest・
 * DeadlockTranslationTest が確かめる（C-08 の Controller・Service に、個別の扱いはない）。ここでは、サービスが例外を投げて、全部が元に戻ることを確かめる。
 */
@DisplayName("C-08 総務の返却登録：途中で失敗したとき")
class EquipmentManagementUpdateItemForManagerFailureTest extends EquipmentMineLockTestBase {

	@Autowired
	EquipmentManagementUpdateItemForManagerService returnService;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	@Override
	protected String prefix() {
		return "C8FAIL";
	}

	@Test
	@DisplayName("貸出履歴の返却の書き換えで失敗した：その例外が出る。貸出履歴も備品も、何も変わらない")
	void rollsBackWhenLoanUpdateFails() {
		long loanId = newLoan(prefix() + "1");
		long equipmentId = equipmentIdOf(loanId);
		doThrow(new IllegalStateException("貸出履歴の更新の失敗")).when(loanCriteria).markReturned(anyLong(),
				any(LocalDate.class), any(), anyInt(), any(), any(LocalDateTime.class));

		assertThatThrownBy(() -> returnIt(equipmentId)).isInstanceOf(IllegalStateException.class)
				.hasMessage("貸出履歴の更新の失敗");

		assertNothingChanged(loanId, equipmentId);
	}

	@Test
	@DisplayName("貸出履歴の返却の書き換えが0件だった（行を押さえているので、起きないはず）：IllegalStateException（500）。何も変わらない")
	void failsWhenLoanNothingUpdated() {
		long loanId = newLoan(prefix() + "2");
		long equipmentId = equipmentIdOf(loanId);
		doReturn(0).when(loanCriteria).markReturned(anyLong(), any(LocalDate.class), any(), anyInt(), any(),
				any(LocalDateTime.class));

		assertThatThrownBy(() -> returnIt(equipmentId)).isInstanceOf(IllegalStateException.class);

		assertNothingChanged(loanId, equipmentId);
	}

	@Test
	@DisplayName("貸出履歴を書き換えたあと、備品の更新で失敗した：書き換えた貸出履歴も元に戻る（1つのまとまり）")
	void rollsBackWhenEquipmentUpdateFails() {
		long loanId = newLoan(prefix() + "3");
		long equipmentId = equipmentIdOf(loanId);
		doThrow(new IllegalStateException("備品の更新の失敗")).when(equipmentCriteria).markConfirmed(anyLong(),
				any(LocalDate.class), anyInt(), any(), any(LocalDateTime.class));

		assertThatThrownBy(() -> returnIt(equipmentId)).isInstanceOf(IllegalStateException.class)
				.hasMessage("備品の更新の失敗");

		assertNothingChanged(loanId, equipmentId);
	}

	@Test
	@DisplayName("備品の最終確認日の更新が0件だった（起きないはず）：IllegalStateException（500）。書き換えた貸出履歴も元に戻る")
	void rollsBackWhenEquipmentNothingUpdated() {
		long loanId = newLoan(prefix() + "4");
		long equipmentId = equipmentIdOf(loanId);
		doReturn(0).when(equipmentCriteria).markConfirmed(anyLong(), any(LocalDate.class), anyInt(), any(),
				any(LocalDateTime.class));

		assertThatThrownBy(() -> returnIt(equipmentId)).isInstanceOf(IllegalStateException.class);

		assertNothingChanged(loanId, equipmentId);
	}

	private void returnIt(long equipmentId) {
		long soumu = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class,
				EquipmentMineApiTestBase.SOUMU);
		returnService.returnItem(new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId,
				LocalDate.now(clock), "メモ", soumu));
	}

	/** 貸出履歴は貸出中のまま（返却日・メモが空、version 0）で、備品の version・最終確認日は、入れたときのまま */
	private void assertNothingChanged(long loanId, long equipmentId) {
		Map<String, Object> loan = jdbc.queryForMap("SELECT returned_on, memo, version, updated_by FROM loans WHERE id = ?",
				loanId);
		assertThat(loan.get("returned_on")).isNull();
		assertThat(loan.get("memo")).isNull();
		assertThat(((Number) loan.get("version")).intValue()).isEqualTo(0);
		assertThat(loan.get("updated_by")).isNull();
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
				.isEqualTo(0);
		assertThat(jdbc.queryForObject("SELECT last_confirmed_on FROM equipment WHERE id = ?", Object.class, equipmentId))
				.isNull();
	}
}

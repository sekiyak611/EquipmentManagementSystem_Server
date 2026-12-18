package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerServiceInDto;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * C-07 の、途中で失敗したときの動き（詳細設計 equipment/management/C-07_総務の貸出登録.md の7章の No.6-2・7、8章、9章の No.6）のテスト。
 * 本物の Criteria クラスの一部を、決まった失敗をさせる「見張り役つきの本物」（@MockitoSpyBean）に替えて動かす。
 * 「貸出履歴を足したあとに失敗したら、足した行も元に戻る」ことを確かめるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * 備品の行は FOR UPDATE で押さえたあとなので、重複禁止に当たる（最後の守り）のは、ふつうは起きない。ここで、起きたときの動きを確かめる
 * （貸出中の読みだけを「空」に替えて、本物のデータベースに重複禁止の誤りを出させる）。
 * 設計 9章 No.10（デッドロック：503）・No.11（サーバーの不具合：500）の、HTTP の状態コードと文は、共通の GlobalExceptionHandlerApiTest・
 * DeadlockTranslationTest が確かめる（C-07 の Controller・Service に、個別の扱いはない）。ここでは、サービスが例外を投げて、全部が元に戻ることを確かめる。
 */
@DisplayName("C-07 総務の貸出登録：途中で失敗したとき")
class EquipmentManagementEntryItemForManagerFailureTest extends EquipmentMineLockTestBase {

	@Autowired
	EquipmentManagementEntryItemForManagerService registerService;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	@Override
	protected String prefix() {
		return "C7FAIL";
	}

	@Test
	@DisplayName("貸出履歴を足すとき、本物のデータベースが重複禁止（uk_loans_active_equipment_id）の誤りを出した：409（この備品はすでに貸し出されています）。備品は変わらず、貸出履歴は、もとの1つのまま")
	void duplicateKeyBecomesConflict() {
		// すでに貸し出されている備品。貸出中の読みだけを「空」に替えて、確かめの先に進ませ、足すところで本物の重複禁止に当たらせる
		long loanId = newLoan(prefix() + "1");
		long equipmentId = equipmentIdOf(loanId);
		doReturn(List.of()).when(loanCriteria).listLentByEquipmentId(anyLong());

		assertThatThrownBy(() -> register(equipmentId)).isInstanceOf(ConflictException.class)
				.hasMessage("この備品はすでに貸し出されています");

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ?", Long.class, equipmentId))
				.isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT id FROM loans WHERE equipment_id = ?", Long.class, equipmentId))
				.isEqualTo(loanId);
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
				.isEqualTo(0);
		assertThat(jdbc.queryForObject("SELECT last_confirmed_on FROM equipment WHERE id = ?", Object.class, equipmentId))
				.isNull();
	}

	@Test
	@DisplayName("貸出履歴を足すとき、別の重複禁止に当たった：409 にせず、DuplicateKeyException のまま通す（500 になる）。何も変わらない")
	void otherDuplicateKeyIsRethrown() {
		long equipmentId = newEquipment(prefix() + "2");
		doThrow(new DuplicateKeyException("Duplicate entry 'x' for key 'loans.uk_something_else'"))
				.when(loanCriteria).insert(any(Loan.class));

		assertThatThrownBy(() -> register(equipmentId)).isInstanceOf(DuplicateKeyException.class);

		assertNothingChanged(equipmentId);
	}

	@Test
	@DisplayName("貸出履歴を足したあと、備品の更新で失敗した：足した貸出履歴も元に戻る（1つのまとまり）")
	void rollsBackWhenEquipmentUpdateFails() {
		long equipmentId = newEquipment(prefix() + "3");
		doThrow(new IllegalStateException("備品の更新の失敗")).when(equipmentCriteria).markConfirmed(anyLong(),
				any(LocalDate.class), anyInt(), any(), any(LocalDateTime.class));

		assertThatThrownBy(() -> register(equipmentId)).isInstanceOf(IllegalStateException.class)
				.hasMessage("備品の更新の失敗");

		assertNothingChanged(equipmentId);
	}

	@Test
	@DisplayName("備品の最終確認日の更新が0件だった（起きないはず）：IllegalStateException（500）。足した貸出履歴も元に戻る")
	void rollsBackWhenNothingUpdated() {
		long equipmentId = newEquipment(prefix() + "4");
		doReturn(0).when(equipmentCriteria).markConfirmed(anyLong(), any(LocalDate.class), anyInt(), any(),
				any(LocalDateTime.class));

		assertThatThrownBy(() -> register(equipmentId)).isInstanceOf(IllegalStateException.class);

		assertNothingChanged(equipmentId);
	}

	private void register(long equipmentId) {
		long soumu = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class,
				EquipmentMineApiTestBase.SOUMU);
		registerService.entry(new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippanId(),
				LocalDate.now(clock), null, soumu));
	}

	/** 貸出履歴は1つもなく、備品の version・最終確認日は、入れたときのまま */
	private void assertNothingChanged(long equipmentId) {
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE equipment_id = ?", Long.class, equipmentId))
				.isEqualTo(0);
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId))
				.isEqualTo(0);
		assertThat(jdbc.queryForObject("SELECT last_confirmed_on FROM equipment WHERE id = ?", Object.class, equipmentId))
				.isNull();
	}
}

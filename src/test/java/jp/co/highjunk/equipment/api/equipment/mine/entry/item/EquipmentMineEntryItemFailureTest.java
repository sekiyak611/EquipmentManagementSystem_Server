package jp.co.highjunk.equipment.api.equipment.mine.entry.item;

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

import jp.co.highjunk.equipment.api.equipment.mine.entry.item.service.EquipmentMineEntryItemService;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.service.EquipmentMineEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.equipment.MyLoanList;
import jp.co.highjunk.equipment.common.equipment.MyLoanListAssembler;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * B-02 の、途中で失敗したときの動き（詳細設計 equipment/mine/B-02_備品を借りる.md の4章の8・11、9章の No.5・7、12章の No.5）のテスト。
 * 本物の Criteria クラスの一部を、決まった失敗をさせる「見張り役つきの本物」（@MockitoSpyBean）に替えて動かす。
 * 「貸出履歴を足したあとに失敗したら、足した行も元に戻る」ことを確かめるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * 備品の行は FOR UPDATE で押さえたあとなので、重複禁止に当たる（最後の守り）のは、ふつうは起きない。ここで、起きたときの動きを確かめる。
 */
@DisplayName("B-02 備品を借りる：途中で失敗したとき")
class EquipmentMineEntryItemFailureTest extends EquipmentMineLockTestBase {

	@Autowired
	EquipmentMineEntryItemService borrowService;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	@MockitoSpyBean
	EquipmentCriteria equipmentCriteria;

	@MockitoSpyBean
	MyLoanListAssembler myLoanListAssembler;

	@Override
	protected String prefix() {
		return "EFAIL";
	}

	@Test
	@DisplayName("貸出履歴を足すとき、重複禁止（uk_loans_active_equipment_id）に当たった：409（この備品はすでに貸し出されています）。貸出履歴も備品も、何も変わらない")
	void duplicateKeyBecomesConflict() {
		long equipmentId = newEquipment(prefix() + "1");
		doThrow(new DuplicateKeyException("Duplicate entry '1' for key 'loans.uk_loans_active_equipment_id'"))
				.when(loanCriteria).insert(any(Loan.class));

		assertThatThrownBy(() -> borrowService.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, ippanId())))
				.isInstanceOf(ConflictException.class).hasMessage("この備品はすでに貸し出されています");

		assertNothingChanged(equipmentId);
	}

	@Test
	@DisplayName("貸出履歴を足すとき、別の重複禁止に当たった：409 にせず、DuplicateKeyException のまま通す（500 になる）。何も変わらない")
	void otherDuplicateKeyIsRethrown() {
		long equipmentId = newEquipment(prefix() + "2");
		doThrow(new DuplicateKeyException("Duplicate entry 'x' for key 'loans.uk_something_else'"))
				.when(loanCriteria).insert(any(Loan.class));

		assertThatThrownBy(() -> borrowService.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, ippanId())))
				.isInstanceOf(DuplicateKeyException.class);

		assertNothingChanged(equipmentId);
	}

	@Test
	@DisplayName("貸出履歴を足したあと、備品の更新で失敗した：足した貸出履歴も元に戻る（1つのまとまり）")
	void rollsBackWhenEquipmentUpdateFails() {
		long equipmentId = newEquipment(prefix() + "3");
		doThrow(new IllegalStateException("備品の更新の失敗")).when(equipmentCriteria).markConfirmed(anyLong(),
				any(LocalDate.class), anyInt(), any(), any(LocalDateTime.class));

		assertThatThrownBy(() -> borrowService.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, ippanId())))
				.isInstanceOf(IllegalStateException.class).hasMessage("備品の更新の失敗");

		assertNothingChanged(equipmentId);
	}

	@Test
	@DisplayName("作った貸出履歴が、最新の一覧に見つからない（起きないはず）：IllegalStateException（500）。足した貸出履歴も、備品の更新も、元に戻る")
	void rollsBackWhenLoanIsNotInList() {
		long equipmentId = newEquipment(prefix() + "4");
		doReturn(new MyLoanList(0, null, false, List.of())).when(myLoanListAssembler).assemble(anyLong());

		assertThatThrownBy(() -> borrowService.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, ippanId())))
				.isInstanceOf(IllegalStateException.class);

		assertNothingChanged(equipmentId);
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

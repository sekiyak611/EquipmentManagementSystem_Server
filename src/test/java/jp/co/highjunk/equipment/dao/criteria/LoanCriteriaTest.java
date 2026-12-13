package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * LoanCriteria（loans の DB の読み書き）のテスト（詳細設計 criteria.md 4.5・6章 No.2〜4）。
 * 「貸出中」＝返却日が空で、取り消されていない行（データ設計 5.7）。
 */
@DisplayName("LoanCriteria")
class LoanCriteriaTest extends CriteriaTestBase {

	private static final LocalDateTime LATER = NOW.plusMinutes(5);

	private static final LocalDate RETURNED_ON = LocalDate.of(2026, 12, 5);

	@Autowired
	LoanCriteria loanCriteria;

	long borrower;

	/** 借りている人・借りていない人・貸出なしの備品などを用意する */
	void prepare() {
		borrower = user("借りる人", "borrower@example.com", null);
	}

	@Test
	@DisplayName("findById・findByIdForUpdate・existsById：取り消されていない貸出履歴だけを見つける。取り消し済み・ないIDは null・false")
	void findAndExists() {
		prepare();
		long active = loan(equipment("LC001", CATEGORY_PC, null), borrower, null, null);
		long cancelled = loan(equipment("LC002", CATEGORY_PC, null), borrower, null, NOW);

		assertThat(loanCriteria.findById(active).getId()).isEqualTo(active);
		assertThat(loanCriteria.findByIdForUpdate(active).getId()).isEqualTo(active);
		assertThat(loanCriteria.existsById(active)).isTrue();

		assertThat(loanCriteria.findById(cancelled)).isNull();
		assertThat(loanCriteria.findByIdForUpdate(cancelled)).isNull();
		assertThat(loanCriteria.existsById(cancelled)).isFalse();
		assertThat(loanCriteria.findById(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("countLentByEquipmentId・listLentByEquipmentId：貸出中だけ。返却済み・取り消し済みは数えず、出さない")
	void lentByEquipmentId() {
		prepare();
		long lentEquipment = equipment("LC010", CATEGORY_PC, null);
		long lent = loan(lentEquipment, borrower, null, null);
		loan(lentEquipment, borrower, RETURNED_ON, null);
		loan(lentEquipment, borrower, null, NOW);
		long returnedOnly = equipment("LC011", CATEGORY_PC, null);
		loan(returnedOnly, borrower, RETURNED_ON, null);

		assertThat(loanCriteria.countLentByEquipmentId(lentEquipment)).isEqualTo(1);
		assertThat(loanCriteria.listLentByEquipmentId(lentEquipment)).extracting(Loan::getId).containsExactly(lent);
		assertThat(loanCriteria.countLentByEquipmentId(returnedOnly)).isEqualTo(0);
		assertThat(loanCriteria.listLentByEquipmentId(returnedOnly)).isEmpty();
	}

	@Test
	@DisplayName("listLent：貸出中の全部。返却済み・取り消し済みは出ない")
	void listLent() {
		prepare();
		long lent = loan(equipment("LC020", CATEGORY_PC, null), borrower, null, null);
		long returned = loan(equipment("LC021", CATEGORY_PC, null), borrower, RETURNED_ON, null);
		long cancelled = loan(equipment("LC022", CATEGORY_PC, null), borrower, null, NOW);

		assertThat(loanCriteria.listLent()).extracting(Loan::getId).contains(lent).doesNotContain(returned, cancelled);
	}

	@Test
	@DisplayName("listLentByEquipmentIds：送った備品の貸出中だけ。返却済み・取り消し済みは出ない。空なら SQL を出さず空（criteria.md 6章 No.3）")
	void listLentByEquipmentIds() {
		prepare();
		long e1 = equipment("LC030", CATEGORY_PC, null);
		long e2 = equipment("LC031", CATEGORY_PC, null);
		long e3 = equipment("LC032", CATEGORY_PC, null);
		long e4 = equipment("LC033", CATEGORY_PC, null);
		long l1 = loan(e1, borrower, null, null);
		loan(e2, borrower, RETURNED_ON, null);
		loan(e3, borrower, null, null);
		loan(e4, borrower, null, NOW);

		assertThat(loanCriteria.listLentByEquipmentIds(List.of(e1, e2, e4))).extracting(Loan::getId).containsExactly(l1);
		assertThat(loanCriteria.listLentByEquipmentIds(List.of())).isEmpty();
	}

	@Test
	@DisplayName("listLentByUserId・listLentByUserIds：その人の貸出中だけ。返却済み・取り消し済みは出ない。空なら空")
	void lentByUser() {
		prepare();
		long other = user("別の人", "other@example.com", null);
		long mine = loan(equipment("LC040", CATEGORY_PC, null), borrower, null, null);
		loan(equipment("LC041", CATEGORY_PC, null), borrower, RETURNED_ON, null);
		loan(equipment("LC042", CATEGORY_PC, null), borrower, null, NOW);
		long theirs = loan(equipment("LC043", CATEGORY_PC, null), other, null, null);

		assertThat(loanCriteria.listLentByUserId(borrower)).extracting(Loan::getId).containsExactly(mine);
		assertThat(loanCriteria.listLentByUserIds(List.of(borrower, other))).extracting(Loan::getId)
				.containsExactlyInAnyOrder(mine, theirs);
		assertThat(loanCriteria.listLentByUserIds(List.of())).isEmpty();
	}

	@Test
	@DisplayName("listLatestByEquipmentId：貸出日の新しい順（同じなら ID の新しい順）に、limit 件まで。取り消し済みは出ない")
	void listLatestByEquipmentId() {
		prepare();
		long equipment = equipment("LC050", CATEGORY_PC, null);
		long oldest = loan(equipment, borrower, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2), null);
		long middle = loan(equipment, borrower, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 11), null);
		loan(equipment, borrower, LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 21), NOW);
		long latest = loan(equipment, borrower, LocalDate.of(2026, 12, 1), null, null);

		assertThat(loanCriteria.listLatestByEquipmentId(equipment, 10)).extracting(Loan::getId)
				.containsExactly(latest, middle, oldest);
		assertThat(loanCriteria.listLatestByEquipmentId(equipment, 2)).extracting(Loan::getId)
				.containsExactly(latest, middle);
	}

	@Test
	@DisplayName("markReturned：返却日・メモ・version・更新者を書き換えて 1 を返す。memo が null ならメモは変えない。取り消し済み・ないIDは 0")
	void markReturned() {
		prepare();
		long id = loan(equipment("LC060", CATEGORY_PC, null), borrower, null, null);
		jdbc.update("UPDATE loans SET memo = '元のメモ' WHERE id = ?", id);
		long cancelled = loan(equipment("LC061", CATEGORY_PC, null), borrower, null, NOW);

		assertThat(loanCriteria.markReturned(id, RETURNED_ON, null, 1, 1L, LATER)).isEqualTo(1);

		Loan saved = loanCriteria.findById(id);
		assertThat(saved.getReturnedOn()).isEqualTo(RETURNED_ON);
		assertThat(saved.getMemo()).isEqualTo("元のメモ");
		assertThat(saved.getVersion()).isEqualTo(1);
		assertThat(saved.getUpdatedBy()).isEqualTo(1L);
		assertThat(loanCriteria.markReturned(cancelled, RETURNED_ON, null, 1, 1L, LATER)).isEqualTo(0);
		assertThat(loanCriteria.markReturned(999_999_999L, RETURNED_ON, null, 1, 1L, LATER)).isEqualTo(0);
	}

	@Test
	@DisplayName("markReturned：メモを渡すと書き換える。返すと、その備品の貸出中が 0 件になり、また借りられる")
	void markReturnedWithMemo() {
		prepare();
		long equipment = equipment("LC070", CATEGORY_PC, null);
		long id = loan(equipment, borrower, null, null);

		assertThat(loanCriteria.markReturned(id, RETURNED_ON, "返しました", 1, 1L, LATER)).isEqualTo(1);

		assertThat(loanCriteria.findById(id).getMemo()).isEqualTo("返しました");
		assertThat(loanCriteria.countLentByEquipmentId(equipment)).isEqualTo(0);
		assertThat(loan(equipment, borrower, null, null)).isPositive();
	}

	@Test
	@DisplayName("insert：1 を返し、作った id が row に入る。version は初期値 0、active_equipment_id は自動で備品の ID になる。貸出中の備品にもう1行足すと、DuplicateKeyException（uk_loans_active_equipment_id）がそのまま通る")
	void insert() {
		prepare();
		long equipment = equipment("LC080", CATEGORY_PC, null);
		Loan row = newLoan(equipment, LocalDate.of(2026, 12, 20));

		assertThat(loanCriteria.insert(row)).isEqualTo(1);
		assertThat(row.getId()).isNotNull();
		Loan saved = loanCriteria.findById(row.getId());
		assertThat(saved.getEquipmentId()).isEqualTo(equipment);
		assertThat(saved.getUserId()).isEqualTo(borrower);
		assertThat(saved.getLentOn()).isEqualTo(LocalDate.of(2026, 12, 7));
		assertThat(saved.getDueOn()).isEqualTo(LocalDate.of(2026, 12, 20));
		assertThat(saved.getReturnedOn()).isNull();
		assertThat(saved.getMemo()).isNull();
		assertThat(saved.getVersion()).isEqualTo(0);
		assertThat(saved.getActiveEquipmentId()).isEqualTo(equipment);
		assertThat(saved.getCreatedBy()).isEqualTo(borrower);
		assertThat(saved.getUpdatedBy()).isEqualTo(borrower);
		assertThat(loanCriteria.countLentByEquipmentId(equipment)).isEqualTo(1);

		assertThatThrownBy(() -> loanCriteria.insert(newLoan(equipment, null))).isInstanceOf(DuplicateKeyException.class)
				.hasMessageContaining("uk_loans_active_equipment_id");
	}

	@Test
	@DisplayName("insert：返却済み・取り消し済みの貸出履歴がある備品には、また足せる。返却予定日がなくてもよい")
	void insertAfterReturnedOrCancelled() {
		prepare();
		long returned = equipment("LC081", CATEGORY_PC, null);
		loan(returned, borrower, RETURNED_ON, null);
		assertThat(loanCriteria.insert(newLoan(returned, null))).isEqualTo(1);
		assertThat(loanCriteria.findById(loanCriteria.listLentByEquipmentId(returned).get(0).getId()).getDueOn())
				.isNull();

		long cancelled = equipment("LC082", CATEGORY_PC, null);
		loan(cancelled, borrower, null, NOW);
		assertThat(loanCriteria.insert(newLoan(cancelled, null))).isEqualTo(1);
		assertThat(loanCriteria.countLentByEquipmentId(cancelled)).isEqualTo(1);
	}

	private Loan newLoan(long equipmentId, LocalDate dueOn) {
		Loan row = new Loan();
		row.setEquipmentId(equipmentId);
		row.setUserId(borrower);
		row.setLentOn(LocalDate.of(2026, 12, 7));
		row.setDueOn(dueOn);
		row.setCreatedAt(NOW);
		row.setCreatedBy(borrower);
		row.setUpdatedAt(NOW);
		row.setUpdatedBy(borrower);
		return row;
	}
}

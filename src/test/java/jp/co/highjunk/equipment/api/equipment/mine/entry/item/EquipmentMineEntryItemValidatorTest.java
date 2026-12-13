package jp.co.highjunk.equipment.api.equipment.mine.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jp.co.highjunk.equipment.api.equipment.mine.entry.item.validator.EquipmentMineEntryItemValidator;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.validator.EquipmentMineEntryItemValidatorDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.dao.entity.Equipment;

/**
 * B-02 の業務チェック（詳細設計 equipment/mine/B-02_備品を借りる.md の4章の7・9章）の単体テスト。
 * データベースは使わない（Validator は、渡された値を見て、読むだけ）。
 */
@DisplayName("B-02 の業務チェック（EquipmentMineEntryItemValidator）")
class EquipmentMineEntryItemValidatorTest {

	static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

	final EquipmentMineEntryItemValidator validator = new EquipmentMineEntryItemValidator();

	@Test
	@DisplayName("管理中で、貸出中でなく、返却予定日がない・今日以降：何も投げない（返却予定日が今日の日は境界で、通る）")
	void passes() {
		assertThatCode(() -> validator.validate(dto(equipment("MANAGED"), false, null))).doesNotThrowAnyException();
		assertThatCode(() -> validator.validate(dto(equipment("MANAGED"), false, TODAY))).doesNotThrowAnyException();
		assertThatCode(() -> validator.validate(dto(equipment("MANAGED"), false, TODAY.plusDays(30))))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("備品がない（null）・管理中でない（廃棄・不明）：BusinessRuleException（この備品は借りられません）")
	void notBorrowable() {
		for (EquipmentMineEntryItemValidatorDto dto : new EquipmentMineEntryItemValidatorDto[] {
				dto(null, false, null), dto(equipment("DISPOSED"), false, null), dto(equipment("MISSING"), false, null) }) {
			assertThatThrownBy(() -> validator.validate(dto)).isInstanceOf(BusinessRuleException.class)
					.hasMessage("この備品は借りられません。総務へお問い合わせください。");
		}
	}

	@Test
	@DisplayName("貸出中：ConflictException（この備品はすでに貸し出されています）")
	void alreadyLent() {
		assertThatThrownBy(() -> validator.validate(dto(equipment("MANAGED"), true, null)))
				.isInstanceOf(ConflictException.class).hasMessage("この備品はすでに貸し出されています");
	}

	@Test
	@DisplayName("返却予定日が今日より前（昨日が境界）：FieldErrorException。入力欄は dueOn、文は画面設計のとおり")
	void dueOnBeforeToday() {
		assertThatThrownBy(() -> validator.validate(dto(equipment("MANAGED"), false, TODAY.minusDays(1))))
				.isInstanceOfSatisfying(FieldErrorException.class, e -> {
					assertThat(e.getErrors()).hasSize(1);
					assertThat(e.getErrors().get(0).field()).isEqualTo("dueOn");
					assertThat(e.getErrors().get(0).message()).isEqualTo("返却予定日は今日以降の日付を入力してください");
				});
	}

	@Test
	@DisplayName("守れないものが2つ以上：管理中でない → 貸出中 → 返却予定日の順に、先のもの1つ")
	void order() {
		LocalDate past = TODAY.minusDays(1);
		assertThatThrownBy(() -> validator.validate(dto(equipment("DISPOSED"), true, past)))
				.isInstanceOf(BusinessRuleException.class);
		assertThatThrownBy(() -> validator.validate(dto(null, true, past))).isInstanceOf(BusinessRuleException.class);
		assertThatThrownBy(() -> validator.validate(dto(equipment("MANAGED"), true, past)))
				.isInstanceOf(ConflictException.class);
	}

	static Equipment equipment(String status) {
		Equipment equipment = new Equipment();
		equipment.setId(1L);
		equipment.setStatus(status);
		return equipment;
	}

	static EquipmentMineEntryItemValidatorDto dto(Equipment equipment, boolean lent, LocalDate dueOn) {
		return new EquipmentMineEntryItemValidatorDto(equipment, lent, dueOn, TODAY);
	}
}

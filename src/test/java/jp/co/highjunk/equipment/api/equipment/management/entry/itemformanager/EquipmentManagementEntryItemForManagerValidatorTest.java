package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.validator.EquipmentManagementEntryItemForManagerValidator;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.validator.EquipmentManagementEntryItemForManagerValidatorDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.dao.entity.Equipment;

/**
 * C-07 の業務チェック（詳細設計 equipment/management/C-07_総務の貸出登録.md の4章の7・6章・9章）の単体テスト。
 * データベースは使わない（Validator は、渡された値を見て、読むだけ）。文は、本物の errormessage.properties から読む（E00025・E00096 を含む）。
 */
@DisplayName("C-07 の業務チェック（EquipmentManagementEntryItemForManagerValidator）")
class EquipmentManagementEntryItemForManagerValidatorTest {

	static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

	final EquipmentManagementEntryItemForManagerValidator validator = new EquipmentManagementEntryItemForManagerValidator(
			errorMessages());

	static ErrorMessages errorMessages() {
		ResourceBundleMessageSource source = new ResourceBundleMessageSource();
		source.setBasename("errormessage");
		source.setDefaultEncoding("UTF-8");
		return new ErrorMessages(source);
	}

	@Test
	@DisplayName("管理中で、貸出中でなく、借用者がいて、日付が正しい：何も投げない（貸出日が今日・前回の返却日と同じ日・返却予定日が貸出日と同じ日は、境界で通る）")
	void passes() {
		assertThatCode(() -> validator.validateError(dto(equipment("MANAGED"), false, null, true, TODAY, null)))
				.doesNotThrowAnyException();
		assertThatCode(() -> validator.validateError(dto(equipment("MANAGED"), false, null, true, TODAY.minusYears(3), null)))
				.doesNotThrowAnyException();
		LocalDate previous = TODAY.minusDays(5);
		assertThatCode(() -> validator.validateError(dto(equipment("MANAGED"), false, previous, true, previous, previous)))
				.doesNotThrowAnyException();
		assertThatCode(() -> validator
				.validateError(dto(equipment("MANAGED"), false, previous, true, TODAY, TODAY.plusDays(30))))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("備品がない（null）・管理中でない（廃棄・不明）：BusinessRuleException（管理中でない備品は貸し出せません。）")
	void notManaged() {
		for (EquipmentManagementEntryItemForManagerValidatorDto dto : new EquipmentManagementEntryItemForManagerValidatorDto[] {
				dto(null, false, null, true, TODAY, null), dto(equipment("DISPOSED"), false, null, true, TODAY, null),
				dto(equipment("MISSING"), false, null, true, TODAY, null) }) {
			assertThatThrownBy(() -> validator.validateError(dto)).isInstanceOf(BusinessRuleException.class)
					.hasMessage("E00096");
		}
		assertThat(errorMessages().get("E00096")).isEqualTo("管理中でない備品は貸し出せません。");
	}

	@Test
	@DisplayName("貸出中：ConflictException（この備品はすでに貸し出されています）")
	void alreadyLent() {
		assertThatThrownBy(() -> validator.validateError(dto(equipment("MANAGED"), true, null, true, TODAY, null)))
				.isInstanceOf(ConflictException.class).hasMessage("この備品はすでに貸し出されています");
	}

	@Test
	@DisplayName("借用者がいない：FieldErrorException。入力欄は userId、文は「借用者を選んでください」")
	void borrowerMissing() {
		assertThat(errorsOf(dto(equipment("MANAGED"), false, null, false, TODAY, null))).containsExactly(
				ErrorItem.ofField("userId", "借用者を選んでください"));
	}

	@Test
	@DisplayName("貸出日が今日より後（明日が境界）：入力欄 lentOn の「貸出日は今日以前の日付を入力してください」")
	void lentOnFuture() {
		assertThat(errorsOf(dto(equipment("MANAGED"), false, null, true, TODAY.plusDays(1), null))).containsExactly(
				ErrorItem.ofField("lentOn", "貸出日は今日以前の日付を入力してください"));
		assertThat(errorsOf(dto(equipment("MANAGED"), false, null, true, TODAY.plusDays(365), null))).hasSize(1);
	}

	@Test
	@DisplayName("貸出日が前回の返却日より前（前日が境界）：入力欄 lentOn の「貸出日は、前回の返却日（2026/12/01）以降にしてください」。月と日は2けた")
	void lentOnBeforePreviousReturn() {
		LocalDate previous = LocalDate.of(2026, 12, 1);
		assertThat(errorsOf(dto(equipment("MANAGED"), false, previous, true, previous.minusDays(1), null)))
				.containsExactly(ErrorItem.ofField("lentOn", "貸出日は、前回の返却日（2026/12/01）以降にしてください"));
		LocalDate october = LocalDate.of(2026, 10, 5);
		assertThat(errorsOf(dto(equipment("MANAGED"), false, october, true, october.minusDays(1), null)))
				.containsExactly(ErrorItem.ofField("lentOn", "貸出日は、前回の返却日（2026/10/05）以降にしてください"));
	}

	@Test
	@DisplayName("貸出日の誤りは1つだけ：今日より後なら、前回の返却日の文は出さない")
	void lentOnOneErrorOnly() {
		LocalDate previous = TODAY.plusDays(10);
		List<ErrorItem> errors = errorsOf(dto(equipment("MANAGED"), false, previous, true, TODAY.plusDays(1), null));
		assertThat(errors).containsExactly(ErrorItem.ofField("lentOn", "貸出日は今日以前の日付を入力してください"));
	}

	@Test
	@DisplayName("返却予定日が貸出日より前（前日が境界）：入力欄 dueOn の「返却予定日は貸出日以降の日付を入力してください」。返却予定日がなければ確かめない")
	void dueOnBeforeLentOn() {
		LocalDate lentOn = TODAY.minusDays(3);
		assertThat(errorsOf(dto(equipment("MANAGED"), false, null, true, lentOn, lentOn.minusDays(1)))).containsExactly(
				ErrorItem.ofField("dueOn", "返却予定日は貸出日以降の日付を入力してください"));
		assertThatCode(() -> validator.validateError(dto(equipment("MANAGED"), false, null, true, lentOn, null)))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("入力欄の誤りが重なったら、1つの FieldErrorException にまとめる：借用者 → 貸出日 → 返却予定日の順")
	void fieldErrorsInOrder() {
		assertThat(errorsOf(dto(equipment("MANAGED"), false, null, false, TODAY.plusDays(1), TODAY))).containsExactly(
				ErrorItem.ofField("userId", "借用者を選んでください"),
				ErrorItem.ofField("lentOn", "貸出日は今日以前の日付を入力してください"),
				ErrorItem.ofField("dueOn", "返却予定日は貸出日以降の日付を入力してください"));
	}

	@Test
	@DisplayName("守れないものが2つ以上：管理中でない → 貸出中 → 入力欄の誤りの順に、先のもの")
	void order() {
		assertThatThrownBy(() -> validator.validateError(dto(equipment("DISPOSED"), true, null, false, TODAY.plusDays(1), null)))
				.isInstanceOf(BusinessRuleException.class);
		assertThatThrownBy(() -> validator.validateError(dto(null, true, null, false, TODAY.plusDays(1), null)))
				.isInstanceOf(BusinessRuleException.class);
		assertThatThrownBy(() -> validator.validateError(dto(equipment("MANAGED"), true, null, false, TODAY.plusDays(1), null)))
				.isInstanceOf(ConflictException.class);
	}

	List<ErrorItem> errorsOf(EquipmentManagementEntryItemForManagerValidatorDto dto) {
		try {
			validator.validateError(dto);
		} catch (FieldErrorException e) {
			return e.getErrors();
		}
		throw new AssertionError("FieldErrorException が投げられなかった");
	}

	static Equipment equipment(String status) {
		Equipment equipment = new Equipment();
		equipment.setId(1L);
		equipment.setStatus(status);
		return equipment;
	}

	static EquipmentManagementEntryItemForManagerValidatorDto dto(Equipment equipment, boolean lent,
			LocalDate previousReturnedOn, boolean borrowerExists, LocalDate lentOn, LocalDate dueOn) {
		return new EquipmentManagementEntryItemForManagerValidatorDto(equipment, lent, previousReturnedOn,
				borrowerExists, lentOn, dueOn, TODAY);
	}
}

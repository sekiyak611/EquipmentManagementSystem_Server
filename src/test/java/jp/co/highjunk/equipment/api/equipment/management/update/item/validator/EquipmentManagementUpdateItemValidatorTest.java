package jp.co.highjunk.equipment.api.equipment.management.update.item.validator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * C-04 の業務チェック（購入日・保証期日・廃棄日。詳細設計 equipment/management/C-04_備品を変える.md の5・6章、画面設計 12章）の、
 * 日付の境目のテスト。今日は止めた日付（2026-12-10）を渡す。
 */
@DisplayName("EquipmentManagementUpdateItemValidator（購入日・保証期日・廃棄日）")
class EquipmentManagementUpdateItemValidatorTest {

	static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

	EquipmentManagementUpdateItemValidator validator = new EquipmentManagementUpdateItemValidator();

	@Test
	@DisplayName("日付がすべて空・管理中：何も起きない")
	void allEmpty() {
		assertThatCode(() -> validate(null, null, EquipmentStatus.MANAGED, null)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("購入日：今日（ちょうど）と前日は守れ、翌日は「購入日は今日以前の日付を入力してください」")
	void purchasedOnBoundary() {
		assertThatCode(() -> validate(TODAY, null, EquipmentStatus.MANAGED, null)).doesNotThrowAnyException();
		assertThatCode(() -> validate(TODAY.minusDays(1), null, EquipmentStatus.MANAGED, null)).doesNotThrowAnyException();
		assertErrors(() -> validate(TODAY.plusDays(1), null, EquipmentStatus.MANAGED, null),
				ErrorItem.ofField("purchasedOn", "購入日は今日以前の日付を入力してください"));
	}

	@Test
	@DisplayName("保証期日：購入日と同じ日と翌日は守れ、購入日の前日は「保証期日は購入日以降の日付を入力してください」。購入日がなければ確かめない")
	void warrantyUntilBoundary() {
		LocalDate purchasedOn = LocalDate.of(2026, 4, 1);
		assertThatCode(() -> validate(purchasedOn, purchasedOn, EquipmentStatus.MANAGED, null)).doesNotThrowAnyException();
		assertThatCode(() -> validate(purchasedOn, purchasedOn.plusDays(1), EquipmentStatus.MANAGED, null))
				.doesNotThrowAnyException();
		assertErrors(() -> validate(purchasedOn, purchasedOn.minusDays(1), EquipmentStatus.MANAGED, null),
				ErrorItem.ofField("warrantyUntil", "保証期日は購入日以降の日付を入力してください"));
		assertThatCode(() -> validate(null, LocalDate.of(2000, 1, 1), EquipmentStatus.MANAGED, null))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("保証期日は、今日より先でもよい（今日以前の決まりは購入日だけ）")
	void warrantyUntilMayBeFuture() {
		assertThatCode(() -> validate(TODAY, TODAY.plusYears(3), EquipmentStatus.MANAGED, null)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("廃棄にするとき、廃棄日が空：「廃棄日を入力してください」")
	void disposedOnRequired() {
		assertErrors(() -> validate(null, null, EquipmentStatus.DISPOSED, null),
				ErrorItem.ofField("disposedOn", "廃棄日を入力してください"));
	}

	@Test
	@DisplayName("廃棄日：今日（ちょうど）と前日は守れ、翌日は「廃棄日は今日以前の日付を入力してください」")
	void disposedOnBoundary() {
		assertThatCode(() -> validate(null, null, EquipmentStatus.DISPOSED, TODAY)).doesNotThrowAnyException();
		assertThatCode(() -> validate(null, null, EquipmentStatus.DISPOSED, TODAY.minusDays(1))).doesNotThrowAnyException();
		assertErrors(() -> validate(null, null, EquipmentStatus.DISPOSED, TODAY.plusDays(1)),
				ErrorItem.ofField("disposedOn", "廃棄日は今日以前の日付を入力してください"));
	}

	@Test
	@DisplayName("廃棄日：購入日と同じ日は守れ、購入日の前日は「廃棄日は購入日以降の日付を入力してください」。購入日がなければ確かめない")
	void disposedOnBeforePurchase() {
		LocalDate purchasedOn = LocalDate.of(2025, 5, 1);
		assertThatCode(() -> validate(purchasedOn, null, EquipmentStatus.DISPOSED, purchasedOn)).doesNotThrowAnyException();
		assertErrors(() -> validate(purchasedOn, null, EquipmentStatus.DISPOSED, purchasedOn.minusDays(1)),
				ErrorItem.ofField("disposedOn", "廃棄日は購入日以降の日付を入力してください"));
		assertThatCode(() -> validate(null, null, EquipmentStatus.DISPOSED, LocalDate.of(1999, 1, 1)))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("廃棄以外の管理状態：廃棄日は確かめない（未来でも、購入日より前でも、空でも）")
	void disposedOnIgnoredWhenNotDisposed() {
		LocalDate purchasedOn = LocalDate.of(2025, 5, 1);
		for (EquipmentStatus status : List.of(EquipmentStatus.MANAGED, EquipmentStatus.MISSING)) {
			assertThatCode(() -> validate(purchasedOn, null, status, TODAY.plusDays(30))).doesNotThrowAnyException();
			assertThatCode(() -> validate(purchasedOn, null, status, purchasedOn.minusDays(30))).doesNotThrowAnyException();
			assertThatCode(() -> validate(purchasedOn, null, status, null)).doesNotThrowAnyException();
		}
	}

	@Test
	@DisplayName("廃棄日の誤りは1つだけ返す：今日より後で、かつ購入日より前でも、「今日以前」の1つだけ（購入日以降の文は出ない）")
	void onlyOneDisposedOnErrorWhenBothApply() {
		assertErrors(() -> validate(TODAY.plusDays(5), null, EquipmentStatus.DISPOSED, TODAY.plusDays(2)),
				ErrorItem.ofField("purchasedOn", "購入日は今日以前の日付を入力してください"),
				ErrorItem.ofField("disposedOn", "廃棄日は今日以前の日付を入力してください"));
	}

	@Test
	@DisplayName("購入日が明日で廃棄日が今日：購入日の誤りと、廃棄日「購入日以降」の誤りが、購入日・廃棄日の順に1つずつ")
	void purchasedOnAndDisposedOnBeforePurchase() {
		// 購入日が明日、廃棄日が今日：購入日の誤りと、廃棄日（購入日より前）の誤りが、購入日・廃棄日の順に1つずつ
		assertErrors(() -> validate(TODAY.plusDays(1), null, EquipmentStatus.DISPOSED, TODAY),
				ErrorItem.ofField("purchasedOn", "購入日は今日以前の日付を入力してください"),
				ErrorItem.ofField("disposedOn", "廃棄日は購入日以降の日付を入力してください"));
	}

	@Test
	@DisplayName("誤りが重なると、購入日・保証期日・廃棄日の順にまとめて返す")
	void errorsInOrder() {
		assertErrors(() -> validate(TODAY.plusDays(1), TODAY, EquipmentStatus.DISPOSED, TODAY.plusDays(2)),
				ErrorItem.ofField("purchasedOn", "購入日は今日以前の日付を入力してください"),
				ErrorItem.ofField("warrantyUntil", "保証期日は購入日以降の日付を入力してください"),
				ErrorItem.ofField("disposedOn", "廃棄日は今日以前の日付を入力してください"));
	}

	void validate(LocalDate purchasedOn, LocalDate warrantyUntil, EquipmentStatus status, LocalDate disposedOn) {
		validator.validateError(
				new EquipmentManagementUpdateItemValidatorDto(purchasedOn, warrantyUntil, status, disposedOn, TODAY));
	}

	void assertErrors(Runnable action, ErrorItem... expected) {
		assertThatThrownBy(action::run).isInstanceOf(FieldErrorException.class).satisfies(e -> {
			List<ErrorItem> errors = ((FieldErrorException) e).getErrors();
			assertThat(errors).hasSize(expected.length);
			for (int i = 0; i < expected.length; i++) {
				assertThat(errors.get(i).field()).isEqualTo(expected[i].field());
				assertThat(errors.get(i).message()).isEqualTo(expected[i].message());
			}
		});
	}
}

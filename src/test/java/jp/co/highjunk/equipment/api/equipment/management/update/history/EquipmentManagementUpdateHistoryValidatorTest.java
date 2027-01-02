package jp.co.highjunk.equipment.api.equipment.management.update.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import jp.co.highjunk.equipment.api.equipment.management.update.history.validator.EquipmentManagementUpdateHistoryValidator;
import jp.co.highjunk.equipment.api.equipment.management.update.history.validator.EquipmentManagementUpdateHistoryValidatorDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.dao.entity.Loan;

/**
 * D-02 の業務チェック（詳細設計 equipment/management/D-02_貸出履歴を直す.md の4章の 9・5章 No.2〜7・6章・9章）の単体テスト。
 * データベースは使わない（Validator は、渡された値を見て、読むだけ）。文は、本物の errormessage.properties から読む（E00043 を含む）。
 * 直す履歴の ID は 10。ほかの履歴は、貸出日・ID の順に並べて、となり同士を比べる（5章 No.7）。
 */
@DisplayName("D-02 の業務チェック（EquipmentManagementUpdateHistoryValidator）")
class EquipmentManagementUpdateHistoryValidatorTest {

	static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

	static final long LOAN_ID = 10;

	final EquipmentManagementUpdateHistoryValidator validator = new EquipmentManagementUpdateHistoryValidator(errorMessages());

	static ErrorMessages errorMessages() {
		ResourceBundleMessageSource source = new ResourceBundleMessageSource();
		source.setBasename("errormessage");
		source.setDefaultEncoding("UTF-8");
		return new ErrorMessages(source);
	}

	@Test
	@DisplayName("正しい直し：何も投げない（貸出日が今日・返却日が今日・返却予定日が貸出日と同じ・返却日が貸出日と同じ・借用者を変えない）")
	void passes() {
		assertThatCode(() -> validator.validateError(dto(TODAY, TODAY, TODAY, false, true, false))).doesNotThrowAnyException();
		LocalDate day = TODAY.minusDays(20);
		assertThatCode(() -> validator.validateError(dto(day, day, day, false, true, false))).doesNotThrowAnyException();
		// 返却予定日・返却日がない（貸出中）で、新しい履歴もない
		assertThatCode(() -> validator.validateError(dto(day, null, null, true, true, false, loan(1, day.minusDays(10), day.minusDays(5)))))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("借用者：変えるときだけ、見つからなければ userId の「借用者を選んでください」。変えないときは、返却日があれば、見つからなくても通る。返却日を空にするなら E00123（削除済みのユーザを貸出中にしない）")
	void borrower() {
		LocalDate day = TODAY.minusDays(3);
		assertThat(errorsOf(dto(day, null, null, true, false, false))).containsExactly(ErrorItem.ofField("userId", "借用者を選んでください"));
		assertThatCode(() -> validator.validateError(dto(day, null, day, false, false, false))).doesNotThrowAnyException();
		assertThat(errorsOf(dto(day, null, null, false, false, false))).containsExactly(ErrorItem.ofField("returnedOn", "E00123"));
		assertThatCode(() -> validator.validateError(dto(day, null, null, true, true, false))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("返却日を空にできない理由が重なるとき：備品が削除済み → 借用者が削除されたユーザ（E00123）→ 新しい履歴がある、の順に先の1つだけ（6章）")
	void returnedOnEmptyPriority() {
		LocalDate day = TODAY.minusDays(10);
		Loan newer = loan(LOAN_ID + 1, TODAY.minusDays(3), TODAY.minusDays(2));
		assertThat(errorsOf(dto(day, null, null, false, false, true, newer)))
				.containsExactly(ErrorItem.ofField("returnedOn", "削除された備品の履歴は、返却日を空にできません"));
		assertThat(errorsOf(dto(day, null, null, false, false, false, newer)))
				.containsExactly(ErrorItem.ofField("returnedOn", "E00123"));
		assertThat(errorsOf(dto(day, null, null, false, true, false, newer)))
				.containsExactly(ErrorItem.ofField("returnedOn", "この履歴より新しい履歴があるため、返却日は空にできません"));
	}

	@Test
	@DisplayName("貸出日が今日より後（明日が境界）：lentOn の「貸出日は今日以前の日付を入力してください」。今日は通る")
	void lentOnFuture() {
		assertThat(errorsOf(dto(TODAY.plusDays(1), null, null, false, true, false)))
				.containsExactly(ErrorItem.ofField("lentOn", "貸出日は今日以前の日付を入力してください"));
		assertThat(errorsOf(dto(TODAY.plusDays(365), null, null, false, true, false))).hasSize(1);
		assertThatCode(() -> validator.validateError(dto(TODAY, null, null, false, true, false))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("返却予定日が貸出日より前（前日が境界）：dueOn の「返却予定日は貸出日以降の日付を入力してください」。同じ日・ない場合は通る")
	void dueOnBeforeLentOn() {
		LocalDate lentOn = TODAY.minusDays(3);
		assertThat(errorsOf(dto(lentOn, lentOn.minusDays(1), null, false, true, false)))
				.containsExactly(ErrorItem.ofField("dueOn", "返却予定日は貸出日以降の日付を入力してください"));
		assertThatCode(() -> validator.validateError(dto(lentOn, lentOn, null, false, true, false))).doesNotThrowAnyException();
		assertThatCode(() -> validator.validateError(dto(lentOn, null, null, false, true, false))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("返却日が今日より後（明日が境界）：returnedOn の「返却日は今日以前の日付を入力してください」。今日は通る")
	void returnedOnFuture() {
		LocalDate lentOn = TODAY.minusDays(3);
		assertThat(errorsOf(dto(lentOn, null, TODAY.plusDays(1), false, true, false)))
				.containsExactly(ErrorItem.ofField("returnedOn", "返却日は今日以前の日付を入力してください"));
		assertThatCode(() -> validator.validateError(dto(lentOn, null, TODAY, false, true, false))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("返却日が貸出日より前（前日が境界）：returnedOn の「返却日は貸出日以降にしてください」。同じ日は通る。今日より後と両方に当たるときは、今日の文だけ（1つの欄に1つ）")
	void returnedOnBeforeLentOn() {
		LocalDate lentOn = TODAY.minusDays(3);
		assertThat(errorsOf(dto(lentOn, null, lentOn.minusDays(1), false, true, false)))
				.containsExactly(ErrorItem.ofField("returnedOn", "返却日は貸出日以降にしてください"));
		assertThatCode(() -> validator.validateError(dto(lentOn, null, lentOn, false, true, false))).doesNotThrowAnyException();
		// 貸出日が今日より後で、返却日がその前（今日より後でもある）
		assertThat(errorsOf(dto(TODAY.plusDays(5), null, TODAY.plusDays(2), false, true, false))).containsExactly(
				ErrorItem.ofField("lentOn", "貸出日は今日以前の日付を入力してください"),
				ErrorItem.ofField("returnedOn", "返却日は今日以前の日付を入力してください"));
	}

	@Test
	@DisplayName("返却日を空にできるのは、いちばん新しい履歴だけ：貸出日がより新しい履歴がある → returnedOn の E00042 の文。貸出日が同じで ID が大きい履歴がある → 同じ。ID が小さい・貸出日が古いだけなら通る")
	void reopenOnlyLatest() {
		LocalDate lentOn = TODAY.minusDays(10);
		String message = "この履歴より新しい履歴があるため、返却日は空にできません";
		assertThat(errorsOf(dto(lentOn, null, null, false, true, false, loan(1, lentOn.plusDays(1), lentOn.plusDays(2)))))
				.containsExactly(ErrorItem.ofField("returnedOn", message));
		assertThat(errorsOf(dto(lentOn, null, null, false, true, false, loan(LOAN_ID + 1, lentOn, lentOn))))
				.containsExactly(ErrorItem.ofField("returnedOn", message));
		assertThatCode(() -> validator.validateError(dto(lentOn, null, null, false, true, false, loan(LOAN_ID - 1, lentOn, lentOn))))
				.doesNotThrowAnyException();
		assertThatCode(() -> validator.validateError(dto(lentOn, null, null, false, true, false,
				loan(1, lentOn.minusDays(5), lentOn.minusDays(1))))).doesNotThrowAnyException();
		// 返却日を入れるなら、新しい履歴があってもよい（この確かめは空にするときだけ）
		assertThatCode(() -> validator.validateError(dto(lentOn, null, lentOn.plusDays(1), false, true, false,
				loan(1, lentOn.plusDays(3), lentOn.plusDays(4))))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("備品が削除済みで返却日を空にする：returnedOn の E00098 の文だけ（新しい履歴の文と両方に当たっても、削除済みの文を先に1つ）。返却日があれば通る")
	void equipmentDeleted() {
		LocalDate lentOn = TODAY.minusDays(10);
		String message = "削除された備品の履歴は、返却日を空にできません";
		assertThat(errorsOf(dto(lentOn, null, null, false, true, true))).containsExactly(ErrorItem.ofField("returnedOn", message));
		assertThat(errorsOf(dto(lentOn, null, null, false, true, true, loan(1, lentOn.plusDays(1), null))))
				.containsExactly(ErrorItem.ofField("returnedOn", message));
		assertThatCode(() -> validator.validateError(dto(lentOn, null, lentOn.plusDays(1), false, true, true))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("入力欄の誤りが重なったら、1つの FieldErrorException にまとめる：userId → lentOn → dueOn → returnedOn の順")
	void fieldErrorsInOrder() {
		assertThat(errorsOf(dto(TODAY.plusDays(2), TODAY.plusDays(1), TODAY.plusDays(3), true, false, false))).containsExactly(
				ErrorItem.ofField("userId", "借用者を選んでください"),
				ErrorItem.ofField("lentOn", "貸出日は今日以前の日付を入力してください"),
				ErrorItem.ofField("dueOn", "返却予定日は貸出日以降の日付を入力してください"),
				ErrorItem.ofField("returnedOn", "返却日は今日以前の日付を入力してください"));
	}

	// ---------- 期間の重なり（5章 No.7。となり同士を比べる） ----------

	@Test
	@DisplayName("前のとなりの返却日が、直した履歴の貸出日より後ろ → 重なる（BusinessRuleException。文は E00043。前の履歴の期間 yyyy/MM/dd〜yyyy/MM/dd）。前の返却日と貸出日が同じ日なら重ならない")
	void overlapWithPrevious() {
		LocalDate previousFrom = LocalDate.of(2026, 10, 5);
		LocalDate previousTo = LocalDate.of(2026, 10, 20);
		assertThatThrownBy(() -> validator.validateError(dto(previousTo.minusDays(1), null, previousTo.plusDays(5), false, true, false,
				loan(1, previousFrom, previousTo)))).isInstanceOf(BusinessRuleException.class)
				.hasMessage("同じ備品の別の履歴（2026/10/05〜2026/10/20）と期間が重なっています");
		assertThatCode(() -> validator.validateError(dto(previousTo, null, previousTo.plusDays(5), false, true, false,
				loan(1, previousFrom, previousTo)))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("前のとなりが貸出中（返却日が空）→ 重なる。期間の文は「2026/10/05〜」で終わる（返却日なし）")
	void overlapWithOpenPrevious() {
		LocalDate previousFrom = LocalDate.of(2026, 10, 5);
		assertThatThrownBy(() -> validator.validateError(dto(previousFrom.plusDays(30), null, previousFrom.plusDays(31), false, true, false,
				loan(1, previousFrom, null)))).isInstanceOf(BusinessRuleException.class)
				.hasMessage("同じ備品の別の履歴（2026/10/05〜）と期間が重なっています");
	}

	@Test
	@DisplayName("後ろのとなりの貸出日が、直した履歴の返却日より前 → 重なる（後ろの履歴の期間を出す）。同じ日なら重ならない。直した履歴が貸出中なら、後ろがあれば重なる")
	void overlapWithNext() {
		LocalDate nextFrom = LocalDate.of(2026, 11, 10);
		LocalDate nextTo = LocalDate.of(2026, 11, 12);
		LocalDate lentOn = LocalDate.of(2026, 11, 1);
		assertThatThrownBy(() -> validator.validateError(dto(lentOn, null, nextFrom.plusDays(1), false, true, false, loan(1, nextFrom, nextTo))))
				.isInstanceOf(BusinessRuleException.class).hasMessage("同じ備品の別の履歴（2026/11/10〜2026/11/12）と期間が重なっています");
		assertThatCode(() -> validator.validateError(dto(lentOn, null, nextFrom, false, true, false, loan(1, nextFrom, nextTo))))
				.doesNotThrowAnyException();
		// 直した履歴が貸出中（返却日が空）で、後ろに新しい履歴がある場合は、返却日を空にできない（先に E00042 になる）
		assertThat(errorsOf(dto(lentOn, null, null, false, true, false, loan(1, nextFrom, nextTo)))).hasSize(1);
	}

	@Test
	@DisplayName("0日の貸出（貸出日＝返却日）どうし・同じ貸出日の2件は、ID の順に並べて比べる：ID の小さい側の返却日が、ID の大きい側の貸出日より後ろなら重なる。逆の ID なら重ならない")
	void sameLentOnOrderedById() {
		LocalDate day = TODAY.minusDays(20);
		// 直す履歴（ID 10）より ID の小さい履歴（ID 3）が、同じ日に始まり 5日後まで：ID 3 が前のとなり。返却日が後ろなので重なる
		assertThatThrownBy(() -> validator.validateError(dto(day, null, day, false, true, false, loan(3, day, day.plusDays(5)))))
				.isInstanceOf(BusinessRuleException.class).hasMessage("同じ備品の別の履歴（" + fmt(day) + "〜" + fmt(day.plusDays(5)) + "）と期間が重なっています");
		// ID の大きい履歴（ID 99）が、同じ日に始まり 5日後まで：直す履歴が前（返却日＝貸出日）のとなりで、重ならない
		assertThatCode(() -> validator.validateError(dto(day, null, day, false, true, false, loan(99, day, day.plusDays(5)))))
				.doesNotThrowAnyException();
		// 0日の貸出どうし（同じ日）：重ならない
		assertThatCode(() -> validator.validateError(dto(day, null, day, false, true, false, loan(3, day, day))))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("前のとなりにも後ろのとなりにも重なるとき、前のとなりの期間を出す")
	void bothNeighborsOverlapReportsPrevious() {
		LocalDate day = TODAY.minusDays(60);
		assertThatThrownBy(() -> validator.validateError(dto(day.plusDays(10), null, day.plusDays(30), false, true, false,
				loan(1, day, day.plusDays(15)), loan(2, day.plusDays(20), day.plusDays(40))))).isInstanceOf(BusinessRuleException.class)
				.hasMessage("同じ備品の別の履歴（" + fmt(day) + "〜" + fmt(day.plusDays(15)) + "）と期間が重なっています");
	}

	@Test
	@DisplayName("となり以外の履歴とは比べない：遠い履歴が、となりの先で重なっていても、直した履歴が重ならなければ通る")
	void onlyNeighborsAreCompared() {
		LocalDate day = TODAY.minusDays(100);
		assertThatCode(() -> validator.validateError(dto(day.plusDays(30), null, day.plusDays(35), false, true, false,
				loan(1, day, day.plusDays(10)), loan(2, day.plusDays(5), day.plusDays(25)), loan(3, day.plusDays(40), day.plusDays(50)))))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("入力欄の誤りがあるときは、期間の重なりを確かめない（先に FieldErrorException）")
	void fieldErrorBeforeOverlap() {
		LocalDate day = TODAY.minusDays(20);
		assertThat(errorsOf(dto(day, day.minusDays(1), day.plusDays(5), true, false, false, loan(1, day, day.plusDays(10)))))
				.containsExactly(ErrorItem.ofField("userId", "借用者を選んでください"), ErrorItem.ofField("dueOn", "返却予定日は貸出日以降の日付を入力してください"));
	}

	// ---------- 道具 ----------

	static String fmt(LocalDate date) {
		return String.format("%04d/%02d/%02d", date.getYear(), date.getMonthValue(), date.getDayOfMonth());
	}

	List<ErrorItem> errorsOf(EquipmentManagementUpdateHistoryValidatorDto dto) {
		try {
			validator.validateError(dto);
		} catch (FieldErrorException e) {
			return e.getErrors();
		}
		throw new AssertionError("FieldErrorException が投げられなかった");
	}

	static Loan loan(long id, LocalDate lentOn, LocalDate returnedOn) {
		Loan loan = new Loan();
		loan.setId(id);
		loan.setLentOn(lentOn);
		loan.setReturnedOn(returnedOn);
		return loan;
	}

	static EquipmentManagementUpdateHistoryValidatorDto dto(LocalDate lentOn, LocalDate dueOn, LocalDate returnedOn,
			boolean userChanged, boolean userFound, boolean equipmentDeleted, Loan... others) {
		return new EquipmentManagementUpdateHistoryValidatorDto(TODAY, LOAN_ID, lentOn, dueOn, returnedOn, userChanged, userFound,
				equipmentDeleted, List.of(others));
	}
}

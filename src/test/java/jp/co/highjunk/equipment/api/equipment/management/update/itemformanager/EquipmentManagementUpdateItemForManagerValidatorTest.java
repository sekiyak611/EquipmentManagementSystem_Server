package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.validator.EquipmentManagementUpdateItemForManagerValidator;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.validator.EquipmentManagementUpdateItemForManagerValidatorDto;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * C-08 の業務チェック（詳細設計 equipment/management/C-08_総務の返却登録.md の4章の8・5章 No.3・6章・9章 No.7）の単体テスト。
 * データベースは使わない（Validator は、渡された値を見て、読むだけ）。文は、本物の errormessage.properties から読む（E00028）。
 */
@DisplayName("C-08 の業務チェック（EquipmentManagementUpdateItemForManagerValidator）")
class EquipmentManagementUpdateItemForManagerValidatorTest {

	static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

	final EquipmentManagementUpdateItemForManagerValidator validator = new EquipmentManagementUpdateItemForManagerValidator(
			errorMessages());

	static ErrorMessages errorMessages() {
		ResourceBundleMessageSource source = new ResourceBundleMessageSource();
		source.setBasename("errormessage");
		source.setDefaultEncoding("UTF-8");
		return new ErrorMessages(source);
	}

	@Test
	@DisplayName("返却日が今日以前で、貸出日以降：何も投げない（今日・貸出日と同じ日・そのあいだは、境界を含めて通る）")
	void passes() {
		LocalDate lentOn = TODAY.minusDays(10);
		for (LocalDate returnedOn : new LocalDate[] { TODAY, lentOn, lentOn.plusDays(1), TODAY.minusDays(1) }) {
			assertThatCode(() -> validator.validateError(dto(lentOn, returnedOn))).doesNotThrowAnyException();
		}
		// 貸出日が今日でも、返却日が今日なら通る
		assertThatCode(() -> validator.validateError(dto(TODAY, TODAY))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("返却日が今日より後（明日が境界）：FieldErrorException。入力欄 returnedOn に「返却日は今日以前の日付を入力してください」の1つだけ")
	void returnedOnFuture() {
		for (LocalDate returnedOn : new LocalDate[] { TODAY.plusDays(1), TODAY.plusYears(1) }) {
			assertThatThrownBy(() -> validator.validateError(dto(TODAY.minusDays(3), returnedOn)))
					.isInstanceOf(FieldErrorException.class);
			assertThat(errorsOf(TODAY.minusDays(3), returnedOn))
					.containsExactly(ErrorItem.ofField("returnedOn", "返却日は今日以前の日付を入力してください"));
		}
	}

	@Test
	@DisplayName("返却日が貸出日より前（前日が境界）：FieldErrorException。入力欄 returnedOn に「返却日は貸出日（2026/10/05 の形）以降にしてください」の1つだけ。月と日は2けた")
	void returnedOnBeforeLentOn() {
		LocalDate lentOn = LocalDate.of(2026, 10, 5);
		assertThat(errorsOf(lentOn, lentOn.minusDays(1)))
				.containsExactly(ErrorItem.ofField("returnedOn", "返却日は貸出日（2026/10/05）以降にしてください"));
		assertThat(errorsOf(lentOn, lentOn.minusYears(1)))
				.containsExactly(ErrorItem.ofField("returnedOn", "返却日は貸出日（2026/10/05）以降にしてください"));
		assertThat(errorsOf(LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 1)))
				.containsExactly(ErrorItem.ofField("returnedOn", "返却日は貸出日（2026/12/31）以降にしてください"));
	}

	@Test
	@DisplayName("今日より後で、かつ貸出日より前になるとき（貸出日が未来）：1つだけ返す。今日以前の誤りを先にする")
	void futureFirst() {
		// 貸出日が今日より後の行（ふつうは入らない）で、返却日が今日より後だが貸出日より前
		LocalDate lentOn = TODAY.plusDays(10);
		LocalDate returnedOn = TODAY.plusDays(2);
		assertThat(errorsOf(lentOn, returnedOn))
				.containsExactly(ErrorItem.ofField("returnedOn", "返却日は今日以前の日付を入力してください"));
		// 返却日が今日以前で、貸出日より前：貸出日以降の誤り
		assertThat(errorsOf(lentOn, TODAY))
				.containsExactly(ErrorItem.ofField("returnedOn", "返却日は貸出日（" + "2026/12/23" + "）以降にしてください"));
	}

	private List<ErrorItem> errorsOf(LocalDate lentOn, LocalDate returnedOn) {
		try {
			validator.validateError(dto(lentOn, returnedOn));
		} catch (FieldErrorException e) {
			return e.getErrors();
		}
		throw new AssertionError("FieldErrorException が投げられなかった");
	}

	private static EquipmentManagementUpdateItemForManagerValidatorDto dto(LocalDate lentOn, LocalDate returnedOn) {
		return new EquipmentManagementUpdateItemForManagerValidatorDto(lentOn, returnedOn, TODAY);
	}
}

package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.validator;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import lombok.RequiredArgsConstructor;

/**
 * C-08 の業務チェック：返却日の決まり（今日以前・貸出日以降。詳細設計 equipment/management/C-08_総務の返却登録.md の4章の8・5章 No.3・6章・9章 No.7）。
 * 今日の日付と、行を押さえて読んだ貸出日が要るので、ServiceInDto のチェックではなく Validator で行う（CLAUDE.md 5章）。
 * 読むだけ（Mapper・Criteria を使わない。書き換えない）。警告はないので、validateWarning は作らない。
 */
@Component
@RequiredArgsConstructor
public class EquipmentManagementUpdateItemForManagerValidator {

	/** 返却日が今日より後のときの文（画面設計 11章。E00027） */
	public static final String RETURNED_ON_FUTURE = "返却日は今日以前の日付を入力してください";

	/** 返却日が貸出日より前のときの文のコード（{0} に貸出日。2026/10/05 の形。E00028。C-08 の12章の No.6） */
	public static final String RETURNED_ON_BEFORE_LENT_ON = "E00028";

	private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");

	private final ErrorMessages errorMessages;

	/**
	 * 返却日が今日より後なら、または貸出日より前なら、入力欄 returnedOn の誤りを1つだけ投げる（今日以前 → 貸出日以降の順に、先に当たったもの）。
	 *
	 * @throws FieldErrorException 返却日の誤り（400）
	 */
	public void validateError(EquipmentManagementUpdateItemForManagerValidatorDto validatorDto) {
		LocalDate returnedOn = validatorDto.getReturnedOn();
		if (returnedOn.isAfter(validatorDto.getToday())) {
			throw new FieldErrorException(List.of(ErrorItem.ofField("returnedOn", RETURNED_ON_FUTURE)));
		}
		if (returnedOn.isBefore(validatorDto.getLentOn())) {
			throw new FieldErrorException(List.of(ErrorItem.ofField("returnedOn",
					errorMessages.get(RETURNED_ON_BEFORE_LENT_ON, validatorDto.getLentOn().format(DISPLAY_DATE)))));
		}
	}
}

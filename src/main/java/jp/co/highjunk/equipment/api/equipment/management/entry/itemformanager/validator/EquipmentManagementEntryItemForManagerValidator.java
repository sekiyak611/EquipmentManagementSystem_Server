package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.validator;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import lombok.RequiredArgsConstructor;

/**
 * C-07 の業務チェック：備品が管理中か・貸出中でないか・借用者がいるか・貸出日と返却予定日の決まり
 * （詳細設計 equipment/management/C-07_総務の貸出登録.md の4章の7・5・6・9章）。
 * ServiceImpl が備品を押さえたあとで読んだ値と、今日の日付を見て確かめるので、ServiceInDto のチェックではなく Validator で行う（CLAUDE.md 5章）。
 * 読むだけ（Mapper・Criteria を使わない。書き換えない）。警告はないので、validateWarning は作らない。
 */
@Component
@RequiredArgsConstructor
public class EquipmentManagementEntryItemForManagerValidator {

	/** 備品が管理中でないときの文のコード（新しい文。メッセージ一覧 v2.2。C-07 の12章の No.5） */
	public static final String NOT_MANAGED = "E00096";

	/** すでに貸し出されているときの文（B-02 と同じ文。画面設計 4章。C-07 の12章の No.17） */
	public static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	/** 借用者を選んでいない・いないときの文（画面設計 11章） */
	public static final String BORROWER_REQUIRED = "借用者を選んでください";

	/** 貸出日が今日より後のときの文（画面設計 11章） */
	public static final String LENT_ON_FUTURE = "貸出日は今日以前の日付を入力してください";

	/** 貸出日が前回の返却日より前のときの文のコード（{0} に前回の返却日。2026/10/05 の形。C-07 の12章の No.7） */
	public static final String LENT_ON_BEFORE_PREVIOUS_RETURN = "E00025";

	/** 返却予定日が貸出日より前のときの文（画面設計 11章） */
	public static final String DUE_ON_BEFORE_LENT_ON = "返却予定日は貸出日以降の日付を入力してください";

	private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");

	private final ErrorMessages errorMessages;

	/**
	 * 守れないものが2つ以上あるときは、管理中でない（400）→ 貸出中（409）→ 入力欄の誤り（400。借用者・貸出日・返却予定日の順にまとめて）の順に、先のものを投げる（C-07 の9章）。
	 * 貸出日の誤りは、1つだけ返す（今日以前 → 前回の返却日以降の順に、先に当たったもの）。
	 *
	 * @throws BusinessRuleException 備品が管理中でない（400）
	 * @throws ConflictException     すでに貸し出されている（409）
	 * @throws FieldErrorException   借用者・貸出日・返却予定日の誤り（400）
	 */
	public void validateError(EquipmentManagementEntryItemForManagerValidatorDto validatorDto) {
		if (validatorDto.getEquipment() == null
				|| !EquipmentStatus.MANAGED.name().equals(validatorDto.getEquipment().getStatus())) {
			throw new BusinessRuleException(NOT_MANAGED);
		}
		if (validatorDto.isLent()) {
			throw new ConflictException(ALREADY_LENT);
		}
		List<ErrorItem> errors = new ArrayList<>();
		if (!validatorDto.isBorrowerExists()) {
			errors.add(ErrorItem.ofField("userId", BORROWER_REQUIRED));
		}
		LocalDate lentOn = validatorDto.getLentOn();
		LocalDate previousReturnedOn = validatorDto.getPreviousReturnedOn();
		if (lentOn.isAfter(validatorDto.getToday())) {
			errors.add(ErrorItem.ofField("lentOn", LENT_ON_FUTURE));
		} else if (previousReturnedOn != null && lentOn.isBefore(previousReturnedOn)) {
			errors.add(ErrorItem.ofField("lentOn",
					errorMessages.get(LENT_ON_BEFORE_PREVIOUS_RETURN, previousReturnedOn.format(DISPLAY_DATE))));
		}
		LocalDate dueOn = validatorDto.getDueOn();
		if (dueOn != null && dueOn.isBefore(lentOn)) {
			errors.add(ErrorItem.ofField("dueOn", DUE_ON_BEFORE_LENT_ON));
		}
		if (!errors.isEmpty()) {
			throw new FieldErrorException(errors);
		}
	}
}

package jp.co.highjunk.equipment.api.equipment.management.update.item.validator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * C-04 の業務チェック：購入日・保証期日・廃棄日の決まり（画面設計 12章。詳細設計 equipment/management/C-04_備品を変える.md の5・6章）。
 * ServiceImpl が取った今日の日付が要るので、ServiceInDto のチェックではなく Validator で確かめる（CLAUDE.md 5章）。読むだけ。
 * 警告はないので、validateWarning は作らない。
 */
@Component
public class EquipmentManagementUpdateItemValidator {

	/** 購入日が今日より後のときの文（画面設計 12章） */
	public static final String PURCHASED_ON_FUTURE = "購入日は今日以前の日付を入力してください";

	/** 保証期日が購入日より前のときの文（画面設計 12章） */
	public static final String WARRANTY_BEFORE_PURCHASE = "保証期日は購入日以降の日付を入力してください";

	/** 管理状態が廃棄なのに、廃棄日がないときの文（画面設計 12章） */
	public static final String DISPOSED_ON_REQUIRED = "廃棄日を入力してください";

	/** 廃棄日が今日より後のときの文（画面設計 12章） */
	public static final String DISPOSED_ON_FUTURE = "廃棄日は今日以前の日付を入力してください";

	/** 廃棄日が購入日より前のときの文（新しい文。C-04 の12章の No.8。コードは E00094 を提案） */
	public static final String DISPOSED_ON_BEFORE_PURCHASE = "廃棄日は購入日以降の日付を入力してください";

	/**
	 * 購入日は今日以前、保証期日は購入日以降。管理状態が廃棄のときは、廃棄日が要り、今日以前で、購入日以降。
	 * 購入日・保証期日が空なら、その決まりは確かめない。廃棄日の誤りは、1つだけ返す（必須 → 今日以前 → 購入日以降の順に、先に当たったもの）。
	 *
	 * @throws FieldErrorException 守れないとき（400。入力欄ごとの文。購入日・保証期日・廃棄日の順）
	 */
	public void validateError(EquipmentManagementUpdateItemValidatorDto validatorDto) {
		LocalDate purchasedOn = validatorDto.getPurchasedOn();
		LocalDate warrantyUntil = validatorDto.getWarrantyUntil();
		LocalDate disposedOn = validatorDto.getDisposedOn();
		LocalDate today = validatorDto.getToday();
		List<ErrorItem> errors = new ArrayList<>();
		if (purchasedOn != null && purchasedOn.isAfter(today)) {
			errors.add(ErrorItem.ofField("purchasedOn", PURCHASED_ON_FUTURE));
		}
		if (purchasedOn != null && warrantyUntil != null && warrantyUntil.isBefore(purchasedOn)) {
			errors.add(ErrorItem.ofField("warrantyUntil", WARRANTY_BEFORE_PURCHASE));
		}
		if (validatorDto.getStatus() == EquipmentStatus.DISPOSED) {
			if (disposedOn == null) {
				errors.add(ErrorItem.ofField("disposedOn", DISPOSED_ON_REQUIRED));
			} else if (disposedOn.isAfter(today)) {
				errors.add(ErrorItem.ofField("disposedOn", DISPOSED_ON_FUTURE));
			} else if (purchasedOn != null && disposedOn.isBefore(purchasedOn)) {
				errors.add(ErrorItem.ofField("disposedOn", DISPOSED_ON_BEFORE_PURCHASE));
			}
		}
		if (!errors.isEmpty()) {
			throw new FieldErrorException(errors);
		}
	}
}

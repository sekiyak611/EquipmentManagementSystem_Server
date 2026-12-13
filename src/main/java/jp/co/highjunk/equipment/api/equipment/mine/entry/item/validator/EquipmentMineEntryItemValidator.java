package jp.co.highjunk.equipment.api.equipment.mine.entry.item.validator;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * B-02 の業務チェック：備品が管理中か・貸出中でないか・返却予定日が今日以降か
 * （詳細設計 equipment/mine/B-02_備品を借りる.md の4章の7・5・6・9章）。
 * ServiceImpl が読んだ備品・貸出履歴の有無と、今日の日付を見て確かめるので、ServiceInDto のチェックではなく Validator で行う（CLAUDE.md 5章）。
 * 読むだけ（Mapper・Criteria を使わない。書き換えない）。
 */
@Component
public class EquipmentMineEntryItemValidator {

	/** 備品が管理中でない・削除された・ないときの文（2026-11-26 に人が決めた。B-02 の12章の No.1） */
	public static final String NOT_BORROWABLE = "この備品は借りられません。総務へお問い合わせください。";

	/** すでに貸し出されているときの文（画面設計 4章の「操作できなかったとき」） */
	public static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	/** 返却予定日が今日より前のときの文（画面設計 4章） */
	public static final String DUE_ON_BEFORE_TODAY = "返却予定日は今日以降の日付を入力してください";

	/**
	 * 守れないものが2つ以上あるときは、管理中でない（400）→ 貸出中（409）→ 返却予定日（400）の順に、先のもの1つを投げる（B-02 の9章）。
	 *
	 * @throws BusinessRuleException 備品が管理中でない・削除された・ない（400）
	 * @throws ConflictException     すでに貸し出されている（409）
	 * @throws FieldErrorException   返却予定日が今日より前（400。入力欄 dueOn）
	 */
	public void validate(EquipmentMineEntryItemValidatorDto validatorDto) {
		if (validatorDto.getEquipment() == null
				|| !EquipmentStatus.MANAGED.name().equals(validatorDto.getEquipment().getStatus())) {
			throw new BusinessRuleException(NOT_BORROWABLE);
		}
		if (validatorDto.isLent()) {
			throw new ConflictException(ALREADY_LENT);
		}
		if (validatorDto.getDueOn() != null && validatorDto.getDueOn().isBefore(validatorDto.getToday())) {
			throw new FieldErrorException("dueOn", DUE_ON_BEFORE_TODAY);
		}
	}
}

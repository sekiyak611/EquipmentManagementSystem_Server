package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link EquipmentNotLent} の中身。読むだけ（CLAUDE.md 5章）。
 * 貸出中の数は、Mapper を直接使わず、LoanCriteria で数える（詳細設計 common.md 3.22）。
 * 貸出履歴は、押さえずに普通の読み方で数える。貸出を足す側（B-02・C-07）が、先に備品の行を FOR UPDATE で押さえるため、
 * 呼ぶ側が備品の行を押さえたあとなら、数えてから書き換えるまでの間に貸出を足されない（C-05 の8章）。
 */
@RequiredArgsConstructor
public class EquipmentNotLentCheck implements ConstraintValidator<EquipmentNotLent, Long> {

	private final LoanCriteria loanCriteria;

	@Override
	public boolean isValid(Long equipmentId, ConstraintValidatorContext context) {
		if (equipmentId == null) {
			return true;
		}
		return loanCriteria.countLentByEquipmentId(equipmentId) == 0;
	}
}

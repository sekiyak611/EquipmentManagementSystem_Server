package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link EquipmentNotLentWhenDisposed} の中身。読むだけ（CLAUDE.md 5章）。
 * 貸出中の数え方は {@link EquipmentNotLentCheck} と同じ（LoanCriteria で、押さえずに普通の読み方で数える。C-05 の8章と同じ考え方）。
 */
@RequiredArgsConstructor
public class EquipmentNotLentWhenDisposedCheck
		implements ConstraintValidator<EquipmentNotLentWhenDisposed, EquipmentNotLentWhenDisposed.Target> {

	private final LoanCriteria loanCriteria;

	@Override
	public boolean isValid(EquipmentNotLentWhenDisposed.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getId() == null || target.getStatus() != EquipmentStatus.DISPOSED) {
			return true;
		}
		if (loanCriteria.countLentByEquipmentId(target.getId()) == 0) {
			return true;
		}
		FieldViolations.add(context, "status");
		return false;
	}
}

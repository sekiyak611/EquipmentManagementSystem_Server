package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link CategoryInitialNotDuplicated} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class CategoryInitialNotDuplicatedCheck
		implements ConstraintValidator<CategoryInitialNotDuplicated, CategoryInitialNotDuplicated.Target> {

	private final CategoryCriteria categoryCriteria;

	@Override
	public boolean isValid(CategoryInitialNotDuplicated.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getInitial() == null) {
			return true;
		}
		if (!categoryCriteria.existsByInitial(target.getInitial(), target.getId())) {
			return true;
		}
		CategoryChecks.addFieldViolation(context, "initial");
		return false;
	}
}

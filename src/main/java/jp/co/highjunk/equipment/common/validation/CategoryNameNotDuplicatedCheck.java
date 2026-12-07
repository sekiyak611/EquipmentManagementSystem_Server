package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link CategoryNameNotDuplicated} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class CategoryNameNotDuplicatedCheck
		implements ConstraintValidator<CategoryNameNotDuplicated, CategoryNameNotDuplicated.Target> {

	private final CategoryCriteria categoryCriteria;

	@Override
	public boolean isValid(CategoryNameNotDuplicated.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getName() == null) {
			return true;
		}
		if (!categoryCriteria.existsByName(target.getName(), target.getId())) {
			return true;
		}
		CategoryChecks.addFieldViolation(context, "name");
		return false;
	}
}

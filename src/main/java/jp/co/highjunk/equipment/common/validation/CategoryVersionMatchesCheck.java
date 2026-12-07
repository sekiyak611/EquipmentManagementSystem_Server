package jp.co.highjunk.equipment.common.validation;

import java.util.Objects;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import lombok.RequiredArgsConstructor;

/**
 * {@link CategoryVersionMatches} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class CategoryVersionMatchesCheck
		implements ConstraintValidator<CategoryVersionMatches, CategoryVersionMatches.Target> {

	private final CategoryCriteria categoryCriteria;

	@Override
	public boolean isValid(CategoryVersionMatches.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getId() == null) {
			return true;
		}
		Category category = categoryCriteria.findById(target.getId());
		if (category == null) {
			return true;
		}
		return Objects.equals(category.getVersion(), target.getVersion());
	}
}

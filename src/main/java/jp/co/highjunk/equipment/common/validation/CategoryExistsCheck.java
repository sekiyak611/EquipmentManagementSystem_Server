package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link CategoryExists} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class CategoryExistsCheck implements ConstraintValidator<CategoryExists, Long> {

	private final CategoryCriteria categoryCriteria;

	private boolean forUpdate;

	private boolean forShare;

	@Override
	public void initialize(CategoryExists annotation) {
		forUpdate = annotation.forUpdate();
		forShare = annotation.forShare();
	}

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		if (forUpdate) {
			return categoryCriteria.findByIdForUpdate(id) != null;
		}
		if (forShare) {
			return categoryCriteria.findByIdForShare(id) != null;
		}
		return categoryCriteria.existsById(id);
	}
}

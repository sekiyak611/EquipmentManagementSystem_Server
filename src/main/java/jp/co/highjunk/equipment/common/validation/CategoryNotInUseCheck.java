package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link CategoryNotInUse} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class CategoryNotInUseCheck implements ConstraintValidator<CategoryNotInUse, Long> {

	private final EquipmentCriteria equipmentCriteria;

	@Override
	public boolean isValid(Long categoryId, ConstraintValidatorContext context) {
		if (categoryId == null) {
			return true;
		}
		return equipmentCriteria.countByCategoryIdForShare(categoryId) == 0;
	}
}

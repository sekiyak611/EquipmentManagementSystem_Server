package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link EquipmentManagementNoNotDuplicated} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class EquipmentManagementNoNotDuplicatedCheck
		implements ConstraintValidator<EquipmentManagementNoNotDuplicated, String> {

	private final EquipmentCriteria equipmentCriteria;

	@Override
	public boolean isValid(String managementNo, ConstraintValidatorContext context) {
		if (managementNo == null) {
			return true;
		}
		return !equipmentCriteria.existsByManagementNo(managementNo);
	}
}

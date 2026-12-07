package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.RequiredArgsConstructor;

/**
 * {@link EquipmentManaged} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class EquipmentManagedCheck implements ConstraintValidator<EquipmentManaged, Long> {

	private final EquipmentCriteria equipmentCriteria;

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		Equipment equipment = equipmentCriteria.findById(id);
		if (equipment == null) {
			return true;
		}
		return EquipmentStatus.MANAGED.name().equals(equipment.getStatus());
	}
}

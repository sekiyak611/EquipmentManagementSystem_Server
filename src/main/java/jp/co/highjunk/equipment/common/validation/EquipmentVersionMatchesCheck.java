package jp.co.highjunk.equipment.common.validation;

import java.util.Objects;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import lombok.RequiredArgsConstructor;

/**
 * {@link EquipmentVersionMatches} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class EquipmentVersionMatchesCheck
		implements ConstraintValidator<EquipmentVersionMatches, EquipmentVersionMatches.Target> {

	private final EquipmentCriteria equipmentCriteria;

	@Override
	public boolean isValid(EquipmentVersionMatches.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getId() == null) {
			return true;
		}
		Equipment equipment = equipmentCriteria.findById(target.getId());
		if (equipment == null) {
			return true;
		}
		return Objects.equals(equipment.getVersion(), target.getVersion());
	}
}

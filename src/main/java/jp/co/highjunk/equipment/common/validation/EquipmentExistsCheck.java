package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link EquipmentExists} の中身。読むだけ（CLAUDE.md 5章）。
 * DB の読み取りは、Mapper を直接使わず、EquipmentCriteria を呼ぶ（詳細設計 common.md 3.22）。
 */
@RequiredArgsConstructor
public class EquipmentExistsCheck implements ConstraintValidator<EquipmentExists, Long> {

	private final EquipmentCriteria equipmentCriteria;

	private boolean forUpdate;

	@Override
	public void initialize(EquipmentExists annotation) {
		forUpdate = annotation.forUpdate();
	}

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		if (forUpdate) {
			return equipmentCriteria.findByIdForUpdate(id) != null;
		}
		return equipmentCriteria.existsById(id);
	}
}

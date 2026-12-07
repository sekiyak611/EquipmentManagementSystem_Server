package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link RoleExists} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class RoleExistsCheck implements ConstraintValidator<RoleExists, Long> {

	private final RoleCriteria roleCriteria;

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		return roleCriteria.existsById(id);
	}
}

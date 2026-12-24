package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link RoleNameNotDuplicated} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class RoleNameNotDuplicatedCheck
		implements ConstraintValidator<RoleNameNotDuplicated, RoleNameNotDuplicated.Target> {

	private final RoleCriteria roleCriteria;

	@Override
	public boolean isValid(RoleNameNotDuplicated.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getName() == null) {
			return true;
		}
		if (!roleCriteria.existsByName(target.getName(), target.getId())) {
			return true;
		}
		FieldViolations.add(context, "name");
		return false;
	}
}

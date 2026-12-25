package jp.co.highjunk.equipment.common.validation;

import java.util.Objects;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;
import lombok.RequiredArgsConstructor;

/**
 * {@link RoleVersionMatches} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class RoleVersionMatchesCheck
		implements ConstraintValidator<RoleVersionMatches, RoleVersionMatches.Target> {

	private final RoleCriteria roleCriteria;

	@Override
	public boolean isValid(RoleVersionMatches.Target target, ConstraintValidatorContext context) {
		if (target == null || target.getId() == null) {
			return true;
		}
		Role role = roleCriteria.findById(target.getId());
		if (role == null) {
			return true;
		}
		return Objects.equals(role.getVersion(), target.getVersion());
	}
}

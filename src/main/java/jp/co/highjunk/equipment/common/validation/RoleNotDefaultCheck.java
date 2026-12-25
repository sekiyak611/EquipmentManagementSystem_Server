package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;
import lombok.RequiredArgsConstructor;

/**
 * {@link RoleNotDefault} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class RoleNotDefaultCheck implements ConstraintValidator<RoleNotDefault, Long> {

	private final RoleCriteria roleCriteria;

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		Role role = roleCriteria.findById(id);
		return role == null || !role.getIsDefault();
	}
}

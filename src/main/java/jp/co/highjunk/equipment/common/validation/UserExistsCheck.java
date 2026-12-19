package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link UserExists} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class UserExistsCheck implements ConstraintValidator<UserExists, Long> {

	private final UserCriteria userCriteria;

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		return userCriteria.existsById(id);
	}
}

package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link UserEmailNotDuplicated} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class UserEmailNotDuplicatedCheck implements ConstraintValidator<UserEmailNotDuplicated, String> {

	private final UserCriteria userCriteria;

	@Override
	public boolean isValid(String email, ConstraintValidatorContext context) {
		if (email == null) {
			return true;
		}
		return userCriteria.findByEmail(email) == null;
	}
}

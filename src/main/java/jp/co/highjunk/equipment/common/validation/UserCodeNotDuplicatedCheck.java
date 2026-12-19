package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link UserCodeNotDuplicated} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class UserCodeNotDuplicatedCheck implements ConstraintValidator<UserCodeNotDuplicated, String> {

	private final UserCriteria userCriteria;

	@Override
	public boolean isValid(String userCode, ConstraintValidatorContext context) {
		if (userCode == null) {
			return true;
		}
		return !userCriteria.existsByUserCode(userCode);
	}
}

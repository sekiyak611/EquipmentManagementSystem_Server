package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link RoleNotInUse} の中身。読むだけ（CLAUDE.md 5章）。
 * 人数を入れた文を作って、誤りの文にする（{@link NewPasswordFormatCheck} と同じ、文を差し替える作り）。
 */
@RequiredArgsConstructor
public class RoleNotInUseCheck implements ConstraintValidator<RoleNotInUse, Long> {

	private final UserCriteria userCriteria;

	private final ErrorMessages errorMessages;

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		long count = userCriteria.countByRoleId(id);
		if (count == 0) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(errorMessages.get(RoleNotInUse.MESSAGE, count))
				.addConstraintViolation();
		return false;
	}
}

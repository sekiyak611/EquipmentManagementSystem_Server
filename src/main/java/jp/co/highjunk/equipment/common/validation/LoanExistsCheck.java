package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link LoanExists} の中身。読むだけ（CLAUDE.md 5章）。
 */
@RequiredArgsConstructor
public class LoanExistsCheck implements ConstraintValidator<LoanExists, Long> {

	private final LoanCriteria loanCriteria;

	private boolean forUpdate;

	@Override
	public void initialize(LoanExists annotation) {
		forUpdate = annotation.forUpdate();
	}

	@Override
	public boolean isValid(Long id, ConstraintValidatorContext context) {
		if (id == null) {
			return true;
		}
		if (forUpdate) {
			return loanCriteria.findByIdForUpdate(id) != null;
		}
		return loanCriteria.existsById(id);
	}
}

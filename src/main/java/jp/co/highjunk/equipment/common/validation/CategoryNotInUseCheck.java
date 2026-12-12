package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import lombok.RequiredArgsConstructor;

/**
 * {@link CategoryNotInUse} の中身。読むだけ（CLAUDE.md 5章）。
 * 備品は、ロックをかけない普通の読み方で数える（種別の行を FOR UPDATE で押さえたあとなので、足す側は待たされるか確定済み。
 * 備品を FOR SHARE で数えると、備品の索引の範囲をロックして、デッドロックのもとになる。詳細設計 common.md 3.23 の4）。
 */
@RequiredArgsConstructor
public class CategoryNotInUseCheck implements ConstraintValidator<CategoryNotInUse, Long> {

	private final EquipmentCriteria equipmentCriteria;

	@Override
	public boolean isValid(Long categoryId, ConstraintValidatorContext context) {
		if (categoryId == null) {
			return true;
		}
		return equipmentCriteria.countByCategoryId(categoryId) == 0;
	}
}

package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;

/**
 * EquipmentVersionMatchesCheck（備品の version が、画面を開いたときと同じか。C-04 の409）の中身のテスト。
 * DB は使わず、EquipmentCriteria を偽物にする。DB を使った確かめは EquipmentManagementUpdateItemApiTest。
 */
@DisplayName("EquipmentVersionMatchesCheck（備品の version が同じか）")
class EquipmentVersionMatchesCheckTest {

	EquipmentCriteria equipmentCriteria = mock(EquipmentCriteria.class);

	EquipmentVersionMatchesCheck check = new EquipmentVersionMatchesCheck(equipmentCriteria);

	ConstraintValidatorContext context = mock(ConstraintValidatorContext.class);

	@Test
	@DisplayName("今の version と、受け取った version が同じ：守れている")
	void same() {
		when(equipmentCriteria.findById(7L)).thenReturn(equipment(3));
		assertThat(check.isValid(target(7L, 3), context)).isTrue();
	}

	@Test
	@DisplayName("受け取った version が、今より小さい（先に保存された）・大きい：守れていない")
	void different() {
		when(equipmentCriteria.findById(7L)).thenReturn(equipment(3));
		assertThat(check.isValid(target(7L, 2), context)).isFalse();
		assertThat(check.isValid(target(7L, 4), context)).isFalse();
	}

	@Test
	@DisplayName("version が送られていない（null）：守れていない（今の version は null ではない）")
	void versionNull() {
		when(equipmentCriteria.findById(7L)).thenReturn(equipment(0));
		assertThat(check.isValid(target(7L, null), context)).isFalse();
	}

	@Test
	@DisplayName("備品がない・削除済み（findById が null）：このチェックでは見ない（対象があるかは、別のチェックが404にする）")
	void equipmentMissing() {
		when(equipmentCriteria.findById(7L)).thenReturn(null);
		assertThat(check.isValid(target(7L, 3), context)).isTrue();
	}

	@Test
	@DisplayName("対象や ID が null：読まずに、守れている扱い")
	void nullTarget() {
		assertThat(check.isValid(null, context)).isTrue();
		assertThat(check.isValid(target(null, 3), context)).isTrue();
		verifyNoInteractions(equipmentCriteria);
	}

	static Equipment equipment(int version) {
		Equipment equipment = new Equipment();
		equipment.setVersion(version);
		return equipment;
	}

	static EquipmentVersionMatches.Target target(Long id, Integer version) {
		return new EquipmentVersionMatches.Target() {
			@Override
			public Long getId() {
				return id;
			}

			@Override
			public Integer getVersion() {
				return version;
			}
		};
	}
}

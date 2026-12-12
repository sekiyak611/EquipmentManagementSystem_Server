package jp.co.highjunk.equipment.api.equipment.management.delete.item.validator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.WarningException;

/**
 * C-05 の業務チェック（EquipmentManagementDeleteItemValidator#validateWarning。詳細設計 equipment/management/C-05_備品を削除する.md の5章 No.1〜3・6章 No.3〜4）のテスト。
 * 警告のコードは、メッセージ一覧 3章（S-08）のとおり：廃棄は W00088、不明は W00089。DB は使わない。
 * 警告の文が画面に返るところまでは EquipmentManagementDeleteItemApiTest。
 */
@DisplayName("C-05 EquipmentManagementDeleteItemValidator（廃棄・不明の警告）")
class EquipmentManagementDeleteItemValidatorTest {

	EquipmentManagementDeleteItemValidator validator = new EquipmentManagementDeleteItemValidator();

	@Test
	@DisplayName("管理中：warningConfirmed が false でも、警告を出さない（確かめずにそのまま削除する）")
	void managedHasNoWarning() {
		assertThatCode(() -> validator.validateWarning(new EquipmentManagementDeleteItemValidatorDto(EquipmentStatus.MANAGED, false)))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("廃棄で warningConfirmed が false：W00088 の警告を1つだけ投げる")
	void disposedWarns() {
		assertThatThrownBy(() -> validator.validateWarning(new EquipmentManagementDeleteItemValidatorDto(EquipmentStatus.DISPOSED, false)))
				.isInstanceOfSatisfying(WarningException.class, e -> assertThat(e.getCodes()).containsExactly("W00088"));
	}

	@Test
	@DisplayName("不明で warningConfirmed が false：W00089 の警告を1つだけ投げる")
	void missingWarns() {
		assertThatThrownBy(() -> validator.validateWarning(new EquipmentManagementDeleteItemValidatorDto(EquipmentStatus.MISSING, false)))
				.isInstanceOfSatisfying(WarningException.class, e -> assertThat(e.getCodes()).containsExactly("W00089"));
	}

	@ParameterizedTest(name = "管理状態 {0}")
	@EnumSource(EquipmentStatus.class)
	@DisplayName("warningConfirmed が true：どの管理状態でも、警告を出さずに戻る（警告を見たあとの呼び出し）")
	void confirmedHasNoWarning(EquipmentStatus status) {
		assertThatCode(() -> validator.validateWarning(new EquipmentManagementDeleteItemValidatorDto(status, true)))
				.doesNotThrowAnyException();
	}
}

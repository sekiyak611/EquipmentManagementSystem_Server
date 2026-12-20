package jp.co.highjunk.equipment.api.user.entry.item.validator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * G-03 の業務チェック（詳細設計 user/G-03_ユーザを登録する.md の5章 No.4・6章 No.12）のテスト。
 * 権限を選べる人（PERMISSION_MANAGE を持つ人）だけ、roleId が要る。データベースは使わない。
 */
@DisplayName("UserEntryItemValidator")
class UserEntryItemValidatorTest {

	UserEntryItemValidator validator = new UserEntryItemValidator();

	@Test
	@DisplayName("権限を選べる人が roleId を入れていない：FieldErrorException（roleId「権限を選んでください」）")
	void roleManagerWithoutRoleId() {
		assertThatThrownBy(() -> validator.validateError(new UserEntryItemValidatorDto(true, null)))
				.isInstanceOfSatisfying(FieldErrorException.class, e -> {
					assertThat(e.getErrors()).hasSize(1);
					assertThat(e.getErrors().get(0).field()).isEqualTo("roleId");
					assertThat(e.getErrors().get(0).message()).isEqualTo("権限を選んでください");
				});
	}

	@Test
	@DisplayName("権限を選べる人が roleId を入れている：何も起きない（権限が存在するかは、このチェックではなく ServiceInDto のチェックが確かめる）")
	void roleManagerWithRoleId() {
		assertThatCode(() -> validator.validateError(new UserEntryItemValidatorDto(true, 1L))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("権限を選べない人：roleId がなくても誤りにしない（一般社員の権限が付くため）")
	void notRoleManagerWithoutRoleId() {
		assertThatCode(() -> validator.validateError(new UserEntryItemValidatorDto(false, null))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("権限を選べない人が roleId を入れていても、このチェックは誤りにしない（403 にするのは @PreAuthorize）")
	void notRoleManagerWithRoleId() {
		assertThatCode(() -> validator.validateError(new UserEntryItemValidatorDto(false, 2L))).doesNotThrowAnyException();
	}
}

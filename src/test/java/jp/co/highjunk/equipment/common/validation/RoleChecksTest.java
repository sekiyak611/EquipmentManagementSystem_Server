package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 権限のチェック（RoleNameNotDuplicated・RoleChecks・RoleVersionMatches・PermissionManagerRemains・RoleNotDefault・RoleNotInUse）のテスト。
 * 期待する結果の根拠は、詳細設計 role/H-03_権限を作る.md・H-04_権限を変える.md・H-05_権限を消す.md の5章・6章、画面設計 20章の文、
 * データ設計 2章・5.2。
 * ServiceInDtoChecker 経由で、DB を使って確かめる。書き込みは、テストが終わるたびに元に戻す（@Transactional）。
 * 最初からある権限：総務（id 1）・一般社員（id 2）。
 */
@SpringBootTest
@Transactional
@DisplayName("権限のチェック（common.validation）")
class RoleChecksTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 25, 10, 0, 0);

	@Autowired
	ServiceInDtoChecker checker;

	@Autowired
	ErrorMessages errorMessages;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	@DisplayName("まだ使われていない名前：守れている（何も起きない）")
	void unused() {
		assertThatCode(() -> checker.check(new NameDto(null, "経理"))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("使われている名前：入力欄 name のエラー（400）。コード E00058 の文は「この名前はすでに使われています」")
	void duplicated() {
		assertThatThrownBy(() -> checker.check(new NameDto(null, "総務")))
				.isInstanceOfSatisfying(FieldErrorException.class, e -> {
					assertThat(e.getStatus().value()).isEqualTo(400);
					assertThat(e.getErrors()).containsExactly(ErrorItem.ofField("name", "E00058"));
				});
		assertThat(errorMessages.get("E00058")).isEqualTo("この名前はすでに使われています");
	}

	@Test
	@DisplayName("自分の名前は重なりに数えない。ほかの権限の名前は数える")
	void excludeSelf() {
		assertThatCode(() -> checker.check(new NameDto(1L, "総務"))).doesNotThrowAnyException();
		assertThatThrownBy(() -> checker.check(new NameDto(1L, "一般社員"))).isInstanceOf(FieldErrorException.class);
	}

	@Test
	@DisplayName("削除済みの権限の名前は使い直せる")
	void deletedCanBeReused() {
		insertRole("削除済み", NOW);

		assertThatCode(() -> checker.check(new NameDto(null, "削除済み"))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("大文字と小文字、ひらがなとカタカナは別の名前")
	void caseAndKanaSensitive() {
		insertRole("Sales", null);
		insertRole("けいり", null);

		assertThatCode(() -> checker.check(new NameDto(null, "sales"))).doesNotThrowAnyException();
		assertThatCode(() -> checker.check(new NameDto(null, "ケイリ"))).doesNotThrowAnyException();
		assertThatThrownBy(() -> checker.check(new NameDto(null, "Sales"))).isInstanceOf(FieldErrorException.class);
	}

	@Test
	@DisplayName("null は確かめない（守れている扱い）")
	void nullIsSkipped() {
		assertThatCode(() -> checker.check(new NameDto(null, null))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("本物の重複禁止の例外（同じ名前で2回 INSERT）：入力欄 name のエラーに変える")
	void realDuplicateKey() {
		insertRole("経理", null);
		DuplicateKeyException thrown = catchDuplicateKey(() -> insertRole("経理", null));

		assertThat(RoleChecks.duplicateKeyToFieldError(thrown)).isInstanceOfSatisfying(FieldErrorException.class,
				e -> assertThat(e.getErrors()).containsExactly(ErrorItem.ofField("name", "E00058")));
	}

	@Test
	@DisplayName("見分けられない重複禁止（ほかのテーブルなど）：受け取った例外をそのまま返す（500 になる）")
	void unknownDuplicateKey() {
		DuplicateKeyException original = new DuplicateKeyException(
				"Duplicate entry 'x' for key 'categories.uk_categories_name_active'");

		assertThat(RoleChecks.duplicateKeyToFieldError(original)).isSameAs(original);
	}

	@Test
	@DisplayName("version が違う：409 のコード E00075（権限を管理できる人の確かめより先）。文はメッセージ一覧のとおり")
	void versionMismatch() {
		assertThatThrownBy(() -> checker.check(new UpdateDto(1L, 99, List.of(PermissionCode.LOAN_SELF))))
				.isInstanceOf(ConflictException.class).hasMessage("E00075");
		assertThat(errorMessages.get("E00075"))
				.isEqualTo("ほかの人が先にこの権限を更新しました。画面を開き直して、最新の内容を確かめてください。");
	}

	@Test
	@DisplayName("「権限を管理する」を持つ唯一の権限（総務）から外す：決まりに合わない操作（400）のコード E00074")
	void lastManagerRole() {
		assertThatThrownBy(() -> checker.check(new UpdateDto(1L, 0, List.of(PermissionCode.LOAN_SELF))))
				.isInstanceOf(BusinessRuleException.class).hasMessage("E00074");
		assertThat(errorMessages.get("E00074")).isEqualTo("権限を管理できる人がいなくなるため保存できません");
	}

	@Test
	@DisplayName("version が同じで、「権限を管理する」を残す：守れている")
	void updateAllowed() {
		assertThatCode(() -> checker.check(new UpdateDto(1L, 0, List.of(PermissionCode.PERMISSION_MANAGE))))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("消せる権限（一般社員でなく、使っている人がいない）：守れている")
	void deletable() {
		insertRole("経理", null);

		assertThatCode(() -> checker.check(new DeleteDto(roleId("経理")))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("ない権限・削除済みの権限：404")
	void deleteMissing() {
		insertRole("削除済み", NOW);

		assertThatThrownBy(() -> checker.check(new DeleteDto(999_999_999L))).isInstanceOf(NotFoundException.class);
		assertThatThrownBy(() -> checker.check(new DeleteDto(roleId("削除済み")))).isInstanceOf(NotFoundException.class);
	}

	@Test
	@DisplayName("一般社員の権限：使っている人がいても、「一般社員の権限は削除できません」のコード E00073（400）")
	void deleteDefaultRole() {
		insertUser(2L, "staff@example.com", null);

		assertThatThrownBy(() -> checker.check(new DeleteDto(2L)))
				.isInstanceOf(BusinessRuleException.class).hasMessage("E00073");
		assertThat(errorMessages.get("E00073")).isEqualTo("一般社員の権限は削除できません");
	}

	@Test
	@DisplayName("使っている人がいる：人数の入った文（400）。ロック中の人は数え、削除済みのユーザは数えない")
	void deleteUsedRole() {
		insertRole("経理", null);
		long id = roleId("経理");
		insertUser(id, "locked@example.com", null);
		jdbc.update("UPDATE users SET locked_at = ? WHERE email = 'locked@example.com'", NOW);
		insertUser(id, "active@example.com", null);
		insertUser(id, "gone@example.com", NOW);

		assertThatThrownBy(() -> checker.check(new DeleteDto(id)))
				.isInstanceOf(BusinessRuleException.class)
				.hasMessage("この権限を使っている人がいるため削除できません（2人）");
		// 返すときに、もう一度コードとして引いても、文は変わらない
		assertThat(errorMessages.get("この権限を使っている人がいるため削除できません（2人）"))
				.isEqualTo("この権限を使っている人がいるため削除できません（2人）");
	}

	@Test
	@DisplayName("使っている人が、削除済みのユーザだけ：守れている")
	void deleteRoleUsedOnlyByDeletedUser() {
		insertRole("経理", null);
		insertUser(roleId("経理"), "gone@example.com", NOW);

		assertThatCode(() -> checker.check(new DeleteDto(roleId("経理")))).doesNotThrowAnyException();
	}

	private long roleId(String name) {
		return jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", Long.class, name);
	}

	private void insertUser(long roleId, String email, LocalDateTime deletedAt) {
		// ユーザID（user_code）は必須で、重ならない値にする
		String userCode = "H5" + email.substring(0, 4);
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, deleted_at, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, ?, ?, ?)", userCode, "テスト", email, roleId, deletedAt, NOW, NOW);
	}

	private static DuplicateKeyException catchDuplicateKey(Runnable action) {
		try {
			action.run();
		} catch (DuplicateKeyException e) {
			return e;
		}
		throw new AssertionError("重複禁止に当たるはずの INSERT が、通ってしまった");
	}

	private void insertRole(String name, LocalDateTime deletedAt) {
		jdbc.update("INSERT INTO roles (name, is_default, deleted_at, created_at, updated_at) VALUES (?, FALSE, ?, ?, ?)",
				name, deletedAt, NOW, NOW);
	}

	@RoleVersionMatches(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.Conflict.class)
	@PermissionManagerRemains(payload = ServiceErrorType.BusinessRule.class)
	@Getter
	@AllArgsConstructor
	static class UpdateDto implements RoleVersionMatches.Target, PermissionManagerRemains.Target {

		private Long id;

		private Integer version;

		private List<PermissionCode> permissionCodes;
	}

	@Getter
	@AllArgsConstructor
	static class DeleteDto {

		@RoleExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
		@RoleNotDefault(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.BusinessRule.class)
		@RoleNotInUse(payload = ServiceErrorType.BusinessRule.class)
		private Long id;
	}

	@RoleNameNotDuplicated
	@Getter
	@AllArgsConstructor
	static class NameDto implements RoleNameNotDuplicated.Target {

		private Long id;

		private String name;
	}
}

package jp.co.highjunk.equipment.api.role.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemService;
import jp.co.highjunk.equipment.api.role.entry.item.service.RoleEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;

/**
 * H-03 の、途中で失敗したときの動き（詳細設計 role/H-03_権限を作る.md の8章）のテスト。
 * 「権限を足したあとに失敗したら、足した権限も元に戻る」ことを確かめるので、@Transactional を付けず、最後に消す。
 */
@SpringBootTest
@DisplayName("H-03 権限を作る：途中で失敗したとき")
class RoleEntryItemFailureTest {

	static final String NAME = "H3FAIL";

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RoleEntryItemService service;

	@MockitoSpyBean
	RolePermissionCriteria rolePermissionCriteria;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	@AfterEach
	void cleanUp() {
		List<Long> ids = jdbc.queryForList("SELECT id FROM roles WHERE name = ?", Long.class, NAME);
		for (Long id : ids) {
			jdbc.update("DELETE FROM role_permissions WHERE role_id = ?", id);
			jdbc.update("DELETE FROM roles WHERE id = ?", id);
		}
	}

	@Test
	@DisplayName("権限項目を足すところで失敗した：足した権限も元に戻る（1つのまとまり）")
	void rollsBackWhenPermissionInsertFails() {
		doThrow(new IllegalStateException("権限項目の追加の失敗")).when(rolePermissionCriteria).insertAll(anyList());
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);

		assertThatThrownBy(() -> service
				.entry(new RoleEntryItemServiceInDto(NAME, List.of(PermissionCode.LOAN_SELF), userId)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("権限項目の追加の失敗");

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE name = ?", Long.class, NAME)).isZero();
	}

	@Test
	@DisplayName("順番の行にする一般社員の権限が見つからない：状態の不整合（500 になる例外）で、何も足さない（4章の6）")
	void failsWhenDefaultRoleNotFound() {
		doReturn(null).when(roleCriteria).findDefault();

		assertFailsWithoutAddingRole();
	}

	@Test
	@DisplayName("順番の行が、押さえる直前に無くなっていた：状態の不整合（500 になる例外）で、何も足さない（4章の6）")
	void failsWhenDefaultRoleCannotBeLocked() {
		doReturn(null).when(roleCriteria).findIdByIdForShare(anyLong());

		assertFailsWithoutAddingRole();
	}

	private void assertFailsWithoutAddingRole() {
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);

		assertThatThrownBy(() -> service
				.entry(new RoleEntryItemServiceInDto(NAME, List.of(PermissionCode.LOAN_SELF), userId)))
				.isInstanceOf(IllegalStateException.class);

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE name = ?", Long.class, NAME)).isZero();
	}
}

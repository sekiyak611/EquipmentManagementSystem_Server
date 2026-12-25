package jp.co.highjunk.equipment.api.role.update.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;

import java.util.List;
import java.util.Map;

import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemService;
import jp.co.highjunk.equipment.api.role.update.item.service.RoleUpdateItemServiceInDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * H-04 の、途中で失敗したときの動き（詳細設計 role/H-04_権限を変える.md の8章）のテスト。
 * 「名前を変え、権限項目を消したあとに失敗したら、全部元に戻る」ことを確かめるので、@Transactional を付けず、最後に消す。
 */
@SpringBootTest
@DisplayName("H-04 権限を変える：途中で失敗したとき")
class RoleUpdateItemFailureTest {

	static final String NAME = "H4FAIL";

	static final String NEW_NAME = "H4FAIL後";

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	RoleUpdateItemService service;

	@MockitoSpyBean
	RolePermissionCriteria rolePermissionCriteria;

	@AfterEach
	void cleanUp() {
		for (Long id : jdbc.queryForList("SELECT id FROM roles WHERE name IN (?, ?)", Long.class, NAME, NEW_NAME)) {
			jdbc.update("DELETE FROM role_permissions WHERE role_id = ?", id);
			jdbc.update("DELETE FROM roles WHERE id = ?", id);
		}
	}

	@Test
	@DisplayName("権限項目を足すところで失敗した：名前・version・消した権限項目も元に戻る（1つのまとまり）")
	void rollsBackWhenPermissionInsertFails() {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())", NAME);
		long id = jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", Long.class, NAME);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'EQUIPMENT_VIEW')", id);
		long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
		doThrow(new IllegalStateException("権限項目の追加の失敗")).when(rolePermissionCriteria).insertAll(anyList());

		assertThatThrownBy(() -> service.update(
				new RoleUpdateItemServiceInDto(id, NEW_NAME, List.of(PermissionCode.LOAN_SELF), 0, userId)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("権限項目の追加の失敗");

		Map<String, Object> row = jdbc.queryForMap("SELECT name, version FROM roles WHERE id = ?", id);
		assertThat(row).containsEntry("name", NAME).containsEntry("version", 0);
		assertThat(jdbc.queryForList("SELECT permission_code FROM role_permissions WHERE role_id = ?", String.class, id))
				.containsExactly("EQUIPMENT_VIEW");
	}
}

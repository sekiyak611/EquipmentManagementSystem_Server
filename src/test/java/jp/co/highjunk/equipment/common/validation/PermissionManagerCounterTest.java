package jp.co.highjunk.equipment.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.custom.RoleUserCount;

/**
 * PermissionManagerCounter（「権限を管理する」を持つ人を数える部品）のテスト。DB は使わず、Criteria を偽物にする。
 */
@DisplayName("PermissionManagerCounter（権限を管理する人の数え方）")
class PermissionManagerCounterTest {

	static final String MANAGE = "PERMISSION_MANAGE";

	RolePermissionCriteria rolePermissionCriteria = mock(RolePermissionCriteria.class);

	UserCriteria userCriteria = mock(UserCriteria.class);

	PermissionManagerCounter counter = new PermissionManagerCounter(rolePermissionCriteria, userCriteria);

	@Test
	@DisplayName("「権限を管理する」を持つ権限の分だけの人数を返す。持たない権限の人は数えない。人のいない権限は出ない")
	void countsOnlyManagerRoles() {
		when(rolePermissionCriteria.listRoleIdsByPermissionCode(MANAGE)).thenReturn(List.of(1L, 3L, 4L));
		List<RoleUserCount> users = List.of(count(1L, 2L), count(2L, 5L), count(3L, 1L));
		when(userCriteria.countGroupByRoleId()).thenReturn(users);

		assertThat(counter.countByRole()).isEqualTo(Map.of(1L, 2L, 3L, 1L));
	}

	@Test
	@DisplayName("「権限を管理する」を持つ権限がなければ、空")
	void noManagerRole() {
		when(rolePermissionCriteria.listRoleIdsByPermissionCode(MANAGE)).thenReturn(List.of());
		List<RoleUserCount> users = List.of(count(2L, 5L));
		when(userCriteria.countGroupByRoleId()).thenReturn(users);

		assertThat(counter.countByRole()).isEmpty();
	}

	static RoleUserCount count(long roleId, long userCount) {
		RoleUserCount count = new RoleUserCount();
		count.setRoleId(roleId);
		count.setUserCount(userCount);
		return count;
	}
}

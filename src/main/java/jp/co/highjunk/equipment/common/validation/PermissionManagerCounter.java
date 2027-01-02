package jp.co.highjunk.equipment.common.validation;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.custom.RoleUserCount;
import lombok.RequiredArgsConstructor;

/**
 * 「権限を管理する」（PERMISSION_MANAGE）を持つ人を数える部品（機能一覧 8章の4。詳細設計 user/G-05_ユーザを削除する.md の6章）。
 * 権限を変える（H-04）・ユーザを削除する（G-05）・ユーザの権限を変える（G-04）で、数え方を1つにする。
 * 数えるのは、削除されていないユーザ全員（ロック中の人・パスワードをまだ決めていない人も）。
 *
 * <p>読むだけで、行は押さえない。同時の変更で0人になるのを防ぐには、呼ぶ側が、順番の行を押さえ、
 * READ_COMMITTED で確かめる（各 API の詳細設計の8章）。
 */
@Component
@RequiredArgsConstructor
public class PermissionManagerCounter {

	private final RolePermissionCriteria rolePermissionCriteria;

	private final UserCriteria userCriteria;

	/** 「権限を管理する」を持つ権限ごとの、ユーザの数（権限のID → 人数）。人のいない権限は出ない。 */
	public Map<Long, Long> countByRole() {
		Set<Long> roleIds = new HashSet<>(rolePermissionCriteria
				.listRoleIdsByPermissionCode(PermissionCode.PERMISSION_MANAGE.name()));
		// countGroupByRoleId には、人のいる権限だけが出る
		return userCriteria.countGroupByRoleId().stream()
				.filter(count -> roleIds.contains(count.getRoleId()))
				.collect(Collectors.toMap(RoleUserCount::getRoleId, RoleUserCount::getUserCount));
	}
}

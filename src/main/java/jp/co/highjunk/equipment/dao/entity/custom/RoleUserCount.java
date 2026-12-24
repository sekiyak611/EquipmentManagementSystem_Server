package jp.co.highjunk.equipment.dao.entity.custom;

import lombok.Getter;
import lombok.Setter;

/**
 * 権限ごとのユーザの数（UserCustomMapper#countGroupByRoleId で数えた結果の1行）。
 * テーブルの1行ではないので、MyBatis Generator は作らない。手で書く Mapper の結果の形は dao.entity.custom に置く（CLAUDE.md 4.1）。
 */
@Getter
@Setter
public class RoleUserCount {

	/** 権限のID（users.role_id） */
	private Long roleId;

	/** 削除されていないユーザの数 */
	private Long userCount;
}

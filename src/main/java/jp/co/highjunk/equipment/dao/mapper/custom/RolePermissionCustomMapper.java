package jp.co.highjunk.equipment.dao.mapper.custom;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import jp.co.highjunk.equipment.dao.entity.RolePermission;

/**
 * role_permissions の、MyBatis Generator では作れない SQL（手で書く Mapper。CLAUDE.md 4.1・5章）。
 * SQL は src/main/resources/jp/co/highjunk/equipment/dao/mapper/custom/RolePermissionCustomMapper.xml に書く。
 */
@Mapper
public interface RolePermissionCustomMapper {

	/**
	 * 権限と権限項目の対応を、1回の SQL でまとめて足す（H-03 の7章 No.3）。
	 * MyBatis Generator の Mapper には複数行の INSERT がないので、手で書く。
	 *
	 * @param rows 足す行（1件以上）
	 * @return 足した行の数
	 */
	int insertList(@Param("rows") List<RolePermission> rows);
}

package jp.co.highjunk.equipment.dao.mapper.custom;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * roles の、MyBatis Generator では作れない SQL（手で書く Mapper。CLAUDE.md 4.1・5章）。
 * SQL は src/main/resources/jp/co/highjunk/equipment/dao/mapper/custom/RoleCustomMapper.xml に書く。
 */
@Mapper
public interface RoleCustomMapper {

	/**
	 * 削除されていない権限の行を、まとまり（トランザクション）が終わるまで押さえる（FOR UPDATE）。なければ null。
	 * Example では FOR UPDATE を書けないので、手で書く。
	 */
	Long selectIdForUpdate(@Param("id") long id);

	/**
	 * 削除されていない権限の行を、まとまり（トランザクション）が終わるまで共有で押さえる（FOR SHARE）。なければ null。
	 * Example では FOR SHARE を書けないので、手で書く。
	 */
	Long selectIdForShare(@Param("id") long id);
}

package jp.co.highjunk.equipment.dao.mapper.custom;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.custom.LoanSearchCondition;

/**
 * loans の、MyBatis Generator では作れない SQL（手で書く Mapper。CLAUDE.md 4.1・5章）。
 * SQL は src/main/resources/jp/co/highjunk/equipment/dao/mapper/custom/LoanCustomMapper.xml に書く。
 */
@Mapper
public interface LoanCustomMapper {

	/**
	 * 取り消されていない貸出履歴を1つ読み、行を押さえる（FOR UPDATE）。確かめてから書き換えるまでの間に、ほかの人に変えられないようにする
	 * （B-03 の8章。詳細設計 common.md 3.20）。ない・取り消し済みなら null。Example では FOR UPDATE を書けないので、手で書く。
	 */
	Loan selectByIdForUpdate(@Param("id") long id);

	/**
	 * 備品1件の貸出履歴を、取り消されていないものだけ、貸出日の新しい順（同じ日は貸出履歴のIDの大きい順）に、先頭から limit 件読む
	 * （C-02 の貸出履歴の最新5件。詳細設計 equipment/management/C-02_備品1件を返す.md の7章）。Example では LIMIT を書けないので、手で書く。
	 */
	List<Loan> selectLatestByEquipmentId(@Param("equipmentId") long equipmentId, @Param("limit") int limit);

	/**
	 * 条件に合う、取り消されていない貸出履歴の数（D-01 の7章）。
	 * 備品・借用者のIDの IN と、貸出日の期間、状態の組み合わせは Example では書けないので、手で書く。
	 * equipmentIds・userIds が空（null ではない）のときは呼ばないこと（IN () が壊れる。LoanCriteria が先に止める）。
	 */
	long countBySearch(LoanSearchCondition condition);

	/**
	 * 条件に合う、取り消されていない貸出履歴を、貸出日の新しい順（同じ日は貸出履歴のIDの大きい順）に、offset 件を飛ばして limit 件まで読む（D-01 の7章）。
	 * Example では LIMIT・OFFSET を書けないので、手で書く。
	 */
	List<Loan> selectBySearch(LoanSearchCondition condition);
}

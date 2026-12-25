package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.RoleExample;
import jp.co.highjunk.equipment.dao.mapper.custom.RoleCustomMapper;
import jp.co.highjunk.equipment.dao.mapper.RoleMapper;
import lombok.RequiredArgsConstructor;

/**
 * roles（権限）の DB の読み書き（詳細設計 criteria.md 4.6、common.md 3.22）。
 * deleted_at がある表。名前に IncludingDeleted があるものは、削除済みの行も読む（今のとおり）。
 * @Transactional は付けない。業務の例外も投げない。
 */
@Component
@RequiredArgsConstructor
public class RoleCriteria {

	private final RoleMapper roleMapper;

	private final RoleCustomMapper roleCustomMapper;

	/** 権限を1件読む。<strong>削除済みも読む</strong>（今のとおり）。ない（行がない）なら null。 */
	public Role findByIdIncludingDeleted(long id) {
		return roleMapper.selectByPrimaryKey(id);
	}

	/** 削除されていない権限を1件読む。ない・削除済みなら null。 */
	public Role findById(long id) {
		RoleExample example = new RoleExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		List<Role> rows = roleMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** 削除されていない権限があるか。 */
	public boolean existsById(long id) {
		RoleExample example = new RoleExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return roleMapper.countByExample(example) > 0;
	}

	/**
	 * 一般社員の権限（is_default が true の、削除されていない権限）を1件読む（G-03。権限を選べない人が登録したときに付ける）。
	 * is_default が true になれるのは1行だけ（データ設計 5.2）。ない（初期データが壊れている）なら null。
	 */
	public Role findDefault() {
		RoleExample example = new RoleExample();
		example.createCriteria().andIsDefaultEqualTo(true).andDeletedAtIsNull();
		List<Role> rows = roleMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** ID で、権限をまとめて読む。<strong>削除済みも読む</strong>（G-01 の7章）。ids が空なら、SQL を出さず空を返す。 */
	public List<Role> listByIdsIncludingDeleted(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		RoleExample example = new RoleExample();
		example.createCriteria().andIdIn(List.copyOf(ids));
		return roleMapper.selectByExample(example);
	}

	/** 削除されていない権限を全件、ID の順に読む（H-01）。 */
	public List<Role> listAllOrdered() {
		RoleExample example = new RoleExample();
		example.createCriteria().andDeletedAtIsNull();
		example.setOrderByClause("`id`");
		return roleMapper.selectByExample(example);
	}

	/**
	 * 削除されていない権限に、同じ名前があるか（H-03）。excludeId が null でなければ、その権限は数えない（自分を除く）。
	 */
	public boolean existsByName(String name, Long excludeId) {
		RoleExample example = new RoleExample();
		RoleExample.Criteria criteria = example.createCriteria().andNameEqualTo(name).andDeletedAtIsNull();
		if (excludeId != null) {
			criteria.andIdNotEqualTo(excludeId);
		}
		return roleMapper.countByExample(example) > 0;
	}

	/**
	 * 権限を1行足す（H-03）。version は入れず、テーブルの初期値（0）にする（null の列は入れない）。
	 * 同じ名前があると、DuplicateKeyException をそのまま通す。
	 *
	 * @return 書き換えた件数（row に、作った id が入る）
	 */
	public int insert(Role row) {
		return roleMapper.insertSelective(row);
	}

	/** 削除されていない権限の行を押さえる（FOR UPDATE。まとまりが終わるまで）。ない・削除済みなら null。 */
	public Long findIdByIdForUpdate(long id) {
		return roleCustomMapper.selectIdForUpdate(id);
	}

	/**
	 * 削除されていない権限の行を共有で押さえる（FOR SHARE。まとまりが終わるまで。G-03）。ない・削除済みなら null。
	 * 押さえている間は、ほかの処理がその権限を削除・変更できない。
	 */
	public Long findIdByIdForShare(long id) {
		return roleCustomMapper.selectIdForShare(id);
	}

	/**
	 * version が同じで、削除されていない権限を書き換える（H-04。楽観ロック）。
	 * row は、読んだ行の、変える列だけを書き換えたもの。同じ名前があると、DuplicateKeyException をそのまま通す。
	 *
	 * @return 書き換えた件数（0 なら、呼ぶ側が 409）
	 */
	public int updateByIdAndVersion(long id, int version, Role row) {
		RoleExample example = new RoleExample();
		example.createCriteria().andIdEqualTo(id).andVersionEqualTo(version).andDeletedAtIsNull();
		return roleMapper.updateByExample(row, example);
	}

	/**
	 * 削除されていない権限を論理削除する（H-05）。version は新しい値を呼ぶ側が渡す。
	 *
	 * @return 書き換えた件数（0 なら、呼ぶ側が NotFoundException）
	 */
	public int markDeleted(long id, Long updatedBy, int version, LocalDateTime now) {
		Role row = new Role();
		row.setDeletedAt(now);
		row.setUpdatedAt(now);
		row.setUpdatedBy(updatedBy);
		row.setVersion(version);
		RoleExample example = new RoleExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return roleMapper.updateByExampleSelective(row, example);
	}
}

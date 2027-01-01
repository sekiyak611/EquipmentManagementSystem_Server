package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.Category;
import jp.co.highjunk.equipment.dao.entity.CategoryExample;
import jp.co.highjunk.equipment.dao.mapper.CategoryMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.CategoryCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * categories（備品の種別）の DB の読み書き（詳細設計 criteria.md 4.3、common.md 3.22）。
 * deleted_at がある表なので、名前に IncludingDeleted がないものは、削除されていない行（deleted_at IS NULL）だけを対象にする。
 * @Transactional は付けない（呼ぶ側のまとまりの中で動く）。業務の例外も投げない（0件・null を返す）。
 * DuplicateKeyException などの DB の例外は、そのまま呼ぶ側へ通す。
 */
@Component
@RequiredArgsConstructor
public class CategoryCriteria {

	/** 頭文字のある種別を先に頭文字の順、頭文字のないものを後ろに名前の順（画面設計 16章）。initial IS NULL は、ある行が 0、ない行が 1 */
	private static final String ORDER_BY = "`initial` IS NULL, `initial`, `name`";

	private final CategoryMapper categoryMapper;

	private final CategoryCustomMapper categoryCustomMapper;

	/** 削除されていない種別を1件読む（行は押さえない）。ない・削除済みなら null。 */
	public Category findById(long id) {
		CategoryExample example = new CategoryExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		List<Category> rows = categoryMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** 削除されていない種別を1件読み、行を押さえる（FOR UPDATE）。ない・削除済みなら null。 */
	public Category findByIdForUpdate(long id) {
		return categoryCustomMapper.selectByIdForUpdate(id);
	}

	/** 削除されていない種別を1件読み、行を共有で押さえる（FOR SHARE。種別を消されないようにする）。ない・削除済みなら null。 */
	public Category findByIdForShare(long id) {
		return categoryCustomMapper.selectByIdForShare(id);
	}

	/** 削除されていない種別があるか（行は押さえない）。 */
	public boolean existsById(long id) {
		CategoryExample example = new CategoryExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return categoryMapper.countByExample(example) > 0;
	}

	/** 同じ名前の、削除されていない種別があるか。excludeId が null でなければ、その ID の種別（自分）を除く。 */
	public boolean existsByName(String name, Long excludeId) {
		CategoryExample example = new CategoryExample();
		CategoryExample.Criteria criteria = example.createCriteria().andNameEqualTo(name).andDeletedAtIsNull();
		if (excludeId != null) {
			criteria.andIdNotEqualTo(excludeId);
		}
		return categoryMapper.countByExample(example) > 0;
	}

	/** 同じ頭文字の、削除されていない種別があるか。excludeId が null でなければ、その ID の種別（自分）を除く。 */
	public boolean existsByInitial(String initial, Long excludeId) {
		CategoryExample example = new CategoryExample();
		CategoryExample.Criteria criteria = example.createCriteria().andInitialEqualTo(initial).andDeletedAtIsNull();
		if (excludeId != null) {
			criteria.andIdNotEqualTo(excludeId);
		}
		return categoryMapper.countByExample(example) > 0;
	}

	/** 削除されていない種別の全部を、頭文字の順（頭文字のないものは最後に名前の順）で読む。 */
	public List<Category> listAllOrdered() {
		CategoryExample example = new CategoryExample();
		example.createCriteria().andDeletedAtIsNull();
		example.setOrderByClause(ORDER_BY);
		return categoryMapper.selectByExample(example);
	}

	/**
	 * 削除されていない種別の全部を、ID の順で読む。
	 * 同じまとまりの中で {@link #listAllOrdered()} のあとに読み直すときに使う（I-02）。
	 * SQL が同じだと、MyBatis が前に読んだ結果を返すため、並びを変えて別の読みにしている。
	 */
	public List<Category> listAllOrderedById() {
		CategoryExample example = new CategoryExample();
		example.createCriteria().andDeletedAtIsNull();
		example.setOrderByClause("id");
		return categoryMapper.selectByExample(example);
	}

	/**
	 * ID で、種別をまとめて読む。<strong>削除済みも読む</strong>（備品が指していれば、消した種別の名前も出すため）。
	 * ids が空なら、SQL を出さず空を返す。
	 */
	public List<Category> listByIdsIncludingDeleted(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		CategoryExample example = new CategoryExample();
		example.createCriteria().andIdIn(List.copyOf(ids));
		return categoryMapper.selectByExample(example);
	}

	/**
	 * 種別を1行足す。version は入れず、テーブルの初期値（0）にする（null の列は入れない）。
	 * 同じ名前・頭文字があると、DuplicateKeyException をそのまま通す。
	 *
	 * @return 書き換えた件数（row に、作った id が入る）
	 */
	public int insert(Category row) {
		return categoryMapper.insertSelective(row);
	}

	/**
	 * 種別を変える。画面を開いたときの version と同じで、削除されていない行だけを書き換える（楽観ロック）。
	 * 生成列以外の全部の列を書き換えるので、row は、読んだ行の、変える列だけを書き換えたものを渡す。
	 * 同じ名前・頭文字があると、DuplicateKeyException をそのまま通す。
	 *
	 * @param version 画面を開いたときの version（今の値）。row には新しい version を入れておく
	 * @return 書き換えた件数（0 なら、呼ぶ側が 409 にする）
	 */
	public int updateByIdAndVersion(long id, int version, Category row) {
		CategoryExample example = new CategoryExample();
		example.createCriteria().andIdEqualTo(id).andVersionEqualTo(version).andDeletedAtIsNull();
		return categoryMapper.updateByExample(row, example);
	}

	/**
	 * 種別を論理削除する（deleted_at・updated_at に now、updated_by、version を入れる）。
	 *
	 * @param version 新しい version（読んだ今の version に 1 を足した値。呼ぶ側が足して渡す）
	 * @return 書き換えた件数（0 なら、呼ぶ側が NotFoundException にする）
	 */
	public int markDeleted(long id, Long updatedBy, int version, LocalDateTime now) {
		Category row = new Category();
		row.setDeletedAt(now);
		row.setUpdatedAt(now);
		row.setUpdatedBy(updatedBy);
		row.setVersion(version);
		CategoryExample example = new CategoryExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return categoryMapper.updateByExampleSelective(row, example);
	}
}

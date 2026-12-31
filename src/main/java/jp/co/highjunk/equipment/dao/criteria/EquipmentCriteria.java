package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.EquipmentExample;
import jp.co.highjunk.equipment.dao.entity.custom.AvailableEquipmentSearchCondition;
import jp.co.highjunk.equipment.dao.entity.custom.CategoryEquipmentCount;
import jp.co.highjunk.equipment.dao.entity.custom.EquipmentSearchCondition;
import jp.co.highjunk.equipment.dao.mapper.EquipmentMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.EquipmentCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * equipment（備品）の DB の読み書き（詳細設計 criteria.md 4.4、common.md 3.22）。
 * ServiceImpl・チェック用アノテーションなどは、Mapper・Example を直接使わず、このクラスを呼ぶ。
 * Example の Criteria（条件の組み立て）は、このクラスの中だけに書く。
 * deleted_at がある表なので、削除されていない行（deleted_at IS NULL）だけを対象にする。
 * @Transactional は付けない（呼ぶ側の ServiceImpl のまとまりの中で動く）。業務の例外も投げない（0件・null を返す）。
 * DuplicateKeyException などの DB の例外は、そのまま呼ぶ側へ通す。
 */
@Component
@RequiredArgsConstructor
public class EquipmentCriteria {

	private final EquipmentMapper equipmentMapper;

	private final EquipmentCustomMapper equipmentCustomMapper;

	/** 削除されていない備品を1件読む。ない・削除済みなら null。 */
	public Equipment findById(long id) {
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		List<Equipment> rows = equipmentMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/**
	 * 削除されていない備品を1件読み、行を押さえる（FOR UPDATE）。確かめてから書き換えるまでの間に、ほかの人に変えられないようにする。
	 * ない・削除済みなら null。
	 */
	public Equipment findByIdForUpdate(long id) {
		return equipmentCustomMapper.selectByIdForUpdate(id);
	}

	/** 削除されていない備品があるか。 */
	public boolean existsById(long id) {
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return equipmentMapper.countByExample(example) > 0;
	}

	/** 同じ管理番号の、削除されていない備品があるか（C-03）。 */
	public boolean existsByManagementNo(String managementNo) {
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andManagementNoEqualTo(managementNo).andDeletedAtIsNull();
		return equipmentMapper.countByExample(example) > 0;
	}

	/**
	 * 備品を1行足す。version は入れず、テーブルの初期値（0）にする（null の列は入れない）。
	 * 同じ管理番号があると、DuplicateKeyException をそのまま通す。
	 *
	 * @return 書き換えた件数（row に、作った id が入る）
	 */
	public int insert(Equipment row) {
		return equipmentMapper.insertSelective(row);
	}

	/**
	 * 備品を変える（C-04。楽観ロック）。画面を開いたときの version と同じで、削除されていない行だけを変える。
	 * 生成列以外の全部の列を書き換えるので、row は、読んだ行の、変える列だけを書き換えたものを渡す
	 * （メーカーなどを空にする変更もできるよう、null の列も書く）。
	 *
	 * @param version 画面を開いたときの version（今の値）。row には新しい version を入れておく
	 * @return 書き換えた件数（0 なら、呼ぶ側が 409 にする）
	 */
	public int updateByIdAndVersion(long id, int version, Equipment row) {
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdEqualTo(id).andVersionEqualTo(version).andDeletedAtIsNull();
		return equipmentMapper.updateByExample(row, example);
	}

	/** その種別の、削除されていない備品の数（行は押さえない普通の読み方。K-03・K-04）。 */
	public long countByCategoryId(long categoryId) {
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andCategoryIdEqualTo(categoryId).andDeletedAtIsNull();
		return equipmentMapper.countByExample(example);
	}

	/** 種別ごとの、削除されていない備品の数（K-01。1回で全部の種別の分を読む）。 */
	public List<CategoryEquipmentCount> countGroupByCategoryId() {
		return equipmentCustomMapper.countGroupByCategoryId();
	}

	/** ID で、管理中（MANAGED）で削除されていない備品を、まとめて読む。ids が空なら、SQL を出さず空を返す。 */
	public List<Equipment> listManagedByIds(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdIn(List.copyOf(ids)).andStatusEqualTo(EquipmentStatus.MANAGED.name())
				.andDeletedAtIsNull();
		return equipmentMapper.selectByExample(example);
	}

	/**
	 * 管理中（MANAGED）で削除されていない備品のうち、ID が excludedIds にないものを、管理番号の順に読む（E-01）。
	 * excludedIds が空なら、除く条件を付けない（空の IN は SQL の誤りになるため）。
	 */
	public List<Equipment> listManagedExcludingIds(Collection<Long> excludedIds) {
		EquipmentExample example = new EquipmentExample();
		EquipmentExample.Criteria criteria = example.createCriteria()
				.andStatusEqualTo(EquipmentStatus.MANAGED.name()).andDeletedAtIsNull();
		if (!excludedIds.isEmpty()) {
			criteria.andIdNotIn(List.copyOf(excludedIds));
		}
		example.setOrderByClause("management_no ASC, id ASC");
		return equipmentMapper.selectByExample(example);
	}

	/**
	 * 管理番号で、削除されていない備品をまとめて読む（E-02。行は押さえない）。
	 * managementNos が空なら、SQL を出さず空を返す。
	 */
	public List<Equipment> listByManagementNos(Collection<String> managementNos) {
		if (managementNos.isEmpty()) {
			return List.of();
		}
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andManagementNoIn(List.copyOf(managementNos)).andDeletedAtIsNull();
		return equipmentMapper.selectByExample(example);
	}

	/**
	 * ID で、備品をまとめて押さえて読む（FOR UPDATE。主キー＝備品の ID の昇順）。
	 * B-04 の、このまとまりの最初の読みにする（普通の SELECT を前に挟まない。障害 ZPOP-434）。
	 * E-02 は、ID を知るための普通の読みが先で、判断にはここで読んだ値だけを使う（E-02 の8章）。
	 */
	public List<Equipment> listByIdsForUpdate(List<Long> ids) {
		return equipmentCustomMapper.selectByIdsForUpdate(ids);
	}

	/**
	 * 備品を「確認した」にする（last_confirmed_on・version・updated_at に now・updated_by を入れる）。
	 *
	 * @param version 新しい version（読んだ今の version に 1 を足した値。呼ぶ側が足して渡す）
	 * @return 書き換えた件数
	 */
	public int markConfirmed(long id, LocalDate lastConfirmedOn, int version, Long updatedBy, LocalDateTime now) {
		Equipment row = new Equipment();
		row.setLastConfirmedOn(lastConfirmedOn);
		row.setVersion(version);
		row.setUpdatedAt(now);
		row.setUpdatedBy(updatedBy);
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return equipmentMapper.updateByExampleSelective(row, example);
	}

	/** 備品をまとめて「確認した」にする（B-04。SQL の中で version を 1 増やす）。 */
	public int markConfirmedByIds(List<Long> ids, LocalDate lastConfirmedOn, LocalDateTime now, long updatedBy) {
		return equipmentCustomMapper.updateLastConfirmedOnByIds(ids, lastConfirmedOn, now, updatedBy);
	}

	/**
	 * 備品を論理削除する（deleted_at・updated_at に now、updated_by、version を入れる）。
	 *
	 * @param version 新しい version（読んだ今の version に 1 を足した値。呼ぶ側が足して渡す）
	 * @return 書き換えた件数（行を押さえたあとなら 1。0 なら、呼ぶ側が NotFoundException にする）
	 */
	public int markDeleted(long id, Long updatedBy, int version, LocalDateTime now) {
		Equipment row = new Equipment();
		row.setDeletedAt(now);
		row.setUpdatedAt(now);
		row.setUpdatedBy(updatedBy);
		row.setVersion(version);
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return equipmentMapper.updateByExampleSelective(row, example);
	}

	/**
	 * 条件に合う備品の数（C-01）。lentEquipmentIds が空（null ではない）なら、SQL を出さず 0 を返す。
	 */
	public long countBySearch(EquipmentSearchCondition condition) {
		if (condition.getLentEquipmentIds() != null && condition.getLentEquipmentIds().isEmpty()) {
			return 0;
		}
		return equipmentCustomMapper.countBySearch(condition);
	}

	/**
	 * 条件に合う備品（C-01）。lentEquipmentIds が空（null ではない）なら、SQL を出さず空を返す。
	 */
	public List<Equipment> listBySearch(EquipmentSearchCondition condition) {
		if (condition.getLentEquipmentIds() != null && condition.getLentEquipmentIds().isEmpty()) {
			return List.of();
		}
		return equipmentCustomMapper.selectBySearch(condition);
	}

	/**
	 * 管理番号にキーワードを含む備品の ID（D-01）。<strong>削除済みの備品も読む</strong>（履歴に残った備品も探せるように）。
	 * keywordPattern は、呼ぶ側が小文字にして、LIKE の特別な文字を打ち消し、前後に % を付けて作る。
	 */
	public List<Long> listIdsByManagementNoContainingIncludingDeleted(String keywordPattern) {
		return equipmentCustomMapper.selectIdsByManagementNoContaining(keywordPattern);
	}

	/**
	 * ID で、備品をまとめて読む。<strong>削除済みの備品も読む</strong>（履歴の備品の管理番号などを出すため。D-01）。
	 * ids が空なら、SQL を出さず空を返す。
	 */
	public List<Equipment> listByIdsIncludingDeleted(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		EquipmentExample example = new EquipmentExample();
		example.createCriteria().andIdIn(List.copyOf(ids));
		return equipmentMapper.selectByExample(example);
	}

	/** 借りられる（管理中で、貸出中でない）備品の、条件に合う数（B-05）。 */
	public long countAvailableBySearch(AvailableEquipmentSearchCondition condition) {
		return equipmentCustomMapper.countAvailableBySearch(condition);
	}

	/** 借りられる備品を、管理番号の順に、offset 件を飛ばして limit 件まで読む（B-05。id・管理番号・種別・メーカー・モデル・仕様の列だけ入る）。 */
	public List<Equipment> listAvailableBySearch(AvailableEquipmentSearchCondition condition) {
		return equipmentCustomMapper.selectAvailableBySearch(condition);
	}
}

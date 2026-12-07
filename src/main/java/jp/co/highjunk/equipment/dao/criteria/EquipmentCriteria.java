package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.EquipmentExample;
import jp.co.highjunk.equipment.dao.mapper.EquipmentMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.EquipmentCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * equipment（備品）の DB の読み書き（詳細設計 common.md 3.22）。
 * ServiceImpl・チェック用アノテーションなどは、Mapper・Example を直接使わず、このクラスを呼ぶ。
 * Example の Criteria（条件の組み立て）は、このクラスの中だけに書く。
 * deleted_at がある表なので、削除されていない行（deleted_at IS NULL）だけを対象にする。
 * @Transactional は付けない（呼ぶ側の ServiceImpl のまとまりの中で動く）。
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
}

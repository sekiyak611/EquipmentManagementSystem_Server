package jp.co.highjunk.equipment.dao.criteria;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.LoanExample;
import jp.co.highjunk.equipment.dao.mapper.LoanMapper;
import lombok.RequiredArgsConstructor;

/**
 * loans（貸出履歴）の DB の読み書き（詳細設計 common.md 3.22）。
 * ServiceImpl・チェック用アノテーションなどは、Mapper・Example を直接使わず、このクラスを呼ぶ。
 * Example の Criteria（条件の組み立て）は、このクラスの中だけに書く。
 * @Transactional は付けない（呼ぶ側のまとまりの中で動く）。
 */
@Component
@RequiredArgsConstructor
public class LoanCriteria {

	private final LoanMapper loanMapper;

	/**
	 * 1つの備品の、貸出中（返却日が空で、取り消されていない）の貸出履歴の数。
	 * ロックはかけない普通の読み方。貸出を足す側（B-02・C-07）が先に備品の行を FOR UPDATE で押さえるので、
	 * 呼ぶ側が備品の行を押さえたあとなら、数えてから書き換えるまでの間に貸出を足されない（C-05 の8章）。
	 */
	public long countLentByEquipmentId(long equipmentId) {
		LoanExample example = new LoanExample();
		example.createCriteria().andEquipmentIdEqualTo(equipmentId).andReturnedOnIsNull().andDeletedAtIsNull();
		return loanMapper.countByExample(example);
	}
}

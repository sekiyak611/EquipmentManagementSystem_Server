package jp.co.highjunk.equipment.dao.criteria;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.mapper.custom.HealthCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * データベースにつながるかの確かめ（詳細設計 criteria.md 4.7、common.md 3.22）。
 * テーブルを使わない（SELECT 1 だけ）ので、「テーブルごとに1つ」の例外（criteria.md 9章 No.2。人が確かめた）。
 * ServiceImpl が Mapper を直接使わないようにするために置く。@Transactional は付けない。
 */
@Component
@RequiredArgsConstructor
public class HealthCriteria {

	private final HealthCustomMapper healthCustomMapper;

	/**
	 * データベースに SELECT 1 を送る。つながらないときは、DataAccessException をそのまま通す
	 * （呼ぶ側が ServiceUnavailableException にする）。
	 */
	public int ping() {
		return healthCustomMapper.selectOne();
	}
}

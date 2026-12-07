package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDate;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.mapper.HolidayMapper;
import lombok.RequiredArgsConstructor;

/**
 * holidays（祝日）の DB の読み書き（詳細設計 criteria.md 4.7、common.md 3.22）。
 * deleted_at がない表。日付が主キー。@Transactional は付けない。
 */
@Component
@RequiredArgsConstructor
public class HolidayCriteria {

	private final HolidayMapper holidayMapper;

	/** その日が祝日として登録されているか。 */
	public boolean existsByDate(LocalDate date) {
		return holidayMapper.selectByPrimaryKey(date) != null;
	}
}

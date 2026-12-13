package jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.equipment.mine.search.availableitem.model.EquipmentMineSearchAvailableItemRestOutDto;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.custom.AvailableEquipmentSearchCondition;
import lombok.RequiredArgsConstructor;

/**
 * B-05 借りられる備品を探すの業務の処理の中身（詳細設計 equipment/mine/B-05_借りられる備品を探す.md の4・5・7章）。
 * JOIN とサブクエリを使わず、貸出中の貸出履歴を先に読んで備品のIDの一覧にし、備品の SQL の NOT IN に渡す。
 * 種別の名前は、ページの備品を読んだあとで IN でまとめて読み、Java で突き合わせる（CLAUDE.md 5章）。
 * 読むだけなので @Transactional は付けない（8章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentMineSearchAvailableItemServiceImpl implements EquipmentMineSearchAvailableItemService {

	/** 1ページの件数（画面設計 4章、API設計 2.5） */
	static final int PAGE_SIZE = 20;

	private final EquipmentCriteria equipmentCriteria;

	private final LoanCriteria loanCriteria;

	private final CategoryCriteria categoryCriteria;

	@Override
	public EquipmentMineSearchAvailableItemRestOutDto search(EquipmentMineSearchAvailableItemServiceInDto serviceInDto) {
		// 貸出中の貸出履歴の、備品のID（5章の No.3）。貸出中＝返却日が空で、取り消されていない行（データ設計 5.7）
		List<Long> lentEquipmentIds = loanCriteria.listLent().stream().map(Loan::getEquipmentId).distinct().toList();
		AvailableEquipmentSearchCondition condition = new AvailableEquipmentSearchCondition();
		condition.setCategoryId(serviceInDto.getCategoryId());
		condition.setLentEquipmentIds(lentEquipmentIds);
		condition.setKeywordPattern(serviceInDto.getKeywordPattern());
		condition.setLimit(PAGE_SIZE);
		// long で計算する。page が非常に大きくても溢れない（12章の No.5）
		long offset = ((long) serviceInDto.getPage() - 1) * PAGE_SIZE;
		condition.setOffset(offset);

		long totalCount = equipmentCriteria.countAvailableBySearch(condition);
		int totalPages = (int) ((totalCount + PAGE_SIZE - 1) / PAGE_SIZE);
		// 最後のページより後ろは、誤りにせず空にする（備品も種別も読まない）
		if (offset >= totalCount) {
			return new EquipmentMineSearchAvailableItemRestOutDto(List.of(), serviceInDto.getPage(), PAGE_SIZE,
					totalCount, totalPages);
		}
		List<Equipment> rows = equipmentCriteria.listAvailableBySearch(condition);
		// 種別の名前は、削除済みの種別も読む（備品が指していれば名前を出す）
		Map<Long, String> categoryNames = categoryCriteria
				.listByIdsIncludingDeleted(
						rows.stream().map(Equipment::getCategoryId).collect(Collectors.toCollection(LinkedHashSet::new)))
				.stream().collect(Collectors.toMap(Category::getId, Category::getName));
		List<EquipmentMineSearchAvailableItemRestOutDto.Item> items = rows.stream()
				.map(row -> new EquipmentMineSearchAvailableItemRestOutDto.Item(row.getId(), row.getManagementNo(),
						categoryNames.get(row.getCategoryId()), row.getMaker(), row.getModel(), row.getSize(),
						row.getResolution(), row.getHeightAdjustable(), row.getPivot()))
				.toList();
		return new EquipmentMineSearchAvailableItemRestOutDto(items, serviceInDto.getPage(), PAGE_SIZE, totalCount,
				totalPages);
	}
}

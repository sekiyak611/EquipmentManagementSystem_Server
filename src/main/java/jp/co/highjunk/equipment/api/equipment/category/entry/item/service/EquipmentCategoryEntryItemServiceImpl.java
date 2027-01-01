package jp.co.highjunk.equipment.api.equipment.category.entry.item.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.category.entry.item.model.EquipmentCategoryEntryItemRestOutDto;
import jp.co.highjunk.equipment.common.validation.CategoryChecks;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import lombok.RequiredArgsConstructor;

/**
 * K-02 種別を追加するの業務の処理の中身（詳細設計 equipment/category/K-02_種別を追加する.md の4章）。
 * 順番の行を押さえてから、名前・頭文字の確かめと追加までを1つのまとまりにする（8章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentCategoryEntryItemServiceImpl implements EquipmentCategoryEntryItemService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentCategoryEntryItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final CategoryCriteria categoryCriteria;

	private final Clock clock;

	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public EquipmentCategoryEntryItemRestOutDto entry(EquipmentCategoryEntryItemServiceInDto serviceInDto) {
		lockOrderRow();
		serviceInDtoChecker.check(serviceInDto);

		LocalDateTime now = LocalDateTime.now(clock);
		Category category = new Category();
		category.setName(serviceInDto.getName());
		category.setInitial(serviceInDto.getInitial());
		category.setCreatedAt(now);
		category.setCreatedBy(serviceInDto.getLoginUserId());
		category.setUpdatedAt(now);
		category.setUpdatedBy(serviceInDto.getLoginUserId());
		try {
			// version は入れず、テーブルの初期値（0）にする（insertSelective は null の列を入れない）
			categoryCriteria.insert(category);
		} catch (DuplicateKeyException e) {
			// 確かめたあとに、ほかの人が同じ名前・頭文字の種別を足していた（K-02 の8章）
			throw CategoryChecks.duplicateKeyToFieldError(e);
		}
		log.info("種別を追加しました（id={}, name={}, initial={}）", category.getId(), category.getName(),
				category.getInitial());
		return new EquipmentCategoryEntryItemRestOutDto(category.getId(), category.getName(), category.getInitial(), 0,
				0);
	}

	/**
	 * 順番の行（削除されていない種別のうち、ID がいちばん小さい行）を FOR SHARE で押さえる（8章）。備品の取り込み（I-02）が
	 * 種別の行を FOR UPDATE で押さえている間は、何も押さえずに、終わるまで待つ。取り込みの途中で種別が増えないようにするため。
	 * 小さい順に読むのは、待っている間にその行が削除されることがあるため。種別が1件もなければ、何も押さえない。
	 */
	private void lockOrderRow() {
		for (long id : categoryCriteria.listAllOrdered().stream().mapToLong(Category::getId).sorted().toArray()) {
			if (categoryCriteria.findByIdForShare(id) != null) {
				return;
			}
		}
	}
}

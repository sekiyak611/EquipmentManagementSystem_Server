package jp.co.highjunk.equipment.api.equipment.category.delete.item.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import lombok.RequiredArgsConstructor;

/**
 * K-04 種別を消すの業務の処理の中身（詳細設計 equipment/category/K-04_種別を消す.md の4章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentCategoryDeleteItemServiceImpl implements EquipmentCategoryDeleteItemService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentCategoryDeleteItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final CategoryCriteria categoryCriteria;

	private final Clock clock;

	@Override
	@Transactional
	public void delete(EquipmentCategoryDeleteItemServiceInDto serviceInDto) {
		// 種別の行を押さえてから（FOR UPDATE）備品を普通の読み方で数える（ロックなし）ので、確かめから消すまでの間に、その種別の備品を足されない（K-04 の8章）
		serviceInDtoChecker.check(serviceInDto);

		long id = serviceInDto.getId();
		Category category = categoryCriteria.findById(id);
		LocalDateTime now = LocalDateTime.now(clock);
		// 消すときも version を1増やす（K-04 の12章の No.1）
		// 行を押さえているので、0件にはならない。念のため、0件なら見つからない扱いにする
		if (categoryCriteria.markDeleted(id, serviceInDto.getLoginUserId(), category.getVersion() + 1, now) == 0) {
			throw new NotFoundException();
		}
		log.info("種別を削除しました（id={}, name={}）", id, category.getName());
	}
}

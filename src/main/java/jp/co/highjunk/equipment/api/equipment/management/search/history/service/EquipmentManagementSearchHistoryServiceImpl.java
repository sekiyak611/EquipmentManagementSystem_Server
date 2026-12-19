package jp.co.highjunk.equipment.api.equipment.management.search.history.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.search.history.model.EquipmentManagementSearchHistoryRestOutDto;
import jp.co.highjunk.equipment.common.constant.LoanRegisteredBy;
import jp.co.highjunk.equipment.common.text.LikeEscaper;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.User;
import jp.co.highjunk.equipment.dao.entity.custom.LoanSearchCondition;
import lombok.RequiredArgsConstructor;

/**
 * D-01 貸出履歴を探すの業務の処理の中身（詳細設計 equipment/management/D-01_貸出履歴を探す.md の4・5・7・8章）。
 * JOIN とサブクエリを使わず、管理番号・借用者の絞り込みは先にIDを読んで貸出履歴の SQL の IN に渡し、
 * 備品・借用者・種別の名前は、ページの貸出履歴を読んだあとで IN でまとめて読み、Java で突き合わせる（CLAUDE.md 5章）。
 * 数える SQL と読む SQL を同じ時点の記録で読むため、読み取り専用の @Transactional を付ける（8章・12章の No.12）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementSearchHistoryServiceImpl implements EquipmentManagementSearchHistoryService {

	/** 1ページの件数（画面設計 13章、API設計 2.5） */
	static final int PAGE_SIZE = 50;

	private final EquipmentCriteria equipmentCriteria;

	private final UserCriteria userCriteria;

	private final LoanCriteria loanCriteria;

	private final CategoryCriteria categoryCriteria;

	private final Clock clock;

	@Override
	@Transactional(readOnly = true)
	public EquipmentManagementSearchHistoryRestOutDto search(EquipmentManagementSearchHistoryServiceInDto serviceInDto) {
		LoanSearchCondition condition = new LoanSearchCondition();
		condition.setLentFrom(serviceInDto.getLentFrom());
		condition.setLentTo(serviceInDto.getLentTo());
		condition.setReturnedFilter(serviceInDto.getReturnStatus());
		// int のまま掛けると桁あふれするので、long で計算する（12章の No.21）
		condition.setOffset((long) (serviceInDto.getPage() - 1) * PAGE_SIZE);
		condition.setLimit(PAGE_SIZE);

		// 絞り込みの準備：どちらかが 0件なら、貸出履歴の SQL を出さずに、空の結果を返す（4章の 5）
		if (serviceInDto.getManagementNoKeyword() != null) {
			List<Long> equipmentIds = equipmentCriteria.listIdsByManagementNoContainingIncludingDeleted(
					toLikePattern(serviceInDto.getManagementNoKeyword()));
			if (equipmentIds.isEmpty()) {
				return empty(serviceInDto.getPage());
			}
			condition.setEquipmentIds(equipmentIds);
		}
		if (serviceInDto.getBorrowerKeyword() != null) {
			List<Long> userIds = userCriteria.listIdsByNameOrEmailContainingIncludingDeleted(
					toLikePattern(serviceInDto.getBorrowerKeyword()));
			if (userIds.isEmpty()) {
				return empty(serviceInDto.getPage());
			}
			condition.setUserIds(userIds);
		}

		long totalCount = loanCriteria.countBySearch(condition);
		int totalPages = (int) ((totalCount + PAGE_SIZE - 1) / PAGE_SIZE);
		List<Loan> loans = totalCount == 0 ? List.of() : loanCriteria.listBySearch(condition);
		if (loans.isEmpty()) {
			// 0件、または最後のページより後ろ。誤りにせず、items を空にして返す（5章の No.6）
			return new EquipmentManagementSearchHistoryRestOutDto(List.of(), serviceInDto.getPage(), PAGE_SIZE, totalCount,
					totalPages);
		}

		// 備品・借用者・種別の名前：ページの分をまとめて1回ずつ読む（削除済みも読む。4章の 7）
		Map<Long, Equipment> equipmentById = new HashMap<>();
		for (Equipment equipment : equipmentCriteria
				.listByIdsIncludingDeleted(loans.stream().map(Loan::getEquipmentId).distinct().toList())) {
			equipmentById.put(equipment.getId(), equipment);
		}
		Map<Long, String> borrowerNameById = new HashMap<>();
		for (User user : userCriteria
				.listByIdsIncludingDeleted(loans.stream().map(Loan::getUserId).distinct().toList())) {
			borrowerNameById.put(user.getId(), user.getName());
		}
		Map<Long, String> categoryNameById = new HashMap<>();
		for (Category category : categoryCriteria.listByIdsIncludingDeleted(
				equipmentById.values().stream().map(Equipment::getCategoryId).distinct().toList())) {
			categoryNameById.put(category.getId(), category.getName());
		}

		// 今日（日本時間。Clock）：返却予定日を過ぎているかを決める（5章の No.7）
		LocalDate today = LocalDate.now(clock);
		List<EquipmentManagementSearchHistoryRestOutDto.Item> items = loans.stream().map(loan -> {
			Equipment equipment = equipmentById.get(loan.getEquipmentId());
			boolean overdue = loan.getDueOn() != null && loan.getReturnedOn() == null && loan.getDueOn().isBefore(today);
			// 登録した人（created_by）が借用者と同じなら SELF、違う（空を含む）なら ADMIN（12章の No.4）
			LoanRegisteredBy registeredBy = loan.getUserId().equals(loan.getCreatedBy()) ? LoanRegisteredBy.SELF
					: LoanRegisteredBy.ADMIN;
			return new EquipmentManagementSearchHistoryRestOutDto.Item(loan.getId(), loan.getEquipmentId(),
					equipment.getDeletedAt() != null, equipment.getManagementNo(),
					categoryNameById.get(equipment.getCategoryId()), equipment.getMaker(), equipment.getModel(),
					loan.getUserId(), borrowerNameById.get(loan.getUserId()), loan.getLentOn(), loan.getDueOn(),
					loan.getReturnedOn(), loan.getMemo(), overdue, registeredBy, loan.getVersion());
		}).toList();
		return new EquipmentManagementSearchHistoryRestOutDto(items, serviceInDto.getPage(), PAGE_SIZE, totalCount,
				totalPages);
	}

	/** 0件の結果（items は空、page は受け取った値、totalCount と totalPages は 0） */
	private static EquipmentManagementSearchHistoryRestOutDto empty(int page) {
		return new EquipmentManagementSearchHistoryRestOutDto(List.of(), page, PAGE_SIZE, 0, 0);
	}

	/** LIKE の形にする：小文字にして、特別な文字（パーセント・アンダーバー・感嘆符）を打ち消し、前後にパーセントを付ける（4章の 5。criteria.md 2章 No.8） */
	private static String toLikePattern(String keyword) {
		return "%" + LikeEscaper.escape(keyword.toLowerCase(Locale.ROOT)) + "%";
	}
}

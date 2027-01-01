package jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.reminder.search.itemdetails.model.EquipmentReminderSearchItemDetailsRestOutDto;
import jp.co.highjunk.equipment.common.constant.ReminderResult;
import jp.co.highjunk.equipment.common.constant.ReminderResultFilter;
import jp.co.highjunk.equipment.common.text.LikeEscaper;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderLogCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderLogItemCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.ReminderLog;
import jp.co.highjunk.equipment.dao.entity.ReminderLogItem;
import jp.co.highjunk.equipment.dao.entity.User;
import jp.co.highjunk.equipment.dao.entity.custom.ReminderLogSearchCondition;
import lombok.RequiredArgsConstructor;

/**
 * E-04 催促の宛先ごとの記録を探すの業務の処理の中身（詳細設計 equipment/reminder/E-04_催促の宛先ごとの記録を探す.md の4・5・7・8章）。
 * JOIN とサブクエリを使わず、氏名の絞り込みは先にIDを読んで記録の SQL の IN に渡し、
 * 備品の管理番号と宛先の氏名は、ページの記録を読んだあとで IN でまとめて読み、Java で突き合わせる（CLAUDE.md 5章）。
 * 数える SQL と読む SQL を同じ時点の記録で読むため、読み取り専用の @Transactional を付ける（8章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentReminderSearchItemDetailsServiceImpl implements EquipmentReminderSearchItemDetailsService {

	/** 1ページの件数（画面設計 15章、API設計 2.5） */
	static final int PAGE_SIZE = 50;

	private final ReminderLogCriteria reminderLogCriteria;

	private final ReminderLogItemCriteria reminderLogItemCriteria;

	private final EquipmentCriteria equipmentCriteria;

	private final UserCriteria userCriteria;

	private final Clock clock;

	@Override
	@Transactional(readOnly = true)
	public EquipmentReminderSearchItemDetailsRestOutDto search(EquipmentReminderSearchItemDetailsServiceInDto serviceInDto) {
		int page = serviceInDto.getPage();
		ReminderLogSearchCondition condition = new ReminderLogSearchCondition();
		// 期間は両端の日を含む。sent_at は秒までの DATETIME なので、終わりは 23:59:59 と比べる（7章）
		if (serviceInDto.getSentFrom() != null) {
			condition.setSentFrom(serviceInDto.getSentFrom().atStartOfDay());
		}
		if (serviceInDto.getSentTo() != null) {
			condition.setSentTo(serviceInDto.getSentTo().atTime(23, 59, 59));
		}
		condition.setResult(toResult(serviceInDto.getResult()));
		// int のまま掛けると桁あふれするので、long で計算する
		condition.setOffset((long) (page - 1) * PAGE_SIZE);
		condition.setLimit(PAGE_SIZE);

		// 氏名の条件：0件なら、記録の SQL を出さずに、空の結果を返す（4章の 5）
		if (serviceInDto.getRecipientNameKeyword() != null) {
			List<Long> userIds = userCriteria.listIdsByNameContainingIncludingDeleted(
					toLikePattern(serviceInDto.getRecipientNameKeyword()));
			if (userIds.isEmpty()) {
				return new EquipmentReminderSearchItemDetailsRestOutDto(List.of(), page, PAGE_SIZE, 0, 0);
			}
			condition.setUserIds(userIds);
		}

		long totalCount = reminderLogCriteria.countBySearch(condition);
		int totalPages = (int) ((totalCount + PAGE_SIZE - 1) / PAGE_SIZE);
		List<ReminderLog> logs = totalCount == 0 ? List.of() : reminderLogCriteria.listBySearch(condition);
		if (logs.isEmpty()) {
			// 0件、または最後のページより後ろ。誤りにせず、items を空にして返す（5章の No.7）
			return new EquipmentReminderSearchItemDetailsRestOutDto(List.of(), page, PAGE_SIZE, totalCount, totalPages);
		}

		// 備品と宛先：ページの分をまとめて1回ずつ読む（削除済みも読む。4章の 7）
		List<ReminderLogItem> logItems = reminderLogItemCriteria
				.listByLogIds(logs.stream().map(ReminderLog::getId).toList());
		Map<Long, String> managementNoById = new HashMap<>();
		for (Equipment equipment : equipmentCriteria
				.listByIdsIncludingDeleted(logItems.stream().map(ReminderLogItem::getEquipmentId).distinct().toList())) {
			managementNoById.put(equipment.getId(), equipment.getManagementNo());
		}
		Map<Long, List<String>> managementNosByLogId = new HashMap<>();
		for (ReminderLogItem logItem : logItems) {
			managementNosByLogId.computeIfAbsent(logItem.getLogId(), id -> new ArrayList<>())
					.add(managementNoById.get(logItem.getEquipmentId()));
		}
		Map<Long, String> recipientNameById = new HashMap<>();
		for (User user : userCriteria
				.listByIdsIncludingDeleted(logs.stream().map(ReminderLog::getUserId).distinct().toList())) {
			recipientNameById.put(user.getId(), user.getName());
		}

		List<EquipmentReminderSearchItemDetailsRestOutDto.Item> items = logs.stream().map(log -> {
			// 管理番号の順（DM の一覧と同じ。大文字・小文字を区別しない。12章の No.7）
			List<String> managementNos = managementNosByLogId.getOrDefault(log.getId(), List.of()).stream()
					.sorted(String.CASE_INSENSITIVE_ORDER)
					.toList();
			OffsetDateTime sentAt = log.getSentAt().atZone(clock.getZone()).toOffsetDateTime();
			return new EquipmentReminderSearchItemDetailsRestOutDto.Item(log.getId(), sentAt, recipientNameById.get(log.getUserId()),
					managementNos, ReminderResult.valueOf(log.getResult()), log.getFailureReason());
		}).toList();
		return new EquipmentReminderSearchItemDetailsRestOutDto(items, page, PAGE_SIZE, totalCount, totalPages);
	}

	/** 絞る結果。すべてなら null（条件なし） */
	private static ReminderResult toResult(ReminderResultFilter filter) {
		return switch (filter) {
			case ALL -> null;
			case SUCCESS -> ReminderResult.SUCCESS;
			case FAILURE -> ReminderResult.FAILURE;
		};
	}

	/** LIKE の形にする：小文字にして、特別な文字（パーセント・アンダーバー・感嘆符）を打ち消し、前後にパーセントを付ける（4章の 5。criteria.md 2章 No.8） */
	private static String toLikePattern(String keyword) {
		return "%" + LikeEscaper.escape(keyword.toLowerCase(Locale.ROOT)) + "%";
	}
}

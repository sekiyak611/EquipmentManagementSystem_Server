package jp.co.highjunk.equipment.api.equipment.management.update.confirmationitem.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.update.confirmationitem.model.EquipmentManagementUpdateConfirmationItemRestOutDto;
import jp.co.highjunk.equipment.common.equipment.EquipmentSummaryAssembler;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import lombok.RequiredArgsConstructor;

/**
 * C-06 備品を「確認した」にするの業務の処理の中身（詳細設計 equipment/management/C-06_確認した.md の4・5章）。
 * 業務チェックは、受け取った備品のID だけで確かめられるので ServiceInDto で行い、Validator は作らない。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementUpdateConfirmationItemServiceImpl
		implements EquipmentManagementUpdateConfirmationItemService {

	private static final Logger log = LoggerFactory
			.getLogger(EquipmentManagementUpdateConfirmationItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final EquipmentCriteria equipmentCriteria;

	private final LoanCriteria loanCriteria;

	private final EquipmentSummaryAssembler equipmentSummaryAssembler;

	private final Clock clock;

	@Override
	@Transactional
	public EquipmentManagementUpdateConfirmationItemRestOutDto confirm(
			EquipmentManagementUpdateConfirmationItemServiceInDto serviceInDto) {
		// 備品の行を押さえてから確かめる（8章）。今月すでに確認済みでも誤りにせず、今日にする（5章の No.3）
		serviceInDtoChecker.check(serviceInDto);

		long id = serviceInDto.getId();
		Equipment equipment = equipmentCriteria.findById(id);
		LocalDateTime now = LocalDateTime.now(clock);
		LocalDate today = now.toLocalDate();

		// 最終確認日だけを変える。保存のたびに version を1増やす（データ設計 2章。2026-11-11 に人が決めた）
		equipmentCriteria.markConfirmed(id, today, equipment.getVersion() + 1, serviceInDto.getLoginUserId(), now);
		equipment.setLastConfirmedOn(today);
		log.info("備品を確認しました（id={}, managementNo={}）", equipment.getId(), equipment.getManagementNo());

		// 貸出中の貸出履歴（二重貸出は重複禁止で防いでいるので、0〜1件）
		List<Loan> loans = loanCriteria.listLentByEquipmentId(id);
		Map<Long, Long> borrower = loans.isEmpty() ? Map.of() : Map.of(id, loans.get(0).getUserId());
		return EquipmentManagementUpdateConfirmationItemRestOutDto
				.from(equipmentSummaryAssembler.toSummaries(List.of(equipment), borrower).get(0));
	}
}

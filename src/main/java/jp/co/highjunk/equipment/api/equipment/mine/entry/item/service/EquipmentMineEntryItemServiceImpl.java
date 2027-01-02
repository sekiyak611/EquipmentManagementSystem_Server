package jp.co.highjunk.equipment.api.equipment.mine.entry.item.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.mine.entry.item.model.EquipmentMineEntryItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.validator.EquipmentMineEntryItemValidator;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.validator.EquipmentMineEntryItemValidatorDto;
import jp.co.highjunk.equipment.common.equipment.MyLoanItem;
import jp.co.highjunk.equipment.common.equipment.MyLoanListAssembler;
import jp.co.highjunk.equipment.common.error.ApiMessages;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.UnauthorizedException;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import lombok.RequiredArgsConstructor;

/**
 * B-02 備品を借りるの業務の処理の中身（詳細設計 equipment/mine/B-02_備品を借りる.md の4・5・7・8章）。
 * 行を押さえる順は、備品（FOR UPDATE。このまとまりの最初の読み）→ 借りる人（FOR SHARE）。貸出履歴は押さえず、普通の SELECT（8章）。
 * 管理中か・貸出中でないかは、備品を押さえたあとでないと確かめられないので、ServiceInDto のチェックにせず Validator で確かめる（12章の No.12）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentMineEntryItemServiceImpl implements EquipmentMineEntryItemService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentMineEntryItemServiceImpl.class);

	/** 二重貸出の重複禁止の名前（V1__create_tables.sql） */
	private static final String ACTIVE_LOAN_UNIQUE_KEY = "uk_loans_active_equipment_id";

	private final EquipmentMineEntryItemValidator validator;

	private final EquipmentCriteria equipmentCriteria;

	private final LoanCriteria loanCriteria;

	private final UserCriteria userCriteria;

	private final MyLoanListAssembler myLoanListAssembler;

	private final Clock clock;

	@Override
	@Transactional
	public EquipmentMineEntryItemRestOutDto entry(EquipmentMineEntryItemServiceInDto serviceInDto) {
		long equipmentId = serviceInDto.getEquipmentId();
		long loginUserId = serviceInDto.getLoginUserId();
		LocalDateTime now = LocalDateTime.now(clock);
		LocalDate today = now.toLocalDate();

		// 備品を FOR UPDATE で押さえて読む。このまとまりの最初の読みにする（前に普通の SELECT を挟まない。8章）
		Equipment equipment = equipmentCriteria.findByIdForUpdate(equipmentId);
		// 借りる人の行を共有ロックで押さえる（4章の5-2）。この操作の直前に削除されていたら 401（備品の誤りより先。障害 ZPOP-497）
		if (userCriteria.listIdsByIdsForShare(List.of(loginUserId)).isEmpty()) {
			throw new UnauthorizedException(ApiMessages.UNAUTHORIZED);
		}
		// 備品を押さえたあとの、最初の普通の SELECT：その時点で確定している貸出中の履歴を見る（B-04 と同じ。貸出履歴は押さえない）
		boolean lent = !loanCriteria.listLentByEquipmentId(equipmentId).isEmpty();
		validator.validate(
				new EquipmentMineEntryItemValidatorDto(equipment, lent, serviceInDto.getDueOn(), today));

		// 借用者はいつもログインしている人、貸出日は今日（機能一覧 5章の3。送られた値は使わない）
		Loan loan = new Loan();
		loan.setEquipmentId(equipmentId);
		loan.setUserId(loginUserId);
		loan.setLentOn(today);
		loan.setDueOn(serviceInDto.getDueOn());
		loan.setCreatedAt(now);
		loan.setCreatedBy(loginUserId);
		loan.setUpdatedAt(now);
		loan.setUpdatedBy(loginUserId);
		try {
			// version は入れず、テーブルの初期値（0）にする。active_equipment_id は生成列なので入れない
			loanCriteria.insert(loan);
		} catch (DuplicateKeyException e) {
			// 確かめたあとに二重貸出になる場合の、最後の守り（ふつうは起きない。8章）
			if (String.valueOf(e.getMessage()).contains(ACTIVE_LOAN_UNIQUE_KEY)) {
				throw new ConflictException(EquipmentMineEntryItemValidator.ALREADY_LENT);
			}
			throw e;
		}

		// 備品：最終確認日を今日にし、保存のたびに version を1増やす（機能一覧 5章の6。B-03・C-06 と同じ）
		equipmentCriteria.markConfirmed(equipmentId, today, equipment.getVersion() + 1, loginUserId, now);

		log.info("備品を借りました（loanId={}, managementNo={}）", loan.getId(), equipment.getManagementNo());

		// 最新の一覧から、足した貸出履歴の1件を取り出す（同じまとまりで足したので、見つからないことは起きない）
		MyLoanItem item = myLoanListAssembler.assemble(loginUserId).getItems().stream()
				.filter(i -> i.getLoanId() == loan.getId()).findFirst()
				.orElseThrow(() -> new IllegalStateException("借りた貸出履歴が一覧にありません（loanId=" + loan.getId() + "）"));
		return new EquipmentMineEntryItemRestOutDto(item.getLoanId(), item.getEquipmentId(), item.getManagementNo(),
				item.getCategoryName(), item.getMaker(), item.getModel(), item.getLentOn(), item.getDueOn(),
				item.isOverdue(), item.getLastConfirmedOn(), item.isConfirmedThisMonth());
	}
}

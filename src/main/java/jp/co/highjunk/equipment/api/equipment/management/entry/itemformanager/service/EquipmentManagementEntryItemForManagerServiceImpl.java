package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.model.EquipmentManagementEntryItemForManagerRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.validator.EquipmentManagementEntryItemForManagerValidator;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.validator.EquipmentManagementEntryItemForManagerValidatorDto;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * C-07 総務が、ほかの人の貸出を登録するの業務の処理の中身（詳細設計 equipment/management/C-07_総務の貸出登録.md の4・5・7・8章）。
 * 行を押さえる順は、備品（FOR UPDATE。ServiceInDtoChecker が押さえる。このまとまりの最初の読み）→ 借用者（FOR SHARE）。貸出履歴は押さえず、普通の SELECT（8章）。
 * 管理中か・貸出中でないかは、備品を押さえたあとでないと確かめられないので、ServiceInDto のチェックにせず Validator で確かめる（12章の No.13）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementEntryItemForManagerServiceImpl implements EquipmentManagementEntryItemForManagerService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementEntryItemForManagerServiceImpl.class);

	/** 二重貸出の重複禁止の名前（V1__create_tables.sql） */
	private static final String ACTIVE_LOAN_UNIQUE_KEY = "uk_loans_active_equipment_id";

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final EquipmentManagementEntryItemForManagerValidator validator;

	private final EquipmentCriteria equipmentCriteria;

	private final LoanCriteria loanCriteria;

	private final UserCriteria userCriteria;

	private final Clock clock;

	@Override
	@Transactional
	public EquipmentManagementEntryItemForManagerRestOutDto entry(
			EquipmentManagementEntryItemForManagerServiceInDto serviceInDto) {
		// 備品の行を FOR UPDATE で押さえる（ない・削除済みなら 404）。このまとまりの最初の読みにする（前に普通の SELECT を挟まない。8章）
		serviceInDtoChecker.check(serviceInDto);

		long equipmentId = serviceInDto.getEquipmentId();
		long userId = serviceInDto.getUserId();
		long loginUserId = serviceInDto.getLoginUserId();
		LocalDateTime now = LocalDateTime.now(clock);
		LocalDate today = now.toLocalDate();

		// 押さえたあとの、普通の SELECT（貸出履歴は押さえない）
		Equipment equipment = equipmentCriteria.findById(equipmentId);
		boolean lent = !loanCriteria.listLentByEquipmentId(equipmentId).isEmpty();
		List<Loan> latest = loanCriteria.listLatestByEquipmentId(equipmentId, 1);
		LocalDate previousReturnedOn = latest.isEmpty() ? null : latest.get(0).getReturnedOn();
		User borrower = userCriteria.findById(userId);
		// 借用者の行を共有ロックで読み直し、読んだあとに削除されていたら、いないものとする（4章の6の4。障害 ZPOP-497）。
		// 見つからないときは読み直さない（ない ID を範囲でロックしないため。common.md 3.23 の12）
		if (borrower != null && userCriteria.listIdsByIdsForShare(List.of(userId)).isEmpty()) {
			borrower = null;
		}
		validator.validateError(new EquipmentManagementEntryItemForManagerValidatorDto(equipment, lent,
				previousReturnedOn, borrower != null, serviceInDto.getLentOn(), serviceInDto.getDueOn(), today));

		Loan loan = new Loan();
		loan.setEquipmentId(equipmentId);
		loan.setUserId(userId);
		loan.setLentOn(serviceInDto.getLentOn());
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
				throw new ConflictException(EquipmentManagementEntryItemForManagerValidator.ALREADY_LENT);
			}
			throw e;
		}

		// 備品：最終確認日を今日にし、保存のたびに version を1増やす（機能一覧 5章の6。B-02・B-03 と同じ）
		int confirmed = equipmentCriteria.markConfirmed(equipmentId, today, equipment.getVersion() + 1, loginUserId, now);
		if (confirmed != 1) {
			// 備品の行を押さえているので起きないはず（C-07 の7章）。起きたら 500 にして、貸出履歴の追加も元に戻す
			throw new IllegalStateException("備品の最終確認日を更新できませんでした（equipmentId=" + equipmentId + "）");
		}

		// ログに、氏名・メールアドレスは出さない
		log.info("貸出を登録しました（loanId={}, managementNo={}, userId={}）", loan.getId(), equipment.getManagementNo(), userId);

		return new EquipmentManagementEntryItemForManagerRestOutDto(loan.getId(), equipmentId,
				equipment.getManagementNo(), userId, borrower.getName(), loan.getLentOn(), loan.getDueOn(), null, null);
	}
}

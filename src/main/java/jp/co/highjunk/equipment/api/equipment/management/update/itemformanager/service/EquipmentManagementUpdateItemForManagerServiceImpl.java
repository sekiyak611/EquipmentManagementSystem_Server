package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.model.EquipmentManagementUpdateItemForManagerRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.validator.EquipmentManagementUpdateItemForManagerValidator;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.validator.EquipmentManagementUpdateItemForManagerValidatorDto;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.LoanNotReturned;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * C-08 総務が、返却を登録するの業務の処理の中身（詳細設計 equipment/management/C-08_総務の返却登録.md の4・5・7・8章）。
 * 行を押さえる順は、貸出履歴（主キーで FOR UPDATE）→ 備品（FOR UPDATE）（8章。B-03 と同じ順）。
 * 貸出履歴のID は、備品のIDから探す必要があるので、行を押さえる前に、普通の SELECT で1回だけ知り、主キーで押さえ直して確かめ直す
 * （12章の No.7。common.md 3.23 の 7 の例外）。押さえたあとの値は、必ず FOR UPDATE で読み直した行から取る。
 * ServiceInDtoChecker は使わない（行を押さえる順が、ServiceInDto のチェックでは作れないため）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementUpdateItemForManagerServiceImpl implements EquipmentManagementUpdateItemForManagerService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementUpdateItemForManagerServiceImpl.class);

	private final EquipmentManagementUpdateItemForManagerValidator validator;

	private final EquipmentCriteria equipmentCriteria;

	private final LoanCriteria loanCriteria;

	private final UserCriteria userCriteria;

	private final Clock clock;

	@Override
	@Transactional
	public EquipmentManagementUpdateItemForManagerRestOutDto returnItem(
			EquipmentManagementUpdateItemForManagerServiceInDto serviceInDto) {
		long equipmentId = serviceInDto.getEquipmentId();
		long loginUserId = serviceInDto.getLoginUserId();
		LocalDateTime now = LocalDateTime.now(clock);
		LocalDate today = now.toLocalDate();

		// 行を押さえる前の、普通の SELECT は、この2つだけ（貸出履歴のIDを知るため。4章の5）
		if (equipmentCriteria.findById(equipmentId) == null) {
			throw new NotFoundException();
		}
		List<Loan> lent = loanCriteria.listLentByEquipmentId(equipmentId);
		if (lent.isEmpty()) {
			throw new ConflictException(LoanNotReturned.MESSAGE);
		}
		long loanId = lent.get(0).getId();

		// 貸出履歴の行を、主キーで FOR UPDATE で押さえて読み直す。取り消された・すでに返却された（ほかの人が先に返した）なら 409（4章の6）
		Loan loan = loanCriteria.findByIdForUpdate(loanId);
		if (loan == null || loan.getReturnedOn() != null) {
			throw new ConflictException(LoanNotReturned.MESSAGE);
		}

		// 備品の行を FOR UPDATE で押さえる（貸出履歴 → 備品の順）。管理状態は確かめない（貸出中のまま「不明」にした備品でも登録できる。12章の No.4）
		Equipment equipment = equipmentCriteria.findByIdForUpdate(equipmentId);
		if (equipment == null) {
			throw new NotFoundException();
		}

		validator.validateError(new EquipmentManagementUpdateItemForManagerValidatorDto(loan.getLentOn(),
				serviceInDto.getReturnedOn(), today));

		// 貸出履歴：返却日・メモ・version・更新日時・更新者。メモが null なら、今あるメモを変えない。
		// 返却日を入れると、active_equipment_id が自動で空になり、その備品をまた借りられる
		int returned = loanCriteria.markReturned(loanId, serviceInDto.getReturnedOn(), serviceInDto.getMemo(),
				loan.getVersion() + 1, loginUserId, now);
		if (returned != 1) {
			// 貸出履歴の行を押さえているので起きないはず（C-08 の7章）。起きたら 500 にして、元に戻す
			throw new IllegalStateException("貸出履歴の返却を登録できませんでした（loanId=" + loanId + "）");
		}

		// 備品：最終確認日を今日（登録した日）にし、保存のたびに version を1増やす（機能一覧 5章の6。B-03・C-07 と同じ。管理状態は変えない）
		int confirmed = equipmentCriteria.markConfirmed(equipmentId, today, equipment.getVersion() + 1, loginUserId, now);
		if (confirmed != 1) {
			throw new IllegalStateException("備品の最終確認日を更新できませんでした（equipmentId=" + equipmentId + "）");
		}

		// メモの中身・氏名は、ログに出さない（API設計 7章）
		log.info("返却を登録しました（loanId={}, managementNo={}）", loanId, equipment.getManagementNo());

		// 借用者の氏名は、削除済みのユーザも読む（C-02 と同じ）
		String borrowerName = userCriteria.listByIdsIncludingDeleted(List.of(loan.getUserId())).stream()
				.map(User::getName).findFirst().orElse(null);
		String memo = serviceInDto.getMemo() != null ? serviceInDto.getMemo() : loan.getMemo();
		return new EquipmentManagementUpdateItemForManagerRestOutDto(loanId, equipmentId, equipment.getManagementNo(),
				loan.getUserId(), borrowerName, loan.getLentOn(), loan.getDueOn(), serviceInDto.getReturnedOn(), memo);
	}
}

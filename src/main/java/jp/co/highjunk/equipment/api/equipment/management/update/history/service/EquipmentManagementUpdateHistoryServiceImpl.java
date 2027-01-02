package jp.co.highjunk.equipment.api.equipment.management.update.history.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.update.history.model.EquipmentManagementUpdateHistoryRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.update.history.validator.EquipmentManagementUpdateHistoryValidator;
import jp.co.highjunk.equipment.api.equipment.management.update.history.validator.EquipmentManagementUpdateHistoryValidatorDto;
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
 * D-02 貸出履歴を直すの業務の処理の中身（詳細設計 equipment/management/D-02_貸出履歴を直す.md の4・5・7・8章）。
 * 行を押さえる順は、貸出履歴（主キーで FOR UPDATE。この transaction の最初の読み）→ 備品（FOR UPDATE。削除済みなら押さえない）で、
 * 押さえたあとに、ほかの履歴・借用者を普通の SELECT で読む（8章。C-08 と同じ順）。備品の行は書き換えない（最終確認日・version はそのまま）。
 * DB の読み書きは、Mapper を直接使わず、Criteria を呼ぶ（詳細設計 common.md 3.22）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementUpdateHistoryServiceImpl implements EquipmentManagementUpdateHistoryService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementUpdateHistoryServiceImpl.class);

	/** ほかの人が先に保存していたときの文（E00044。メッセージ一覧） */
	public static final String VERSION_CONFLICT = "ほかの人が先にこの履歴を更新しました。画面を開き直して、最新の内容を確かめてください。";

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final EquipmentManagementUpdateHistoryValidator validator;

	private final LoanCriteria loanCriteria;

	private final EquipmentCriteria equipmentCriteria;

	private final UserCriteria userCriteria;

	private final Clock clock;

	@Override
	@Transactional
	public EquipmentManagementUpdateHistoryRestOutDto update(EquipmentManagementUpdateHistoryServiceInDto serviceInDto) {
		// 貸出履歴の行を FOR UPDATE で押さえる（この transaction の最初の読み。ない・取り消し済みなら 404。common.md 3.23 の7）
		serviceInDtoChecker.check(serviceInDto);

		long loanId = serviceInDto.getLoanId();
		// 押さえた行を、もう一度 FOR UPDATE で読む（待たない）。普通の読み方（findById）にしない（D-02 の4章の 6）
		Loan loan = loanCriteria.findByIdForUpdate(loanId);
		// 行を押さえているので、null にはならない。念のため、500 にして元に戻す
		if (loan == null) {
			throw new IllegalStateException("押さえた貸出履歴を読めませんでした（loanId=" + loanId + "）");
		}
		// 送られた version と、押さえた行の version が違えば、ほかの人が先に保存している（409。E00044）
		if (!loan.getVersion().equals(serviceInDto.getVersion())) {
			throw new ConflictException(VERSION_CONFLICT);
		}

		// 備品の行を FOR UPDATE で押さえる（貸出履歴 → 備品の順）。削除済みの備品は見つからない（null）ので、押さえずに「削除済み」として進む。管理状態は問わない
		long equipmentId = loan.getEquipmentId();
		boolean equipmentDeleted = equipmentCriteria.findByIdForUpdate(equipmentId) == null;

		// ここから、普通の SELECT（貸出履歴と備品を押さえたあとなので、確定している最新の値が見える）
		List<Loan> otherLoans = loanCriteria.listByEquipmentId(equipmentId).stream()
				.filter(other -> !other.getId().equals(loanId)).toList();
		// 借用者を変えるときと、返却日を空にする（貸出中にする）ときだけ読む。
		// どちらでもないときは読まない（削除済みのユーザの履歴でも、ほかの項目を直せる。5章の No.2・13）
		boolean userChanged = !serviceInDto.getUserId().equals(loan.getUserId());
		boolean userFound = (userChanged || serviceInDto.getReturnedOn() == null)
				&& lockBorrower(serviceInDto.getUserId());

		LocalDateTime now = LocalDateTime.now(clock);
		LocalDate today = now.toLocalDate();
		validator.validateError(new EquipmentManagementUpdateHistoryValidatorDto(today, loanId, serviceInDto.getLentOn(),
				serviceInDto.getDueOn(), serviceInDto.getReturnedOn(), userChanged, userFound, equipmentDeleted,
				otherLoans));

		// 読んだ行の、変える列だけを書き換える（備品・作った日時・作った人・取り消した日時はそのまま）。version は1増やす
		int nextVersion = loan.getVersion() + 1;
		loan.setUserId(serviceInDto.getUserId());
		loan.setLentOn(serviceInDto.getLentOn());
		loan.setDueOn(serviceInDto.getDueOn());
		loan.setReturnedOn(serviceInDto.getReturnedOn());
		loan.setMemo(serviceInDto.getMemo());
		loan.setVersion(nextVersion);
		loan.setUpdatedAt(now);
		loan.setUpdatedBy(serviceInDto.getLoginUserId());
		int updated;
		try {
			updated = loanCriteria.updateByIdAndVersion(loanId, serviceInDto.getVersion(), loan);
		} catch (DuplicateKeyException e) {
			// 返却日を空にして貸出中に戻したとき、ほかに貸出中の行があった（確かめたあとなので、起きないはずの最後の守り）
			throw new ConflictException(VERSION_CONFLICT);
		}
		if (updated == 0) {
			// 行を押さえているので、起きないはずの最後の守り
			throw new ConflictException(VERSION_CONFLICT);
		}
		// メモの中身・氏名・メールアドレスは、ログに出さない（API設計 7章）
		log.info("貸出履歴を修正しました（loanId={}, equipmentId={}）", loanId, equipmentId);

		// 管理番号・借用者の氏名は、削除済みも読む（C-02 と同じ）
		String managementNo = equipmentCriteria.listByIdsIncludingDeleted(List.of(equipmentId)).stream()
				.map(Equipment::getManagementNo).findFirst().orElse(null);
		String borrowerName = userCriteria.listByIdsIncludingDeleted(List.of(serviceInDto.getUserId())).stream()
				.map(User::getName).findFirst().orElse(null);
		return new EquipmentManagementUpdateHistoryRestOutDto(loanId, equipmentId, managementNo,
				serviceInDto.getUserId(), borrowerName, serviceInDto.getLentOn(), serviceInDto.getDueOn(),
				serviceInDto.getReturnedOn(), serviceInDto.getMemo());
	}

	/**
	 * 借用者の行を共有ロックで押さえる。削除されていないユーザがいれば true（4章の8-2。障害 ZPOP-497）。
	 * 見つからないときは読み直さない（ない ID を範囲でロックしないため。common.md 3.23 の12）。
	 */
	private boolean lockBorrower(long userId) {
		return userCriteria.findById(userId) != null && !userCriteria.listIdsByIdsForShare(List.of(userId)).isEmpty();
	}
}

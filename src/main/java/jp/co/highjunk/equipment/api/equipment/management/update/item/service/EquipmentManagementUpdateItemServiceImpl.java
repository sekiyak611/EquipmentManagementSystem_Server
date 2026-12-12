package jp.co.highjunk.equipment.api.equipment.management.update.item.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.update.item.model.EquipmentManagementUpdateItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.management.update.item.validator.EquipmentManagementUpdateItemValidator;
import jp.co.highjunk.equipment.api.equipment.management.update.item.validator.EquipmentManagementUpdateItemValidatorDto;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.equipment.EquipmentSummaryAssembler;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.validation.EquipmentVersionMatches;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.Loan;
import lombok.RequiredArgsConstructor;

/**
 * C-04 備品を変えるの業務の処理の中身（詳細設計 equipment/management/C-04_備品を変える.md の4・5・8章）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementUpdateItemServiceImpl implements EquipmentManagementUpdateItemService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementUpdateItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final EquipmentManagementUpdateItemValidator validator;

	private final EquipmentCriteria equipmentCriteria;

	private final CategoryCriteria categoryCriteria;

	private final LoanCriteria loanCriteria;

	private final EquipmentSummaryAssembler equipmentSummaryAssembler;

	private final Clock clock;

	@Override
	@Transactional
	public EquipmentManagementUpdateItemRestOutDto update(EquipmentManagementUpdateItemServiceInDto serviceInDto) {
		// ロックの準備：送られた種別の行を、備品の行より先に FOR SHARE で押さえる（結果は使わない。種別が同じでも押さえる）。
		// これをこのまとまりの最初の読みにする。ロックの順番は 種別 → 備品（common.md 3.23。デッドロックを許さない決まり）
		// categoryId が null のときは形式のチェック（@NotNull）が先に 400 にするので、ここへは来ない（念のための判定）
		if (serviceInDto.getCategoryId() != null) {
			categoryCriteria.findByIdForShare(serviceInDto.getCategoryId());
		}
		// 備品の行を FOR UPDATE で押さえて読み、version・種別・貸出中の廃棄を確かめる（種別は押さえた行をもう一度読むだけ）
		serviceInDtoChecker.check(serviceInDto);

		long id = serviceInDto.getId();
		int version = serviceInDto.getVersion();
		// 備品の行は押さえているので、今の行（管理番号・最終確認日・作った日時・作った人は変えない）を読んで、変える列だけを書き換える
		Equipment equipment = equipmentCriteria.findById(id);
		if (equipment == null) {
			// 押さえているので起きないはずだが、念のため（ほかの人が先に消した、と同じ扱い）
			throw new ConflictException(EquipmentVersionMatches.MESSAGE);
		}
		LocalDateTime now = LocalDateTime.now(clock);
		LocalDate today = now.toLocalDate();
		// 購入日・保証期日・廃棄日の決まり（今日の日付が要るので Validator。CLAUDE.md 5章）。書き換えの前に呼ぶ
		validator.validateError(new EquipmentManagementUpdateItemValidatorDto(serviceInDto.getPurchasedOn(),
				serviceInDto.getWarrantyUntil(), serviceInDto.getStatus(), serviceInDto.getDisposedOn(), today));

		equipment.setCategoryId(serviceInDto.getCategoryId());
		equipment.setMaker(serviceInDto.getMaker());
		equipment.setModel(serviceInDto.getModel());
		equipment.setSerialNo(serviceInDto.getSerialNo());
		equipment.setSize(serviceInDto.getSize());
		equipment.setResolution(serviceInDto.getResolution());
		equipment.setHeightAdjustable(serviceInDto.getHeightAdjustable());
		equipment.setPivot(serviceInDto.getPivot());
		equipment.setPurchasedOn(serviceInDto.getPurchasedOn());
		equipment.setWarrantyUntil(serviceInDto.getWarrantyUntil());
		equipment.setStatus(serviceInDto.getStatus().name());
		// 廃棄以外に戻したときは、廃棄日を空にする（画面設計 12章）
		equipment.setDisposedOn(serviceInDto.getStatus() == EquipmentStatus.DISPOSED ? serviceInDto.getDisposedOn() : null);
		equipment.setNote(serviceInDto.getNote());
		// 保存のたびに version を1増やす（何も変えなくても。データ設計 2章）
		equipment.setVersion(version + 1);
		equipment.setUpdatedAt(now);
		equipment.setUpdatedBy(serviceInDto.getLoginUserId());

		// 楽観ロック：画面を開いたときの version と同じで、削除されていない行だけを変える（データ設計 2章）
		int updated = equipmentCriteria.updateByIdAndVersion(id, version, equipment);
		if (updated == 0) {
			// 行を押さえているので同じまとまりの中では起きないはずだが、念のため（ほかの人が先に変えた・消した、と同じ扱い）
			throw new ConflictException(EquipmentVersionMatches.MESSAGE);
		}
		log.info("備品を変えました（id={}, managementNo={}, status={}）", id, equipment.getManagementNo(), equipment.getStatus());

		// 貸出中の貸出履歴（二重貸出は重複禁止で防いでいるので、0〜1件）。種別の行は FOR SHARE で押さえているので、消されていない
		List<Loan> loans = loanCriteria.listLentByEquipmentId(id);
		Map<Long, Long> borrower = loans.isEmpty() ? Map.of() : Map.of(id, loans.get(0).getUserId());
		return EquipmentManagementUpdateItemRestOutDto
				.from(equipmentSummaryAssembler.toSummaries(List.of(equipment), borrower).get(0));
	}
}

package jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.model.EquipmentManagementSearchItemDetailsRestOutDto;
import jp.co.highjunk.equipment.common.equipment.EquipmentSummary;
import jp.co.highjunk.equipment.common.equipment.EquipmentSummaryAssembler;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.EquipmentExample;
import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.LoanExample;
import jp.co.highjunk.equipment.dao.entity.User;
import jp.co.highjunk.equipment.dao.entity.UserExample;
import jp.co.highjunk.equipment.dao.mapper.EquipmentMapper;
import jp.co.highjunk.equipment.dao.mapper.LoanMapper;
import jp.co.highjunk.equipment.dao.mapper.UserMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.LoanCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * C-02 備品1件と貸出履歴を返すの業務の処理の中身（詳細設計 equipment/management/C-02_備品1件を返す.md の4・5・7・8章）。
 * 備品・貸出履歴・種別・ユーザはテーブルごとに読み、ここでつなぐ（JOIN を使わない。CLAUDE.md 5章）。
 * 先頭の10項目（種別の名前・貸出状態・借用者の氏名・今月確認済みか）は、C-01・C-06 と同じ EquipmentSummaryAssembler で作る。
 * 読むだけだが、ServiceInDto のチェックと読み込みを同じ時点の内容にそろえるため、読み取り専用の
 * {@code @Transactional} を付ける（C-02 の8章・12章の No.10）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementSearchItemDetailsServiceImpl implements EquipmentManagementSearchItemDetailsService {

	/** 貸出履歴の件数（画面設計 11章の「最新5件」） */
	static final int HISTORY_SIZE = 5;

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final EquipmentMapper equipmentMapper;

	private final LoanMapper loanMapper;

	private final LoanCustomMapper loanCustomMapper;

	private final UserMapper userMapper;

	private final EquipmentSummaryAssembler equipmentSummaryAssembler;

	private final Clock clock;

	@Override
	@Transactional(readOnly = true)
	public EquipmentManagementSearchItemDetailsRestOutDto searchDetails(
			EquipmentManagementSearchItemDetailsServiceInDto serviceInDto) {
		serviceInDtoChecker.check(serviceInDto);

		// 備品の行（7章の No.2）
		EquipmentExample equipmentExample = new EquipmentExample();
		equipmentExample.createCriteria().andIdEqualTo(serviceInDto.getId()).andDeletedAtIsNull();
		List<Equipment> equipmentRows = equipmentMapper.selectByExample(equipmentExample);
		if (equipmentRows.isEmpty()) {
			// 確かめたあとに読めないことは、同じまとまりの中では起きない。起きたら見つからない扱いにする
			throw new NotFoundException();
		}
		Equipment row = equipmentRows.get(0);

		// 今の貸出（返却日が空で、取り消されていない行。0〜1件。7章の No.3）。履歴の並びに頼らず、直接読む（12章の No.9）
		LoanExample currentLoanExample = new LoanExample();
		currentLoanExample.createCriteria().andEquipmentIdEqualTo(row.getId()).andReturnedOnIsNull().andDeletedAtIsNull();
		Map<Long, Long> borrowerByEquipment = new HashMap<>();
		for (Loan loan : loanMapper.selectByExample(currentLoanExample)) {
			borrowerByEquipment.put(loan.getEquipmentId(), loan.getUserId());
		}
		EquipmentSummary summary = equipmentSummaryAssembler.toSummaries(List.of(row), borrowerByEquipment).get(0);

		// 貸出履歴の最新5件（7章の No.4）と、借用者の氏名（まとめて1回で読む。削除済みのユーザも読む。7章の No.6）
		List<Loan> history = loanCustomMapper.selectLatestByEquipmentId(row.getId(), HISTORY_SIZE);
		Map<Long, String> userNames = userNames(history);
		List<EquipmentManagementSearchItemDetailsRestOutDto.LoanHistory> loans = history.stream()
				.map(loan -> new EquipmentManagementSearchItemDetailsRestOutDto.LoanHistory(loan.getId(),
						userNames.get(loan.getUserId()), loan.getLentOn(), loan.getDueOn(), loan.getReturnedOn(),
						loan.getMemo()))
				.toList();

		// 保証切れ：保証期日が今日（日本時間）より前。期日の当日は、まだ保証内（5章の No.6）
		boolean warrantyExpired = row.getWarrantyUntil() != null && row.getWarrantyUntil().isBefore(LocalDate.now(clock));

		return new EquipmentManagementSearchItemDetailsRestOutDto(summary.getId(), summary.getManagementNo(),
				row.getCategoryId(), summary.getCategoryName(), summary.getMaker(), summary.getModel(),
				row.getSerialNo(), row.getSize(), row.getResolution(), row.getHeightAdjustable(), row.getPivot(),
				row.getPurchasedOn(), row.getWarrantyUntil(), warrantyExpired, summary.getStatus(), row.getDisposedOn(),
				summary.getLastConfirmedOn(), summary.isConfirmedThisMonth(), row.getNote(), summary.getLoanStatus(),
				summary.getBorrowerName(), row.getVersion(), loans);
	}

	/** 履歴の借用者の氏名。履歴がなければ読まない（7章の No.6） */
	private Map<Long, String> userNames(List<Loan> history) {
		if (history.isEmpty()) {
			return Map.of();
		}
		Set<Long> userIds = history.stream().map(Loan::getUserId).collect(Collectors.toCollection(LinkedHashSet::new));
		UserExample example = new UserExample();
		example.createCriteria().andIdIn(List.copyOf(userIds));
		return userMapper.selectByExample(example).stream().collect(Collectors.toMap(User::getId, User::getName));
	}
}

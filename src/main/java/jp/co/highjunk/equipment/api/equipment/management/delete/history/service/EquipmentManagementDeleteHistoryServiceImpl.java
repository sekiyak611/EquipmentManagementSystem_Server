package jp.co.highjunk.equipment.api.equipment.management.delete.history.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.dao.entity.Loan;
import lombok.RequiredArgsConstructor;

/**
 * D-03 貸出履歴を取り消すの業務の処理の中身（詳細設計 equipment/management/D-03_貸出履歴を取り消す.md の4・5・7・8章）。
 * 押さえる行は、貸出履歴の1行だけ（備品は押さえない・書き換えない。8章・12章の No.4）。
 * DB の読み書きは、Mapper を直接使わず、LoanCriteria を呼ぶ（詳細設計 common.md 3.22）。
 */
@Service
@RequiredArgsConstructor
public class EquipmentManagementDeleteHistoryServiceImpl implements EquipmentManagementDeleteHistoryService {

	private static final Logger log = LoggerFactory.getLogger(EquipmentManagementDeleteHistoryServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final LoanCriteria loanCriteria;

	private final Clock clock;

	@Override
	@Transactional
	public void delete(EquipmentManagementDeleteHistoryServiceInDto serviceInDto) {
		// 貸出履歴の行を FOR UPDATE で押さえる（この transaction の最初の読み。ない・取り消し済みなら 404。common.md 3.23 の7）
		serviceInDtoChecker.check(serviceInDto);

		long loanId = serviceInDto.getLoanId();
		// 押さえた行を、もう一度 FOR UPDATE で読む（待たない）。普通の読み方（findById）にしない（D-03 の4章の 4）
		Loan loan = loanCriteria.findByIdForUpdate(loanId);
		// 行を押さえているので、null にはならない。念のため、null なら見つからない扱いにする
		if (loan == null) {
			throw new NotFoundException();
		}

		// 取り消す（論理削除）。version を1増やす（R-10）。備品の行は書き換えない（最終確認日はそのまま。5章の No.4）
		int updated = loanCriteria.markDeleted(loanId, serviceInDto.getLoginUserId(), loan.getVersion() + 1,
				LocalDateTime.now(clock));
		// 行を押さえているので、0件にはならない。念のため、0件なら見つからない扱いにする
		if (updated == 0) {
			throw new NotFoundException();
		}
		// メモ・氏名・メールアドレスは、ログに出さない（API設計 7章）
		log.info("貸出履歴を取り消しました（loanId={}, equipmentId={}）", loanId, loan.getEquipmentId());
	}
}

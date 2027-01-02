package jp.co.highjunk.equipment.api.user.delete.item.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.PersistentLoginCriteria;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.PersistentLogin;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * G-05 ユーザを削除するの業務の処理の中身（詳細設計 user/G-05_ユーザを削除する.md の4章・8章）。
 */
@Service
@RequiredArgsConstructor
public class UserDeleteItemServiceImpl implements UserDeleteItemService {

	private static final Logger log = LoggerFactory.getLogger(UserDeleteItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final RoleCriteria roleCriteria;

	private final UserCriteria userCriteria;

	private final PersistentLoginCriteria persistentLoginCriteria;

	private final Clock clock;

	/**
	 * READ_COMMITTED にする：行を押さえるのを待っている間に確定した貸出や、ほかの人の削除を、確かめるときに見るため（8章）。
	 * 外側にトランザクションがあると isolation は黙って無視されるので、ほかの {@code @Transactional} の中から呼ばない。
	 */
	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void delete(UserDeleteItemServiceInDto serviceInDto) {
		long id = serviceInDto.getId();
		// 最初に押さえる。これより前に、数える・確かめる SELECT を出さない（8章）
		lockOrderRow();
		// 借りている備品を数える前に、削除するユーザの行を押さえる（確定していない貸出を待つため）。
		// ない・削除済みでも、次の確かめで 404 になる。貸出履歴・備品の行は、押さえない
		userCriteria.findIdByIdForUpdateIncludingDeleted(id);
		serviceInDtoChecker.check(serviceInDto);

		User user = userCriteria.findById(id);
		LocalDateTime now = LocalDateTime.now(clock);
		// 削除するときも version を1増やす（12章の No.7）
		// 行を押さえているので、0件にはならない。念のため、0件なら見つからない扱いにする
		if (userCriteria.markDeleted(id, serviceInDto.getLoginUserId(), user.getVersion() + 1, now) == 0) {
			throw new NotFoundException();
		}
		deletePersistentLogins(user.getEmail());
		log.info("ユーザを削除しました（id={}）", id);
	}

	/**
	 * 一般社員の権限の行を FOR UPDATE で押さえ、権限を管理できる人の数に関わる処理を、1つずつ順番に動かす（H-04 と同じ順番の行）。
	 * 一般社員の権限がないのは、最初のデータが壊れているときだけ（500）。
	 */
	private void lockOrderRow() {
		Role defaultRole = roleCriteria.findDefault();
		if (defaultRole == null || roleCriteria.findIdByIdForUpdate(defaultRole.getId()) == null) {
			throw new IllegalStateException("一般社員の権限がありません");
		}
	}

	/**
	 * 「ログインしたまま」の行を消す（同じメールアドレスを登録し直したとき、この人の端末が自動ログインしないように。12章の No.4）。
	 * 番号（主キー）を調べて、番号を指定して消す。メールアドレスを条件にした DELETE は使わない（common.md 3.23 の12）。
	 */
	private void deletePersistentLogins(String email) {
		List<String> series = persistentLoginCriteria.listByUsername(email).stream()
				.map(PersistentLogin::getSeries)
				.toList();
		persistentLoginCriteria.deleteBySeriesIn(series);
	}
}

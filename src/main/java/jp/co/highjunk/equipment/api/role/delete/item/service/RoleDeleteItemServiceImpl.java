package jp.co.highjunk.equipment.api.role.delete.item.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;
import lombok.RequiredArgsConstructor;

/**
 * H-05 権限を消すの業務の処理の中身（詳細設計 role/H-05_権限を消す.md の4章・8章）。
 */
@Service
@RequiredArgsConstructor
public class RoleDeleteItemServiceImpl implements RoleDeleteItemService {

	private static final Logger log = LoggerFactory.getLogger(RoleDeleteItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final RoleCriteria roleCriteria;

	private final Clock clock;

	/**
	 * READ_COMMITTED にする：行を押さえるのを待っている間に確定したユーザの登録を、使っている人の数に数えるため（8章）。
	 * 外側にトランザクションがあると isolation は黙って無視されるので、ほかの {@code @Transactional} の中から呼ばない。
	 */
	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void delete(RoleDeleteItemServiceInDto serviceInDto) {
		long id = serviceInDto.getId();
		// 最初に押さえる。これより前に、数える・確かめる SELECT を出さない（8章）
		lockOrderRow();
		// 使っている人を数える前に、消す権限の行も押さえる（確定していないユーザの登録を待つため）。
		// ない・削除済みなら何も押さえず、次の確かめで 404 になる
		roleCriteria.findIdByIdForUpdate(id);
		serviceInDtoChecker.check(serviceInDto);

		Role role = roleCriteria.findById(id);
		LocalDateTime now = LocalDateTime.now(clock);
		// 消すときも version を1増やす（12章の No.7）。role_permissions の行は消さない（12章の No.6）
		// 行を押さえているので、0件にはならない。念のため、0件なら見つからない扱いにする
		if (roleCriteria.markDeleted(id, serviceInDto.getLoginUserId(), role.getVersion() + 1, now) == 0) {
			throw new NotFoundException();
		}
		log.info("権限を削除しました（id={}, name={}）", id, role.getName());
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
}

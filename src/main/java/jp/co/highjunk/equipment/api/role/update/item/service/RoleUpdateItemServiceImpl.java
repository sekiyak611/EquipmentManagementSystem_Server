package jp.co.highjunk.equipment.api.role.update.item.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.role.update.item.model.RoleUpdateItemRestOutDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.validation.RoleChecks;
import jp.co.highjunk.equipment.common.validation.RoleVersionMatches;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.PermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.entity.Permission;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.RolePermission;
import lombok.RequiredArgsConstructor;

/**
 * H-04 権限を変えるの業務の処理の中身（詳細設計 role/H-04_権限を変える.md の4章・8章）。
 */
@Service
@RequiredArgsConstructor
public class RoleUpdateItemServiceImpl implements RoleUpdateItemService {

	private static final Logger log = LoggerFactory.getLogger(RoleUpdateItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final RoleCriteria roleCriteria;

	private final RolePermissionCriteria rolePermissionCriteria;

	private final PermissionCriteria permissionCriteria;

	private final Clock clock;

	/**
	 * READ_COMMITTED にする：順番の行を待っている間に、ほかの人が確定した内容を、あとの確かめが読めるようにする（8章）。
	 * 外側にトランザクションがあると isolation は黙って無視されるので、ほかの {@code @Transactional} の中から呼ばない。
	 */
	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public RoleUpdateItemRestOutDto update(RoleUpdateItemServiceInDto serviceInDto) {
		// 最初に押さえる。これより前に、数える・確かめる SELECT を出さない（8章）
		lockOrderRow();
		serviceInDtoChecker.check(serviceInDto);

		long id = serviceInDto.getId();
		int version = serviceInDto.getVersion();
		// is_default・作った日時・作った人は変えないので、今の行を読んでから、変える列だけを書き換える
		Role role = roleCriteria.findById(id);
		if (role == null) {
			// 確かめたあとに、ほかの人が消した（4章の8）
			throw new ConflictException(RoleVersionMatches.MESSAGE);
		}
		role.setName(serviceInDto.getName());
		role.setVersion(version + 1);
		role.setUpdatedAt(LocalDateTime.now(clock));
		role.setUpdatedBy(serviceInDto.getLoginUserId());

		// 楽観ロック：画面を開いたときの version と同じで、削除されていない行だけを変える（データ設計 2章）
		int updated;
		try {
			updated = roleCriteria.updateByIdAndVersion(id, version, role);
		} catch (DuplicateKeyException e) {
			// 確かめたあとに、ほかの人が同じ名前の権限を足していた（4章の8）
			throw RoleChecks.duplicateKeyToFieldError(e);
		}
		if (updated == 0) {
			// 確かめたあとに、ほかの人が先に変えた・消した（4章の8）
			throw new ConflictException(RoleVersionMatches.MESSAGE);
		}

		List<String> codes = serviceInDto.getPermissionCodes().stream().map(PermissionCode::name).toList();
		replacePermissions(id, codes);

		// 返す権限項目は、権限項目の並び順（sort_order）で読む
		List<String> orderedCodes = permissionCriteria.listByCodesOrdered(codes).stream()
				.map(Permission::getCode)
				.toList();

		log.info("権限を変えました（id={}, name={}, permissionCodes={}）", id, role.getName(), orderedCodes);
		return new RoleUpdateItemRestOutDto(id, role.getName(), orderedCodes, version + 1);
	}

	/**
	 * 一般社員の権限の行を FOR UPDATE で押さえ、権限を管理できる人の数に関わる処理を、1つずつ順番に動かす（8章）。
	 * 一般社員の権限がないのは、最初のデータが壊れているときだけ（500）。
	 */
	private void lockOrderRow() {
		Role defaultRole = roleCriteria.findDefault();
		if (defaultRole == null || roleCriteria.findIdByIdForUpdate(defaultRole.getId()) == null) {
			throw new IllegalStateException("一般社員の権限がありません");
		}
	}

	/**
	 * 権限項目の行を入れ替える。外す分だけを消し、足す分だけを足す
	 * （全部を消して足し直すと、索引の隙間にロックがかかることがあるため。7章）。
	 */
	private void replacePermissions(long roleId, List<String> codes) {
		List<String> current = rolePermissionCriteria.listPermissionCodesByRoleId(roleId);
		rolePermissionCriteria.deleteByRoleIdAndCodes(roleId,
				current.stream().filter(code -> !codes.contains(code)).toList());
		rolePermissionCriteria.insertAll(codes.stream()
				.filter(code -> !current.contains(code))
				.map(code -> rolePermission(roleId, code))
				.toList());
	}

	private static RolePermission rolePermission(long roleId, String code) {
		RolePermission row = new RolePermission();
		row.setRoleId(roleId);
		row.setPermissionCode(code);
		return row;
	}
}

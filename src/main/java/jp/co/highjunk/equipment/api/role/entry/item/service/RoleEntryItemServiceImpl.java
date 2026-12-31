package jp.co.highjunk.equipment.api.role.entry.item.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.role.entry.item.model.RoleEntryItemRestOutDto;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.validation.RoleChecks;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.PermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.RolePermission;
import lombok.RequiredArgsConstructor;

/**
 * H-03 権限を作るの業務の処理の中身（詳細設計 role/H-03_権限を作る.md の4章）。
 * 順番の行を押さえてから、名前の確かめ、権限と権限項目の追加までを1つのまとまりにする（8章）。
 */
@Service
@RequiredArgsConstructor
public class RoleEntryItemServiceImpl implements RoleEntryItemService {

	private static final Logger log = LoggerFactory.getLogger(RoleEntryItemServiceImpl.class);

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final RoleCriteria roleCriteria;

	private final RolePermissionCriteria rolePermissionCriteria;

	private final PermissionCriteria permissionCriteria;

	private final Clock clock;

	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public RoleEntryItemRestOutDto entry(RoleEntryItemServiceInDto serviceInDto) {
		lockOrderRow();
		serviceInDtoChecker.check(serviceInDto);

		LocalDateTime now = LocalDateTime.now(clock);
		Role role = new Role();
		role.setName(serviceInDto.getName());
		// 画面から作った権限は、既定の権限（一般社員）にしない（5章 No.6）
		role.setIsDefault(false);
		role.setCreatedAt(now);
		role.setCreatedBy(serviceInDto.getLoginUserId());
		role.setUpdatedAt(now);
		role.setUpdatedBy(serviceInDto.getLoginUserId());
		try {
			// version は入れず、テーブルの初期値（0）にする（insertSelective は null の列を入れない）
			roleCriteria.insert(role);
		} catch (DuplicateKeyException e) {
			// 確かめたあとに、ほかの人が同じ名前の権限を足していた（4章の8）
			throw RoleChecks.duplicateKeyToFieldError(e);
		}

		List<String> codes = serviceInDto.getPermissionCodes().stream().map(PermissionCode::name).toList();
		rolePermissionCriteria.insertAll(codes.stream().map(code -> rolePermission(role.getId(), code)).toList());

		// 返す権限項目は、権限項目の並び順（sort_order）で読む
		List<RoleEntryItemRestOutDto.PermissionItem> items = permissionCriteria.listByCodesOrdered(codes).stream()
				.map(permission -> new RoleEntryItemRestOutDto.PermissionItem(permission.getCode(),
						permission.getName()))
				.toList();

		log.info("権限を追加しました（id={}, name={}, permissionCodes={}）", role.getId(), role.getName(), codes);
		// 作ったばかりで、割り当てた人はいないので、人数は 0
		return new RoleEntryItemRestOutDto(role.getId(), role.getName(), items, 0);
	}

	/**
	 * 一般社員の権限の行（順番の行）を FOR SHARE で押さえる（8章）。ユーザの取り込み（I-01）や H-04・H-05 が
	 * この行を FOR UPDATE で押さえている間は、何も押さえずに、終わるまで待つ。取り込みの途中で権限が増えないようにするため。
	 * 一般社員の権限がないのは、最初のデータが壊れているときだけ（500）。
	 */
	private void lockOrderRow() {
		Role defaultRole = roleCriteria.findDefault();
		if (defaultRole == null || roleCriteria.findIdByIdForShare(defaultRole.getId()) == null) {
			throw new IllegalStateException("一般社員の権限がありません");
		}
	}

	private static RolePermission rolePermission(long roleId, String code) {
		RolePermission row = new RolePermission();
		row.setRoleId(roleId);
		row.setPermissionCode(code);
		return row;
	}
}

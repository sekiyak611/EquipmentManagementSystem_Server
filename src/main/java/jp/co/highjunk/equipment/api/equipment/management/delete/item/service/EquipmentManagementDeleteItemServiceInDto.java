package jp.co.highjunk.equipment.api.equipment.management.delete.item.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.EquipmentExists;
import jp.co.highjunk.equipment.common.validation.EquipmentNotLent;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.Getter;

/**
 * C-05 で Service に渡す値と、DB との整合性のチェック（詳細設計 equipment/management/C-05_備品を削除する.md の2.5・6章）。
 * Controller が、パスの備品のID・クエリの warningConfirmed・ログインしている人の内部IDから作る（CLAUDE.md 5章）。
 * 確かめる順番：備品がある（404。備品の行を FOR UPDATE で押さえる）→ 貸出中でない（400）。
 */
@Getter
public class EquipmentManagementDeleteItemServiceInDto extends BaseServiceInDto {

	/** 備品のID（パスの値） */
	@EquipmentExists(forUpdate = true, groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	@EquipmentNotLent(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.BusinessRule.class)
	private final Long id;

	public EquipmentManagementDeleteItemServiceInDto(Long id, Long loginUserId, boolean warningConfirmed) {
		super(loginUserId, warningConfirmed);
		this.id = id;
	}
}

package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import lombok.Getter;

/**
 * C-08 で Service に渡す値（詳細設計 equipment/management/C-08_総務の返却登録.md の2.5章）。
 * Controller が、パスの備品のID・RestInDto・ログインしている人の内部IDから作る（CLAUDE.md 5章）。
 * チェック用アノテーション（ServiceInDtoChecker）は使わない。行を押さえる順が、貸出履歴 → 備品で、備品のIDから貸出履歴を探す必要があるため
 * （4章の5〜7、12章の No.7）。警告は使わない。
 */
@Getter
public class EquipmentManagementUpdateItemForManagerServiceInDto extends BaseServiceInDto {

	/** 返却を登録する備品のID（パスの値） */
	private final Long equipmentId;

	/** 返却日 */
	private final LocalDate returnedOn;

	/** 返却時のメモ（前後の空白を取り、空なら null） */
	private final String memo;

	public EquipmentManagementUpdateItemForManagerServiceInDto(Long equipmentId, LocalDate returnedOn, String memo,
			long loginUserId) {
		super(loginUserId, false);
		this.equipmentId = equipmentId;
		this.returnedOn = returnedOn;
		this.memo = memo;
	}
}

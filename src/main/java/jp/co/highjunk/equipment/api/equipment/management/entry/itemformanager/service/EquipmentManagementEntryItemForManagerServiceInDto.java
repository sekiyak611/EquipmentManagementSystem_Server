package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.EquipmentExists;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.Getter;

/**
 * C-07 で Service に渡す値と、DB との整合性のチェック（詳細設計 equipment/management/C-07_総務の貸出登録.md の2.5章）。
 * Controller が、パスの備品のID・RestInDto・ログインしている人の内部IDから作る（CLAUDE.md 5章）。
 * ServiceInDto のチェックは、備品の行を FOR UPDATE で押さえる {@code @EquipmentExists} だけ（これが、まとまりの最初の読み。4章の5）。
 * 管理中か・貸出中でないか・借用者がいるか・日付の決まりは、押さえたあとで ServiceImpl が読み、Validator で確かめる（12章の No.13）。警告は使わない。
 */
@Getter
public class EquipmentManagementEntryItemForManagerServiceInDto extends BaseServiceInDto {

	/** 貸出を登録する備品のID（パスの値）。備品の行を FOR UPDATE で押さえる（ない・削除済みなら 404） */
	@EquipmentExists(forUpdate = true, groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long equipmentId;

	/** 借用者のユーザの内部ID */
	private final Long userId;

	/** 貸出日 */
	private final LocalDate lentOn;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	public EquipmentManagementEntryItemForManagerServiceInDto(Long equipmentId, Long userId, LocalDate lentOn,
			LocalDate dueOn, long loginUserId) {
		super(loginUserId, false);
		this.equipmentId = equipmentId;
		this.userId = userId;
		this.lentOn = lentOn;
		this.dueOn = dueOn;
	}
}

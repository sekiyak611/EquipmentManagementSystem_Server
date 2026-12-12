package jp.co.highjunk.equipment.api.equipment.management.update.item.service;

import java.time.LocalDate;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.CategoryExists;
import jp.co.highjunk.equipment.common.validation.EquipmentExists;
import jp.co.highjunk.equipment.common.validation.EquipmentNotLentWhenDisposed;
import jp.co.highjunk.equipment.common.validation.EquipmentVersionMatches;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.Getter;

/**
 * C-04 で Service に渡す値と、DB との整合性のチェック（詳細設計 equipment/management/C-04_備品を変える.md の2.5・6章）。
 * Controller が、パスの備品のID・RestInDto・ログインしている人のユーザIDから作る（CLAUDE.md 5章）。
 * 確かめる順番：備品がある（404。備品の行を FOR UPDATE で押さえる）→ version が同じ（409）→ 種別がある・貸出中の廃棄でない（400。同じ段なので、
 * 重なればまとめて、種別・管理状態の順に返す）。警告は使わないので、warningConfirmed はいつも false。
 */
@Getter
@EquipmentVersionMatches(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.Conflict.class)
@EquipmentNotLentWhenDisposed
public class EquipmentManagementUpdateItemServiceInDto extends BaseServiceInDto
		implements EquipmentVersionMatches.Target, EquipmentNotLentWhenDisposed.Target {

	/** 備品のID（パスの値） */
	@EquipmentExists(forUpdate = true, groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long id;

	/** 画面を開いたときに受け取った version */
	private final Integer version;

	/** 種別のID。種別の行を FOR SHARE で読む（ServiceImpl が先に押さえた行を、もう一度読むだけ。C-04 の8章） */
	@CategoryExists(forShare = true, message = "種別を選んでください")
	private final Long categoryId;

	/** 変えたあとの管理状態 */
	private final EquipmentStatus status;

	/** メーカー */
	private final String maker;

	/** モデル */
	private final String model;

	/** シリアルNo */
	private final String serialNo;

	/** サイズ */
	private final String size;

	/** 解像度 */
	private final String resolution;

	/** 昇降 */
	private final Boolean heightAdjustable;

	/** ピボット */
	private final Boolean pivot;

	/** 購入日 */
	private final LocalDate purchasedOn;

	/** 保証期日 */
	private final LocalDate warrantyUntil;

	/** 廃棄日 */
	private final LocalDate disposedOn;

	/** 備考 */
	private final String note;

	public EquipmentManagementUpdateItemServiceInDto(Long id, Integer version, Long categoryId, EquipmentStatus status,
			String maker, String model, String serialNo, String size, String resolution, Boolean heightAdjustable,
			Boolean pivot, LocalDate purchasedOn, LocalDate warrantyUntil, LocalDate disposedOn, String note,
			long loginUserId) {
		super(loginUserId, false);
		this.id = id;
		this.version = version;
		this.categoryId = categoryId;
		this.status = status;
		this.maker = maker;
		this.model = model;
		this.serialNo = serialNo;
		this.size = size;
		this.resolution = resolution;
		this.heightAdjustable = heightAdjustable;
		this.pivot = pivot;
		this.purchasedOn = purchasedOn;
		this.warrantyUntil = warrantyUntil;
		this.disposedOn = disposedOn;
		this.note = note;
	}
}

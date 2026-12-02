package jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.model;

import java.time.LocalDate;
import java.util.List;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.constant.LoanStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-02 で返す備品1件と貸出履歴（詳細設計 equipment/management/C-02_備品1件を返す.md の3章）。data にこれを入れる。
 * 先頭の10項目は C-01 の1件と同じ名前・同じ形（EquipmentSummaryAssembler が作る）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementSearchItemDetailsRestOutDto {

	/** 備品のID */
	private final long id;

	/** 管理番号 */
	private final String managementNo;

	/** 種別のID（S-09 の編集で、種別の最初の値に使う） */
	private final long categoryId;

	/** 種別の名前 */
	private final String categoryName;

	/** メーカー（なければ null） */
	private final String maker;

	/** モデル（なければ null） */
	private final String model;

	/** シリアルNo（なければ null） */
	private final String serialNo;

	/** サイズ（なければ null） */
	private final String size;

	/** 解像度（なければ null） */
	private final String resolution;

	/** 昇降（true＝あり、false＝なし、null＝未記入） */
	private final Boolean heightAdjustable;

	/** ピボット（true＝あり、false＝なし、null＝未記入） */
	private final Boolean pivot;

	/** 購入日（なければ null） */
	private final LocalDate purchasedOn;

	/** 保証期日（なければ null） */
	private final LocalDate warrantyUntil;

	/** 保証切れか（保証期日が今日より前なら true。期日の当日・期日がないときは false） */
	private final boolean warrantyExpired;

	/** 管理状態 */
	private final EquipmentStatus status;

	/** 廃棄日（管理状態が廃棄のときだけ入る。なければ null） */
	private final LocalDate disposedOn;

	/** 最終確認日（未記入なら null） */
	private final LocalDate lastConfirmedOn;

	/** 今月確認済みか */
	private final boolean confirmedThisMonth;

	/** 備考（なければ null） */
	private final String note;

	/** 貸出状態 */
	private final LoanStatus loanStatus;

	/** 借用者の氏名（貸出中でなければ null） */
	private final String borrowerName;

	/** C-04 に送り返す番号（楽観ロック） */
	private final int version;

	/** 貸出履歴（貸出日の新しい順に最大5件。1件もなければ空） */
	private final List<LoanHistory> loans;

	/** loans の1件 */
	@Getter
	@AllArgsConstructor
	public static class LoanHistory {

		/** 貸出履歴のID */
		private final long id;

		/** 借用者の氏名（削除済みのユーザも出す） */
		private final String borrowerName;

		/** 貸出日 */
		private final LocalDate lentOn;

		/** 返却予定日（なければ null） */
		private final LocalDate dueOn;

		/** 返却日（貸出中なら null） */
		private final LocalDate returnedOn;

		/** 返却時のメモ（なければ null） */
		private final String memo;
	}
}

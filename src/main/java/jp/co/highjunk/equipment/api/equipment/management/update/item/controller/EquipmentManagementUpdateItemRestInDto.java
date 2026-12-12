package jp.co.highjunk.equipment.api.equipment.management.update.item.controller;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.Getter;

/**
 * C-04 で画面から受け取る値と、形式のチェック（詳細設計 equipment/management/C-04_備品を変える.md の2.3・6章。画面設計 12章の項目）。
 * 形式のチェックの前に、文字の項目を直す（前後の空白を取り除き、空なら null。common.text.TextInputs）。
 * PUT は、変えられる項目をすべて送り直す形（送られなかった任意の項目は、空に変わる）。
 * 管理番号・最終確認日は受け取らない（送られても使わない）。日付の決まりは Validator で確かめる（今日の日付が要るため）。
 */
@Getter
public class EquipmentManagementUpdateItemRestInDto {

	/** 種別のID（必須） */
	@NotNull(message = "種別を選んでください")
	private final Long categoryId;

	/** メーカー（50文字まで） */
	@Size(max = 50, message = "メーカーは50文字以内で入力してください")
	private final String maker;

	/** モデル（100文字まで） */
	@Size(max = 100, message = "モデルは100文字以内で入力してください")
	private final String model;

	/** シリアルNo（100文字まで） */
	@Size(max = 100, message = "シリアルNoは100文字以内で入力してください")
	private final String serialNo;

	/** サイズ（20文字まで） */
	@Size(max = 20, message = "サイズは20文字以内で入力してください")
	private final String size;

	/** 解像度（20文字まで） */
	@Size(max = 20, message = "解像度は20文字以内で入力してください")
	private final String resolution;

	/** 昇降（true＝あり、false＝なし、null＝未設定） */
	private final Boolean heightAdjustable;

	/** ピボット（同上） */
	private final Boolean pivot;

	/** 購入日 */
	private final LocalDate purchasedOn;

	/** 保証期日 */
	private final LocalDate warrantyUntil;

	/** 管理状態（必須。管理中・廃棄・不明のどれか） */
	private final EquipmentStatus status;

	/** 廃棄日（管理状態が廃棄のときだけ使う） */
	private final LocalDate disposedOn;

	/** 備考（500文字まで） */
	@Size(max = 500, message = "備考は500文字以内で入力してください")
	private final String note;

	/** 画面を開いたときに受け取った version（楽観ロック。API設計 2.7）。必須 */
	private final Integer version;

	@JsonCreator
	public EquipmentManagementUpdateItemRestInDto(@JsonProperty("categoryId") Long categoryId,
			@JsonProperty("maker") String maker, @JsonProperty("model") String model,
			@JsonProperty("serialNo") String serialNo, @JsonProperty("size") String size,
			@JsonProperty("resolution") String resolution, @JsonProperty("heightAdjustable") Boolean heightAdjustable,
			@JsonProperty("pivot") Boolean pivot, @JsonProperty("purchasedOn") LocalDate purchasedOn,
			@JsonProperty("warrantyUntil") LocalDate warrantyUntil, @JsonProperty("status") EquipmentStatus status,
			@JsonProperty("disposedOn") LocalDate disposedOn, @JsonProperty("note") String note,
			@JsonProperty("version") Integer version) {
		// status・version がないときは、JSON の形の誤りと同じ 400（errors は null）にする（C-04 の12章の No.3）。
		// ここで投げた例外は、JSON の読み取りの誤り（HttpMessageNotReadableException）として扱われる
		if (status == null) {
			throw new IllegalArgumentException("status がありません");
		}
		if (version == null) {
			throw new IllegalArgumentException("version がありません");
		}
		this.categoryId = categoryId;
		this.maker = TextInputs.stripToNull(maker);
		this.model = TextInputs.stripToNull(model);
		this.serialNo = TextInputs.stripToNull(serialNo);
		this.size = TextInputs.stripToNull(size);
		this.resolution = TextInputs.stripToNull(resolution);
		this.heightAdjustable = heightAdjustable;
		this.pivot = pivot;
		this.purchasedOn = purchasedOn;
		this.warrantyUntil = warrantyUntil;
		this.status = status;
		this.disposedOn = disposedOn;
		this.note = TextInputs.stripToNull(note);
		this.version = version;
	}
}

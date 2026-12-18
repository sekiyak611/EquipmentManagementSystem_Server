package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.controller;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.Getter;

/**
 * C-08 で画面から受け取る値と、形式のチェック（詳細設計 equipment/management/C-08_総務の返却登録.md の2.3・6章。画面設計 11章の返却の登録ダイアログ）。
 * 返却日が今日以前か・貸出日以降かは、今日の日付と貸出履歴の貸出日が要るので Validator で確かめる。
 * 日付の形が違う・JSON が壊れているときは、errors なしの 400（HttpMessageNotReadableException）。
 */
@Getter
public class EquipmentManagementUpdateItemForManagerRestInDto {

	/** 返却日（必須。空のときの文は、画面設計 11章の返却日の文を使う。C-08 の12章の No.8） */
	@NotNull(message = "返却日は今日以前の日付を入力してください")
	private final LocalDate returnedOn;

	/** メモ（任意。200文字まで）。前後の空白を取り、空なら null（形式のチェックの前に直す） */
	@Size(max = 200, message = "メモは200文字以内で入力してください")
	private final String memo;

	@JsonCreator
	public EquipmentManagementUpdateItemForManagerRestInDto(@JsonProperty("returnedOn") LocalDate returnedOn,
			@JsonProperty("memo") String memo) {
		this.returnedOn = returnedOn;
		this.memo = TextInputs.stripToNull(memo);
	}
}

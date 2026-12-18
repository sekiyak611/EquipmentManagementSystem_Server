package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.controller;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;

/**
 * C-07 で画面から受け取る値と、形式のチェック（詳細設計 equipment/management/C-07_総務の貸出登録.md の2.3・6章。画面設計 11章の貸出の登録ダイアログ）。
 * 貸出のメモは受け取らない（送られても使わない）。日付の決まり（今日以前・前回の返却日以降・貸出日以降）は、今日の日付と備品の貸出履歴が要るので Validator で確かめる。
 * 日付の形が違う・JSON が壊れているときは、errors なしの 400（HttpMessageNotReadableException）。
 */
@Getter
public class EquipmentManagementEntryItemForManagerRestInDto {

	/** 借用者のユーザの内部ID（G-07 の候補の id。必須） */
	@NotNull(message = "借用者を選んでください")
	private final Long userId;

	/** 貸出日（必須。空のときの文は、画面設計 11章の貸出日の文を使う。C-07 の12章の No.8） */
	@NotNull(message = "貸出日は今日以前の日付を入力してください")
	private final LocalDate lentOn;

	/** 返却予定日（なくてもよい。null も同じ） */
	private final LocalDate dueOn;

	@JsonCreator
	public EquipmentManagementEntryItemForManagerRestInDto(@JsonProperty("userId") Long userId,
			@JsonProperty("lentOn") LocalDate lentOn, @JsonProperty("dueOn") LocalDate dueOn) {
		this.userId = userId;
		this.lentOn = lentOn;
		this.dueOn = dueOn;
	}
}

package jp.co.highjunk.equipment.api.equipment.mine.entry.item.controller;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Getter;

/**
 * B-02 で画面から受け取る値と、形式のチェック（詳細設計 equipment/mine/B-02_備品を借りる.md の2.3・6章）。
 * 貸出日・借用者は受け取らない（貸出日はサーバーが今日の日付を入れ、借用者はログインしている人。送られても使わない）。
 * 返却予定日が今日以降かは、今日の日付が要るので Validator で確かめる。
 */
@Getter
public class EquipmentMineEntryItemRestInDto {

	/** 借りる備品のID */
	private final long equipmentId;

	/** 返却予定日（なくてもよい。null も同じ） */
	private final LocalDate dueOn;

	@JsonCreator
	public EquipmentMineEntryItemRestInDto(@JsonProperty("equipmentId") Long equipmentId,
			@JsonProperty("dueOn") LocalDate dueOn) {
		// equipmentId がないときは、JSON の形の誤りと同じ 400（errors は null）にする（B-02 の12章の No.6）。
		// ここで投げた例外は、JSON の読み取りの誤り（HttpMessageNotReadableException）として扱われる
		if (equipmentId == null) {
			throw new IllegalArgumentException("equipmentId がありません");
		}
		this.equipmentId = equipmentId;
		this.dueOn = dueOn;
	}
}

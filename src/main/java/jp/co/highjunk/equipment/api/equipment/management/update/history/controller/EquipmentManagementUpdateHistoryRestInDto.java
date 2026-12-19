package jp.co.highjunk.equipment.api.equipment.management.update.history.controller;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.Getter;

/**
 * D-02 で画面から受け取る値と、形式のチェック（詳細設計 equipment/management/D-02_貸出履歴を直す.md の2.3・6章。画面設計 13章の「修正のダイアログ」）。
 * 形式のチェックの前に、メモの前後の空白を取り除き、空なら null にする（common.text.TextInputs）。
 * PUT は、全部の項目を送って置き換える形（送られなかった返却予定日・返却日・メモは、空になる）。備品のIDは受け取らない（備品は変えられない）。
 * 日付の決まり（今日以前・貸出日以降など）は、今日の日付と DB の値が要るので、Validator で確かめる。
 */
@Getter
public class EquipmentManagementUpdateHistoryRestInDto {

	/** 借用者のユーザの内部ID（必須） */
	@NotNull(message = "借用者を選んでください")
	private final Long userId;

	/** 貸出日（必須） */
	@NotNull(message = "貸出日は今日以前の日付を入力してください")
	private final LocalDate lentOn;

	/** 返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 返却日（なければ null＝貸出中） */
	private final LocalDate returnedOn;

	/** メモ（200文字まで。前後の空白を取ったあと。空なら null） */
	@Size(max = 200, message = "メモは200文字以内で入力してください")
	private final String memo;

	/** 画面（一覧）を開いたときに受け取った version（楽観ロック。API設計 2.7）。必須 */
	private final Integer version;

	@JsonCreator
	public EquipmentManagementUpdateHistoryRestInDto(@JsonProperty("userId") Long userId,
			@JsonProperty("lentOn") LocalDate lentOn, @JsonProperty("dueOn") LocalDate dueOn,
			@JsonProperty("returnedOn") LocalDate returnedOn, @JsonProperty("memo") String memo,
			@JsonProperty("version") Integer version) {
		// version がないときは、JSON の形の誤りと同じ 400（errors は null）にする（D-02 の12章の No.18。C-04 と同じ）。
		// ここで投げた例外は、JSON の読み取りの誤り（HttpMessageNotReadableException）として扱われる
		if (version == null) {
			throw new IllegalArgumentException("version がありません");
		}
		this.userId = userId;
		this.lentOn = lentOn;
		this.dueOn = dueOn;
		this.returnedOn = returnedOn;
		this.memo = TextInputs.stripToNull(memo);
		this.version = version;
	}
}

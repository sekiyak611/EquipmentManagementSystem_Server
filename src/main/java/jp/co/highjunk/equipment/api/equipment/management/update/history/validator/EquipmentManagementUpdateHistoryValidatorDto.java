package jp.co.highjunk.equipment.api.equipment.management.update.history.validator;

import java.time.LocalDate;
import java.util.List;

import jp.co.highjunk.equipment.dao.entity.Loan;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * D-02 の業務チェック（EquipmentManagementUpdateHistoryValidator）に渡す値。ServiceImpl が、読んだ値と受け取った値、今日の日付を入れる（CLAUDE.md 4.1。詳細設計 equipment/management/D-02_貸出履歴を直す.md の6章の表）。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementUpdateHistoryValidatorDto {

	/** 今日（ServiceImpl が Clock から取った日付。日本時間） */
	private final LocalDate today;

	/** 直す貸出履歴のID（ほかの履歴との並びの比べに使う） */
	private final long loanId;

	/** 送られた貸出日 */
	private final LocalDate lentOn;

	/** 送られた返却予定日（なければ null） */
	private final LocalDate dueOn;

	/** 送られた返却日（なければ null＝貸出中） */
	private final LocalDate returnedOn;

	/** 借用者を変えるか（送られた userId が、いまの借用者と違うか） */
	private final boolean userChanged;

	/** 借用者を変えるときと、返却日が空のときだけ意味を持つ：送られた userId の、削除されていないユーザが見つかったか */
	private final boolean userFound;

	/** 備品が削除済みか（備品の行が見つからなかったか） */
	private final boolean equipmentDeleted;

	/** 同じ備品の、ほかの貸出履歴（取り消されていないもの。直す履歴を除く。貸出日・IDの順。id・lentOn・returnedOn を使う） */
	private final List<Loan> otherLoans;
}

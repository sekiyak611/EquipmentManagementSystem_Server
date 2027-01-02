package jp.co.highjunk.equipment.api.equipment.management.update.history.validator;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.dao.entity.Loan;
import lombok.RequiredArgsConstructor;

/**
 * D-02 の業務チェック：借用者・貸出日・返却予定日・返却日の決まりと、同じ備品のほかの履歴との期間の重なり
 * （詳細設計 equipment/management/D-02_貸出履歴を直す.md の4章の 9・5章・6章）。
 * ServiceImpl が行を押さえたあとで読んだ値と、今日の日付を見て確かめるので、ServiceInDto のチェックではなく Validator で行う（CLAUDE.md 5章）。
 * 読むだけ（Mapper・Criteria を使わない。書き換えない）。警告はないので、validateWarning は作らない。
 */
@Component
@RequiredArgsConstructor
public class EquipmentManagementUpdateHistoryValidator {

	/** 借用者を選んでいない・いないときの文（E00023。メッセージ一覧） */
	public static final String BORROWER_REQUIRED = "借用者を選んでください";

	/** 貸出日が今日より後のときの文（E00024） */
	public static final String LENT_ON_FUTURE = "貸出日は今日以前の日付を入力してください";

	/** 返却予定日が貸出日より前のときの文（E00026） */
	public static final String DUE_ON_BEFORE_LENT_ON = "返却予定日は貸出日以降の日付を入力してください";

	/** 返却日が今日より後のときの文（E00027。S-08 の返却登録と同じ文。D-02 の12章の No.10） */
	public static final String RETURNED_ON_FUTURE = "返却日は今日以前の日付を入力してください";

	/** 返却日が貸出日より前のときの文（E00041） */
	public static final String RETURNED_ON_BEFORE_LENT_ON = "返却日は貸出日以降にしてください";

	/** 返却日を空にしたいが、新しい履歴がほかにあるときの文（E00042） */
	public static final String NEWER_LOAN_EXISTS = "この履歴より新しい履歴があるため、返却日は空にできません";

	/** 期間が重なるときの文のコード（{0} に重なる履歴の期間。例：2026/10/05〜2026/10/20。メッセージ一覧 E00043） */
	public static final String PERIOD_OVERLAP = "E00043";

	/** 備品が削除済みの履歴で、返却日を空にしたいときの文（E00098。D-02 の12章の No.19） */
	public static final String EQUIPMENT_DELETED_RETURNED_ON_EMPTY = "削除された備品の履歴は、返却日を空にできません";

	/** 削除されたユーザの履歴で、借用者を変えないまま返却日を空にしたいときの文のコード（E00123。D-02 の12章の No.20） */
	public static final String BORROWER_DELETED_RETURNED_ON_EMPTY = "E00123";

	private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");

	/** 貸出日の古い順、同じ日は ID の小さい順（履歴の新しさの並び。5章の No.6・7） */
	private static final Comparator<Loan> LOAN_ORDER = Comparator.comparing(Loan::getLentOn).thenComparing(Loan::getId);

	private final ErrorMessages errorMessages;

	/**
	 * 守れないものが2つ以上あるときは、入力欄の誤り（借用者・貸出日・返却予定日・返却日の順にまとめて）→ 期間の重なりの順に、先のものを投げる（D-02 の9章）。
	 * 1つの欄には、1つの文だけ返す（先に当たったもの）。
	 *
	 * @throws FieldErrorException   借用者・貸出日・返却予定日・返却日の誤り（400）
	 * @throws BusinessRuleException 同じ備品のほかの履歴と、期間が重なる（400。errors なし）
	 */
	public void validateError(EquipmentManagementUpdateHistoryValidatorDto validatorDto) {
		List<ErrorItem> errors = new ArrayList<>();
		LocalDate today = validatorDto.getToday();
		LocalDate lentOn = validatorDto.getLentOn();
		LocalDate dueOn = validatorDto.getDueOn();
		LocalDate returnedOn = validatorDto.getReturnedOn();

		// 借用者：変えるときだけ、登録されている（削除されていない）ユーザかを確かめる（変えないときは、削除済みのユーザのままでもよい）
		if (validatorDto.isUserChanged() && !validatorDto.isUserFound()) {
			errors.add(ErrorItem.ofField("userId", BORROWER_REQUIRED));
		}
		if (lentOn.isAfter(today)) {
			errors.add(ErrorItem.ofField("lentOn", LENT_ON_FUTURE));
		}
		if (dueOn != null && dueOn.isBefore(lentOn)) {
			errors.add(ErrorItem.ofField("dueOn", DUE_ON_BEFORE_LENT_ON));
		}
		if (returnedOn != null) {
			// 今日以前 → 貸出日以降の順に、先に当たったものだけ
			if (returnedOn.isAfter(today)) {
				errors.add(ErrorItem.ofField("returnedOn", RETURNED_ON_FUTURE));
			} else if (returnedOn.isBefore(lentOn)) {
				errors.add(ErrorItem.ofField("returnedOn", RETURNED_ON_BEFORE_LENT_ON));
			}
		} else if (validatorDto.isEquipmentDeleted()) {
			// 返却日を空にする直し：備品が削除済みなら断る（新しい履歴の確かめより先。1つの欄に1つの文。D-02 の12章の No.19）
			errors.add(ErrorItem.ofField("returnedOn", EQUIPMENT_DELETED_RETURNED_ON_EMPTY));
		} else if (!validatorDto.isUserChanged() && !validatorDto.isUserFound()) {
			// 削除されたユーザを、貸出中にしない（借用者を変えるときは、上の userId の誤り。D-02 の12章の No.20・21）
			errors.add(ErrorItem.ofField("returnedOn", BORROWER_DELETED_RETURNED_ON_EMPTY));
		} else if (existsNewerLoan(validatorDto)) {
			errors.add(ErrorItem.ofField("returnedOn", NEWER_LOAN_EXISTS));
		}
		if (!errors.isEmpty()) {
			throw new FieldErrorException(errors);
		}

		// 期間の重なり：日付が正しいときだけ確かめる（正しくないと、期間を比べられない）
		checkPeriodOverlap(validatorDto);
	}

	/** 直したあとの（貸出日、ID）より新しい履歴が、ほかにあるか（返却日を空にできるのは、いちばん新しい履歴だけ。5章の No.6）。 */
	private boolean existsNewerLoan(EquipmentManagementUpdateHistoryValidatorDto validatorDto) {
		for (Loan other : validatorDto.getOtherLoans()) {
			int compared = other.getLentOn().compareTo(validatorDto.getLentOn());
			if (compared > 0 || (compared == 0 && other.getId() > validatorDto.getLoanId())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 直したあとの履歴を、ほかの履歴と合わせて（貸出日、ID）の順に並べ、前のとなり・後ろのとなりと比べる（5章の No.7）。
	 * 前の履歴の返却日が空、または次の履歴の貸出日より後ろなら、重なる。前のとなりを先に確かめる。
	 */
	private void checkPeriodOverlap(EquipmentManagementUpdateHistoryValidatorDto validatorDto) {
		Loan fixed = new Loan();
		fixed.setId(validatorDto.getLoanId());
		fixed.setLentOn(validatorDto.getLentOn());
		fixed.setReturnedOn(validatorDto.getReturnedOn());

		List<Loan> all = new ArrayList<>(validatorDto.getOtherLoans());
		all.add(fixed);
		all.sort(LOAN_ORDER);
		int index = all.indexOf(fixed);

		if (index > 0) {
			Loan previous = all.get(index - 1);
			if (overlaps(previous, fixed)) {
				throw new BusinessRuleException(errorMessages.get(PERIOD_OVERLAP, formatPeriod(previous)));
			}
		}
		if (index < all.size() - 1) {
			Loan next = all.get(index + 1);
			if (overlaps(fixed, next)) {
				throw new BusinessRuleException(errorMessages.get(PERIOD_OVERLAP, formatPeriod(next)));
			}
		}
	}

	/** 前の履歴の返却日が空、または前の履歴の返却日が、次の履歴の貸出日より後ろなら、重なる（同じ日は重ならない）。 */
	private static boolean overlaps(Loan earlier, Loan later) {
		return earlier.getReturnedOn() == null || earlier.getReturnedOn().isAfter(later.getLentOn());
	}

	/** 重なる履歴の期間の文字（2026/10/05〜2026/10/20。返却日がなければ 2026/10/05〜。D-02 の12章の No.11） */
	private static String formatPeriod(Loan loan) {
		String from = loan.getLentOn().format(DISPLAY_DATE);
		return loan.getReturnedOn() == null ? from + "〜" : from + "〜" + loan.getReturnedOn().format(DISPLAY_DATE);
	}
}

package jp.co.highjunk.equipment.common.validation;

import java.util.ArrayList;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * ユーザのチェックで共通に使う道具（G-03 で使う。G-04 の email の重なりでも使う予定。CLAUDE.md 4.1）。
 */
public final class UserChecks {

	/** ユーザIDの重複禁止の名前（V1__create_tables.sql） */
	private static final String USER_CODE_UNIQUE_KEY = "uk_users_user_code_active";

	/** メールアドレスの重複禁止の名前（V1__create_tables.sql） */
	private static final String EMAIL_UNIQUE_KEY = "uk_users_email_active";

	private UserChecks() {
	}

	/**
	 * ユーザの重複禁止に当たった例外を、入力欄のエラーに変える（詳細設計 user/G-03_ユーザを登録する.md の6章 No.8・12章 No.8）。
	 * チェック（{@link UserCodeNotDuplicated}・{@link UserEmailNotDuplicated}）のあとで、
	 * ほかの人が同じユーザID・メールアドレスで先に登録していたときに起きる。
	 * どの重複禁止に当たったかを、例外の文の中の制約の名前で見分ける。見分けられなければ、受け取った例外をそのまま返す（投げ直すと 500）。
	 * MySQL は、1回の例外で1つの制約しか知らせないので、ふつうは1つの入力欄のエラーになる。念のため、2つとも見て、
	 * 両方の名前が入っていたときは、ServiceInDto の項目の順（userCode・email）に入れる。
	 */
	public static RuntimeException duplicateKeyToFieldError(DuplicateKeyException e) {
		String detail = String.valueOf(e.getMessage());
		List<ErrorItem> errors = new ArrayList<>();
		if (detail.contains(USER_CODE_UNIQUE_KEY)) {
			errors.add(ErrorItem.ofField("userCode", UserCodeNotDuplicated.MESSAGE));
		}
		if (detail.contains(EMAIL_UNIQUE_KEY)) {
			errors.add(ErrorItem.ofField("email", UserEmailNotDuplicated.MESSAGE));
		}
		return errors.isEmpty() ? e : new FieldErrorException(errors);
	}
}

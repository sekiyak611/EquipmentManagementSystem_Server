package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * メールアドレスが、削除されていないユーザと重ならないかのチェック（ServiceInDto の email に付ける。
 * 画面設計 18章、データ設計 5.1 の email_active）。守れなければ、その項目（email）の入力欄のエラー（400。payload は付けない）。
 * 削除済みのユーザのアドレスは使い直せる。メールアドレスは小文字にそろえて保存しているので、付ける値は、
 * 呼ぶ側が小文字にしたもの（G-03 は RestInDto が小文字にする。common.md 2章 No.8）。null は確かめない（守れている扱い）。
 * G-03 で使う（詳細設計 user/G-03_ユーザを登録する.md 6章の No.10）。自分を除いて確かめる G-04 は、この作りでは足りず、そのときに足す。
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = UserEmailNotDuplicatedCheck.class)
public @interface UserEmailNotDuplicated {

	/** メールアドレスが重なるときの文（画面設計 18章） */
	String MESSAGE = "このメールアドレスはすでに使われています";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}

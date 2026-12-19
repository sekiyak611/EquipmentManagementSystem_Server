package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * ユーザID（user_code）が、削除されていないユーザと重ならないかのチェック（ServiceInDto の userCode に付ける。
 * 画面設計 18章、データ設計 5.1）。守れなければ、その項目（userCode）の入力欄のエラー（400。payload は付けない）。
 * 削除済みのユーザのユーザIDは使い直せる。大文字と小文字は別のID（データベースの照合順序 utf8mb4_ja_0900_as_cs_ks で比べる）。
 * null は確かめない（守れている扱い）。G-03 で使う（詳細設計 user/G-03_ユーザを登録する.md 6章の No.9）。
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = UserCodeNotDuplicatedCheck.class)
public @interface UserCodeNotDuplicated {

	/** ユーザIDが重なるときの文（画面設計 18章） */
	String MESSAGE = "このユーザIDはすでに使われています";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}

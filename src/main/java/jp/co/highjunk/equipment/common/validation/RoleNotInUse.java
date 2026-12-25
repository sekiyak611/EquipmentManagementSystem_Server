package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * 権限を使っている人（削除されていないユーザ。ロックされている人も数える）がいないかのチェック
 * （機能一覧 8章の3、画面設計 20章。H-05）。ServiceInDto の権限のID に付ける。
 * 使い方：{@code @RoleNotInUse(payload = ServiceErrorType.BusinessRule.class)}（守れなければ 400）。
 * 文には人数が入る（E00072。1000人以上は「1,000人」）ので、message() を指定しても使わない。
 * ユーザは、ロックをかけない普通の読み方で数える。そのために、呼ぶ側は、先に権限の行を FOR UPDATE で押さえ、
 * READ_COMMITTED で確かめる（H-05 の8章）。
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = RoleNotInUseCheck.class)
public @interface RoleNotInUse {

	/** 使っている人がいて消せないときの文のコード（{0} は人数。画面設計 20章） */
	String MESSAGE = "E00072";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}

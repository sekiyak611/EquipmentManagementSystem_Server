package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * ユーザのID が、削除されていないユーザを指しているかのチェック（ServiceInDto のユーザのID に付ける。CLAUDE.md 5章）。
 * 使い方：{@code @UserExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)}（守れなければ 404）。
 * null は確かめない（守れている扱い）。読むだけで、行は押さえない（G-05・G-06 などで押さえる必要が出たら、forUpdate などを足す）。
 * G-02 で足した。G-04〜G-06 でも使う予定（詳細設計 user/G-02_ユーザ1人を返す.md 12章 No.2）。
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = UserExistsCheck.class)
public @interface UserExists {

	String message() default "対象が見つかりません。";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}

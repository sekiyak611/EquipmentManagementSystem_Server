package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * 権限のID が、一般社員の権限（is_default）でないかのチェック（機能一覧 8章の6、画面設計 20章。H-05）。
 * ServiceInDto の権限のID に付ける。
 * 使い方：{@code @RoleNotDefault(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.BusinessRule.class)}（守れなければ 400）。
 * null と、ない・削除済みの権限は確かめない（守れている扱い。あるかは {@link RoleExists} が確かめる）。読むだけで、行は押さえない。
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = RoleNotDefaultCheck.class)
public @interface RoleNotDefault {

	/** 一般社員の権限で消せないときの文のコード（画面設計 20章） */
	String MESSAGE = "E00073";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}

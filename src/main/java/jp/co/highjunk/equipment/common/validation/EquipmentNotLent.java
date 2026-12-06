package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * 備品のID の備品が、貸出中でないかのチェック（ServiceInDto の備品のID に付ける。詳細設計 common.md 3.21）。
 * 貸出中＝返却日が空で、取り消されていない貸出履歴がある（管理状態は問わない）。
 * 使い方：{@code @EquipmentNotLent(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.BusinessRule.class)}（守れなければ 400）。
 * {@code @EquipmentExists(forUpdate = true)} のあとに動かす（備品の行を押さえてから数えるため）。null は確かめない（守れている扱い）。
 * message にはコード（E00022）を持つ。GlobalExceptionHandler が errormessage.properties の文にする。
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = EquipmentNotLentCheck.class)
public @interface EquipmentNotLent {

	String message() default "E00022";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}

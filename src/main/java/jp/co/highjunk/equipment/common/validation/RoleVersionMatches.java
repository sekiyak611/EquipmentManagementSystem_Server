package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * 権限の version が、画面を開いたときと同じか（ほかの人が先に保存していないか）のチェック（楽観ロック。API設計 2.7）。
 * ServiceInDto のクラスに付け、ServiceInDto は {@link Target} を実装する。
 * 使い方：{@code @RoleVersionMatches(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.Conflict.class)}（守れなければ 409）。
 * 権限がない・削除済みのときは確かめない（{@link RoleExists} で先に確かめる）。
 */
@Documented
@java.lang.annotation.Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = RoleVersionMatchesCheck.class)
public @interface RoleVersionMatches {

	/** ほかの人が先に保存していたときの文のコード（errormessage.properties） */
	String MESSAGE = "E00075";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	/** このチェックを付ける ServiceInDto が持つ値。 */
	interface Target {

		/** 権限のID */
		Long getId();

		/** 画面を開いたときに受け取った version */
		Integer getVersion();
	}
}

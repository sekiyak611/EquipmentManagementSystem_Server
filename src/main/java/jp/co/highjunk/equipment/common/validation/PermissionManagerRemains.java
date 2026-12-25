package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jp.co.highjunk.equipment.common.constant.PermissionCode;

/**
 * 権限の権限項目を変えても、「権限を管理する」（PERMISSION_MANAGE）を持つ人が残るかのチェック
 * （機能一覧 8章の4。詳細設計 role/H-04_権限を変える.md の5章の No.7）。
 * ServiceInDto のクラスに付け、ServiceInDto は {@link Target} を実装する。
 * 使い方：{@code @PermissionManagerRemains(payload = ServiceErrorType.BusinessRule.class)}（守れなければ 400）。
 *
 * <p>数えるだけで、行は押さえない。同時に変えて0人になるのを防ぐには、呼ぶ側が、順番の行を押さえ、
 * READ_COMMITTED で確かめる（H-04 の8章）。
 */
@Documented
@java.lang.annotation.Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PermissionManagerRemainsCheck.class)
public @interface PermissionManagerRemains {

	/** 権限を管理できる人がいなくなるときの文のコード（errormessage.properties） */
	String MESSAGE = "E00074";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	/** このチェックを付ける ServiceInDto が持つ値。 */
	interface Target {

		/** 変える権限のID */
		Long getId();

		/** 変えたあとの権限項目（全部） */
		List<PermissionCode> getPermissionCodes();
	}
}

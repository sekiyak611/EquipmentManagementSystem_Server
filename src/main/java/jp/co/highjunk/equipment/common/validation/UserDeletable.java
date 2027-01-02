package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * ユーザを削除できるかのチェック（画面設計 17章。詳細設計 user/G-05_ユーザを削除する.md の5章の No.1〜3）。
 * 自分自身 → 借りている備品がある → 「権限を管理する」を持つ人がいなくなる、の順に確かめ、最初に当たった1つの文だけを返す。
 * ServiceInDto のクラスに付け、ServiceInDto は {@link Target} を実装する。
 * 使い方：{@code @UserDeletable(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.BusinessRule.class)}
 * （守れなければ 400）。ユーザがいるかは {@link UserExists} で先に確かめる（ユーザがいなければ、守れている扱い）。
 *
 * <p>読むだけで、行は押さえない。呼ぶ側が、順番の行と、削除するユーザの行を押さえ、READ_COMMITTED で確かめる（G-05 の8章）。
 */
@Documented
@java.lang.annotation.Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = UserDeletableCheck.class)
public @interface UserDeletable {

	/** 自分自身を削除しようとしたときの文のコード（errormessage.properties） */
	String SELF = "E00063";

	/** 借りている備品があるときの文のコード */
	String HAS_LOAN = "E00062";

	/** 権限を管理できる人がいなくなるときの文のコード */
	String NO_MANAGER = "E00064";

	/** 実際の文は、当たった決まりのコードに差し替える */
	String message() default SELF;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	/** このチェックを付ける ServiceInDto が持つ値。 */
	interface Target {

		/** 削除するユーザのID */
		Long getId();

		/** 削除の操作をする人のID */
		Long getLoginUserId();
	}
}

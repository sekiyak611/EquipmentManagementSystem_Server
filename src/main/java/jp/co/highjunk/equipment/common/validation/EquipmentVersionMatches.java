package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * 備品の version が、画面を開いたときと同じか（ほかの人が先に保存していないか）のチェック（楽観ロック。API設計 2.7）。
 * ServiceInDto のクラスに付け、ServiceInDto は {@link Target} を実装する（C-04。詳細設計 equipment/management/C-04_備品を変える.md）。
 * 使い方：{@code @EquipmentVersionMatches(groups = ServiceCheckOrder.Second.class, payload = ServiceErrorType.Conflict.class)}（守れなければ 409）。
 * 備品がない・削除済みのときは確かめない（{@link EquipmentExists} で先に確かめる）。
 * {@code @EquipmentExists(forUpdate = true)} のあとに動かす（備品の行を押さえてから読むので、最新の version を見る）。
 */
@Documented
@java.lang.annotation.Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = EquipmentVersionMatchesCheck.class)
public @interface EquipmentVersionMatches {

	/** ほかの人が先に保存していたときの文（メッセージ一覧 E00040） */
	String MESSAGE = "ほかの人が先にこの備品を更新しました。画面を開き直して、最新の内容を確かめてください。";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	/** このチェックを付ける ServiceInDto が持つ値。 */
	interface Target {

		/** 備品のID */
		Long getId();

		/** 画面を開いたときに受け取った version */
		Integer getVersion();
	}
}

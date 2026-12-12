package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;

/**
 * 管理状態を廃棄（DISPOSED）にするとき、その備品が貸出中でないかのチェック（C-04。詳細設計 equipment/management/C-04_備品を変える.md）。
 * ServiceInDto のクラスに付け、ServiceInDto は {@link Target} を実装する。守れないときの誤りは、管理状態（status）の入力欄のエラーにする（400）。
 * 使い方：{@code @EquipmentNotLentWhenDisposed}（groups・payload なし＝入力欄のエラー）。
 * 管理状態が廃棄でないとき（不明にするときを含む）は確かめない。貸出中＝返却日が空で、取り消されていない貸出履歴がある。
 * {@code @EquipmentExists(forUpdate = true)} のあとに動かす（備品の行を押さえてから数えるため）。
 */
@Documented
@java.lang.annotation.Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = EquipmentNotLentWhenDisposedCheck.class)
public @interface EquipmentNotLentWhenDisposed {

	/** 貸出中の備品を廃棄にしようとしたときの文（画面設計 12章。メッセージ一覧 E00036） */
	String MESSAGE = "貸出中の備品は廃棄にできません。先に返却を登録してください";

	String message() default MESSAGE;

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	/** このチェックを付ける ServiceInDto が持つ値。 */
	interface Target {

		/** 備品のID */
		Long getId();

		/** 変えたあとの管理状態 */
		EquipmentStatus getStatus();
	}
}

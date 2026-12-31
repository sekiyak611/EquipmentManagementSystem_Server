package jp.co.highjunk.equipment.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * アップロードする CSV のファイルの形式のチェック（詳細設計 common.md 3.25）。RestInDto の MultipartFile に付ける。
 * 1つだけメッセージを出す。順番は、選んでいない（E00045）→ 拡張子が .csv でない（E00046）→ 大きすぎる（E00047）。
 * 大きさの上限は、設定値 app.csv-max-size。
 */
@Documented
@java.lang.annotation.Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = CsvFileCheck.class)
public @interface CsvFile {

	String message() default "E00045";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};
}

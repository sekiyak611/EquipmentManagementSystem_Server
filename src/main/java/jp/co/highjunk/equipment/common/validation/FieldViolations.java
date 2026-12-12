package jp.co.highjunk.equipment.common.validation;

import jakarta.validation.ConstraintValidatorContext;

/**
 * クラスに付けたチェックの誤りを、入力欄（field）のエラーとして出すための道具（common.validation の中だけで使う）。
 * 種別（K-02・K-03）と備品（C-04）のチェックで共通に使う。
 */
final class FieldViolations {

	private FieldViolations() {
	}

	/** クラスに付けたチェックの誤りを、入力欄（field）のエラーとして出す。文は、チェック用アノテーションの message。 */
	static void add(ConstraintValidatorContext context, String field) {
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
				.addPropertyNode(field).addConstraintViolation();
	}
}

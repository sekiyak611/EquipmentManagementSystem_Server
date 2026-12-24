package jp.co.highjunk.equipment.common.validation;

import java.util.List;

import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * 権限のチェックで共通に使う道具（H-03 で使う。H-04 でも使う予定）。
 */
public final class RoleChecks {

	/** 名前の重複禁止の名前（V1__create_tables.sql） */
	private static final String NAME_UNIQUE_KEY = "uk_roles_name_active";

	private RoleChecks() {
	}

	/**
	 * 権限の重複禁止に当たった例外を、入力欄のエラーに変える（詳細設計 role/H-03_権限を作る.md の4章の8）。
	 * チェック（{@link RoleNameNotDuplicated}）のあとで、ほかの人が同じ名前の権限を足していたときに起きる。
	 * どの重複禁止に当たったかを、例外の文の中の制約の名前で見分ける。見分けられなければ、受け取った例外をそのまま返す（投げ直すと 500）。
	 */
	public static RuntimeException duplicateKeyToFieldError(DuplicateKeyException e) {
		if (!String.valueOf(e.getMessage()).contains(NAME_UNIQUE_KEY)) {
			return e;
		}
		return new FieldErrorException(List.of(ErrorItem.ofField("name", RoleNameNotDuplicated.MESSAGE)));
	}
}

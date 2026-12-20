package jp.co.highjunk.equipment.api.user.entry.item.validator;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * G-03 の業務チェック（UserEntryItemValidator）に渡す値。Registrar が、ServiceInDto の値を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class UserEntryItemValidatorDto {

	/** ログインしている人が PERMISSION_MANAGE を持つか */
	private final boolean roleManager;

	/** 受け取った権限のID。入っていないときは null */
	private final Long roleId;
}

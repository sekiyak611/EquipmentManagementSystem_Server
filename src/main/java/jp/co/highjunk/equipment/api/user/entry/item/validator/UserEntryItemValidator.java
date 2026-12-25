package jp.co.highjunk.equipment.api.user.entry.item.validator;

import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;

/**
 * G-03 の業務チェック：権限を選ぶ人（PERMISSION_MANAGE を持つ人）は、roleId を入れる（詳細設計 user/G-03_ユーザを登録する.md の5章 No.4・6章 No.12）。
 * 読むだけ（DB は読まない）。
 */
@Component
public class UserEntryItemValidator {

	/**
	 * 権限を選ぶ人が roleId を入れていないときの文（画面設計 18章）。
	 * 確かめたあと、足すまでの間に権限が削除されたときも、同じ文にする（UserEntryItemRegistrar）。
	 */
	public static final String ROLE_REQUIRED = "権限を選んでください";

	/**
	 * 権限を選べる人（roleManager が true）が、roleId を入れていなければ誤り。
	 *
	 * @throws FieldErrorException 守れないとき（400。field は roleId）
	 */
	public void validateError(UserEntryItemValidatorDto validatorDto) {
		if (validatorDto.isRoleManager() && validatorDto.getRoleId() == null) {
			throw new FieldErrorException(List.of(ErrorItem.ofField("roleId", ROLE_REQUIRED)));
		}
	}
}

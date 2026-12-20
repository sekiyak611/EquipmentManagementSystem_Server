package jp.co.highjunk.equipment.api.user.entry.item.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import jp.co.highjunk.equipment.common.validation.RoleExists;
import jp.co.highjunk.equipment.common.validation.UserCodeNotDuplicated;
import jp.co.highjunk.equipment.common.validation.UserEmailNotDuplicated;
import lombok.Getter;

/**
 * G-03 で Service に渡す値と、DB との整合性のチェック（詳細設計 user/G-03_ユーザを登録する.md の2.5・6章の No.9〜11）。
 * Controller が、RestInDto・ログインしている人の内部ID・その人が PERMISSION_MANAGE を持つかから作る（CLAUDE.md 5章）。
 * 警告は使わない（super の第2引数は false）。errors の並びは、この項目の順（userCode・email・roleId）。
 * どのチェックも payload を付けないので、守れなければ、入力欄のエラー（400）になる。
 */
@Getter
public class UserEntryItemServiceInDto extends BaseServiceInDto {

	/** ユーザID（前後の空白を取り除いたもの） */
	@UserCodeNotDuplicated
	private final String userCode;

	/** 氏名（前後の空白を取り除いたもの） */
	private final String name;

	/** メールアドレス（前後の空白を取り除き、小文字にしたもの） */
	@UserEmailNotDuplicated
	private final String email;

	/** 権限のID。入っていないときは null（null は確かめない） */
	@RoleExists(message = "権限を選んでください")
	private final Long roleId;

	/** ログインしている人が PERMISSION_MANAGE を持つか（持つ人は、roleId が要る。持たない人は、一般社員の権限になる） */
	private final boolean roleManager;

	public UserEntryItemServiceInDto(String userCode, String name, String email, Long roleId, boolean roleManager,
			Long loginUserId) {
		super(loginUserId, false);
		this.userCode = userCode;
		this.name = name;
		this.email = email;
		this.roleId = roleId;
		this.roleManager = roleManager;
	}
}

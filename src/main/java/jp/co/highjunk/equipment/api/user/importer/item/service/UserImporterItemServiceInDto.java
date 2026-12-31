package jp.co.highjunk.equipment.api.user.importer.item.service;

import jp.co.highjunk.equipment.common.validation.BaseServiceInDto;
import lombok.Getter;

/**
 * I-01 で Service に渡す値（詳細設計 user/I-01_ユーザのCSV取り込み.md の2.5）。
 * DB と照らす確かめは、行ごとに読んだ値が要るので、アノテーションではなく Validator で行う。
 */
@Getter
public class UserImporterItemServiceInDto extends BaseServiceInDto {

	/** CSV のファイルの中身 */
	private final byte[] content;

	/** ログインしている人が PERMISSION_MANAGE を持つか */
	private final boolean roleManager;

	public UserImporterItemServiceInDto(byte[] content, boolean roleManager, Long loginUserId) {
		super(loginUserId, false);
		this.content = content;
		this.roleManager = roleManager;
	}
}

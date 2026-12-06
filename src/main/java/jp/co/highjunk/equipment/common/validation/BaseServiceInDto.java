package jp.co.highjunk.equipment.common.validation;

import lombok.Getter;

/**
 * すべての ServiceInDto の親（詳細設計 common.md 3.21）。
 * 子の ServiceInDto は、コンストラクタを手で書き、{@code super(loginUserId, warningConfirmed)} を呼ぶ（Lombok の @SuperBuilder は使わない）。
 * チェック用アノテーションは付けない（子の項目だけを ServiceInDtoChecker が確かめる）。
 */
@Getter
public abstract class BaseServiceInDto {

	/** ログインしている人の内部ID（users.id）。変えた人（updated_by）に入れる。ログインなしで呼べる API では null */
	private final Long loginUserId;

	/** 警告を見たうえでの呼び出しか（API設計 2.4.1）。省略は false。警告が要る API だけが使う */
	private final boolean warningConfirmed;

	protected BaseServiceInDto(Long loginUserId, boolean warningConfirmed) {
		this.loginUserId = loginUserId;
		this.warningConfirmed = warningConfirmed;
	}
}

package jp.co.highjunk.equipment.api.user.entry.item.controller;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.Getter;

/**
 * G-03 で画面から受け取る値と、形式のチェック（詳細設計 user/G-03_ユーザを登録する.md の2.3・6章の No.1〜8）。
 * 形式のチェックの前に、ユーザID・氏名の前後の空白を取り除き、メールアドレスは前後の空白を取り除いて小文字にする
 * （12章の No.5。ユーザIDの大文字・小文字は直さない）。
 */
@Getter
public class UserEntryItemRestInDto {

	/** ユーザID（必須。30文字まで。半角の英数字だけ） */
	@NotBlank(message = "ユーザIDを入力してください")
	@Size(max = 30, message = "ユーザIDは30文字以内で入力してください")
	@Pattern(regexp = "[A-Za-z0-9]*", message = "ユーザIDは半角の英数字で入力してください")
	private final String userCode;

	/** 氏名（必須。50文字まで） */
	@NotBlank(message = "氏名を入力してください")
	@Size(max = 50, message = "氏名は50文字以内で入力してください")
	private final String name;

	/** メールアドレス（必須。254文字まで。メールアドレスの形） */
	@NotBlank(message = "メールアドレスを入力してください")
	@Size(max = 254, message = "メールアドレスの形が正しくありません")
	@Email(message = "メールアドレスの形が正しくありません")
	private final String email;

	/** 権限のID（権限を選べる人だけが入れる。入れないときは null） */
	private final Long roleId;

	@JsonCreator
	public UserEntryItemRestInDto(@JsonProperty("userCode") String userCode, @JsonProperty("name") String name,
			@JsonProperty("email") String email, @JsonProperty("roleId") Long roleId) {
		this.userCode = TextInputs.strip(userCode);
		this.name = TextInputs.strip(name);
		this.email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
		this.roleId = roleId;
	}
}

package jp.co.highjunk.equipment.api.user.importer.item.validator;

import java.util.List;
import java.util.Set;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * I-01 の業務チェックに渡す値。ServiceImpl が、直した行と、読んだ値を入れる（CLAUDE.md 4.1）。
 */
@Getter
@AllArgsConstructor
public class UserImporterItemValidatorDto {

	/** 読み飛ばす行を除いた行（行番号の順） */
	private final List<Row> rows;

	/** 取り込む人が PERMISSION_MANAGE を持つか */
	private final boolean roleManager;

	/** 行のユーザIDのうち、削除されていないユーザが使っているもの */
	private final Set<String> usedUserCodes;

	/** 行のメールアドレスのうち、削除されていないユーザが使っているもの */
	private final Set<String> usedEmails;

	/** 削除されていない権限の名前 */
	private final Set<String> roleNames;

	/**
	 * CSV の1行（使う列だけ。値は直したあと。列がなければ空の文字）。
	 * 形のチェックの印と文は、G-03 の RestInDto と同じ（S-15 と同じ判定になるようにする。6.2）。
	 */
	@Getter
	@AllArgsConstructor
	public static class Row {

		static final String USER_CODE_REQUIRED = "ユーザIDを入力してください";
		static final String USER_CODE_TOO_LONG = "ユーザIDは30文字以内で入力してください";
		static final String USER_CODE_NOT_ALNUM = "ユーザIDは半角の英数字で入力してください";
		static final String NAME_REQUIRED = "氏名を入力してください";
		static final String NAME_TOO_LONG = "氏名は50文字以内で入力してください";
		static final String EMAIL_REQUIRED = "メールアドレスを入力してください";
		static final String EMAIL_WRONG_FORM = "メールアドレスの形が正しくありません";

		/** 見出しを1行目として数えた行番号 */
		private final int rowNumber;

		@NotBlank(message = USER_CODE_REQUIRED)
		@Size(max = 30, message = USER_CODE_TOO_LONG)
		@Pattern(regexp = "[A-Za-z0-9]*", message = USER_CODE_NOT_ALNUM)
		private final String userCode;

		@NotBlank(message = NAME_REQUIRED)
		@Size(max = 50, message = NAME_TOO_LONG)
		private final String name;

		/** 小文字にしたメールアドレス */
		@NotBlank(message = EMAIL_REQUIRED)
		@Size(max = 254, message = EMAIL_WRONG_FORM)
		@Email(message = EMAIL_WRONG_FORM)
		private final String email;

		/** 権限の名前 */
		private final String roleName;
	}
}

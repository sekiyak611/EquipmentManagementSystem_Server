package jp.co.highjunk.equipment.api.role.entry.item.controller;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import jp.co.highjunk.equipment.common.constant.PermissionCode;
import jp.co.highjunk.equipment.common.text.TextInputs;
import lombok.Getter;

/**
 * H-03 で画面から受け取る値と、形式のチェック（詳細設計 role/H-03_権限を作る.md の2.3・6章）。
 * 形式のチェックの前に、名前の前後の空白を取り除き、権限項目のコードを PermissionCode に直す。
 */
@Getter
public class RoleEntryItemRestInDto {

	/** 名前（必須。30文字まで） */
	@NotBlank(message = "権限の名前を入力してください")
	@Size(max = 30, message = "権限の名前は30文字以内で入力してください")
	private final String name;

	/** 含める権限項目（必須。1つ以上。同じコードは1つにまとめてある） */
	@NotEmpty(message = "権限項目を1つ以上選んでください")
	private final List<PermissionCode> permissionCodes;

	@JsonCreator
	public RoleEntryItemRestInDto(@JsonProperty("name") String name,
			@JsonProperty("permissionCodes") List<String> permissionCodes) {
		this.name = TextInputs.strip(name);
		// 文字で受け取ってから直す（列挙型のまま受け取ると、数（並びの番号）も読めてしまうため。12章の No.8）。
		// 決めてある値でない文字・null の要素は、ここで例外になり、JSON の形の誤りと同じ 400（errors は null）になる
		this.permissionCodes = permissionCodes == null ? null
				: permissionCodes.stream().map(PermissionCode::valueOf).distinct().toList();
	}
}

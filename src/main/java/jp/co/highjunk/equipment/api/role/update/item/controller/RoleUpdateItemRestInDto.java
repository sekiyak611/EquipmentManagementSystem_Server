package jp.co.highjunk.equipment.api.role.update.item.controller;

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
 * H-04 で画面から受け取る値と、形式のチェック（詳細設計 role/H-04_権限を変える.md の2.3・6章）。
 * name・permissionCodes は H-03 と同じ決まりで、形式のチェックの前に直す。
 */
@Getter
public class RoleUpdateItemRestInDto {

	/** 名前（必須。30文字まで） */
	@NotBlank(message = "権限の名前を入力してください")
	@Size(max = 30, message = "権限の名前は30文字以内で入力してください")
	private final String name;

	/** 含める権限項目（必須。1つ以上。変えたあとの全部。同じコードは1つにまとめてある） */
	@NotEmpty(message = "権限項目を1つ以上選んでください")
	private final List<PermissionCode> permissionCodes;

	/** 画面を開いたときに受け取った version（楽観ロック。API設計 2.7）。必須 */
	private final Integer version;

	@JsonCreator
	public RoleUpdateItemRestInDto(@JsonProperty("name") String name,
			@JsonProperty("permissionCodes") List<String> permissionCodes, @JsonProperty("version") Integer version) {
		// version がないときは、JSON の形の誤りと同じ 400（errors は null）にする（12章の No.5）。
		// ここで投げた例外は、JSON の読み取りの誤り（HttpMessageNotReadableException）として扱われる
		if (version == null) {
			throw new IllegalArgumentException("version がありません");
		}
		this.name = TextInputs.strip(name);
		// 決めてある値でない文字・null の要素は、ここで例外になり、同じく 400（errors は null）になる
		this.permissionCodes = permissionCodes == null ? null
				: permissionCodes.stream().map(PermissionCode::valueOf).distinct().toList();
		this.version = version;
	}
}

package jp.co.highjunk.equipment.dao.entity.custom;

import lombok.Getter;
import lombok.Setter;

/**
 * 借用者の候補1件（UserCustomMapper#selectOptionsByKeyword で読んだ結果の1行。G-07）。
 * テーブルの1行ではない（必要な3列だけ）ので、MyBatis Generator は作らない。手で書く Mapper の結果の形は dao.entity.custom に置く（CLAUDE.md 4.1）。
 */
@Getter
@Setter
public class UserOption {

	/** ユーザのID（users.id） */
	private Long id;

	/** 氏名（users.name） */
	private String name;

	/** メールアドレス（users.email。小文字で保存されている） */
	private String email;
}

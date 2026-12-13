package jp.co.highjunk.equipment.api.role.search.itemlist.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * H-06 で返す権限項目の1件（詳細設計 role/H-06_権限項目の一覧.md の3章）。data にこれの配列を入れる。
 */
@Getter
@AllArgsConstructor
public class RoleSearchItemListRestOutDto {

	/** 権限項目のコード（データ設計 5.3。H-02 の permissionCodes の値と同じ） */
	private final String code;

	/** 画面に出す名前（S-17 のチェックの名前）。説明としても使う（H-06 の12章 No.1） */
	private final String name;

	/** 区分（備品／貸出／確認／ユーザ・権限）。permissions.group_name の値（H-06 の12章 No.5） */
	private final String group;
}

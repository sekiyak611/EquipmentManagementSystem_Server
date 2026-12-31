package jp.co.highjunk.equipment.api.user.importer.item.model;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * I-01 で返す値（詳細設計 user/I-01_ユーザのCSV取り込み.md の3.1）。
 */
@Getter
@AllArgsConstructor
public class UserImporterItemRestOutDto {

	/** 登録した件数 */
	private final int createdCount;
}

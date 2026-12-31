package jp.co.highjunk.equipment.api.user.importer.item.controller;

import org.springframework.web.multipart.MultipartFile;

import jp.co.highjunk.equipment.common.validation.CsvFile;
import lombok.Getter;
import lombok.Setter;

/**
 * I-01 で画面から受け取る値と、形式のチェック（詳細設計 user/I-01_ユーザのCSV取り込み.md の2.3・6.1）。
 * multipart の値を入れるために、setter を持つ。
 */
@Getter
@Setter
public class UserImporterItemRestInDto {

	/** ユーザの一覧の CSV。選んでいるか・拡張子・大きさを確かめる（E00045〜E00047） */
	@CsvFile
	private MultipartFile file;
}

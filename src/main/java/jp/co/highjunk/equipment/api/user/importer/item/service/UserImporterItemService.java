package jp.co.highjunk.equipment.api.user.importer.item.service;

import jp.co.highjunk.equipment.api.user.importer.item.model.UserImporterItemRestOutDto;

/**
 * I-01 ユーザのCSVを取り込むの業務の処理（中身は UserImporterItemServiceImpl。詳細設計 user/I-01_ユーザのCSV取り込み.md）。
 */
public interface UserImporterItemService {

	/**
	 * CSV のユーザを、まとめて登録する。1行でも誤りがあれば、何も登録しない。DM は送らず、パスワード設定用のリンクも作らない。
	 *
	 * @throws jp.co.highjunk.equipment.common.error.FieldErrorException ファイルが読めない・1行目が違う（400）
	 * @throws jp.co.highjunk.equipment.common.error.CsvErrorException 行に誤りがある（400）
	 */
	UserImporterItemRestOutDto importCsv(UserImporterItemServiceInDto serviceInDto);
}

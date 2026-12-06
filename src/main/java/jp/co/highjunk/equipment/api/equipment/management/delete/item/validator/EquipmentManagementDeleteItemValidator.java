package jp.co.highjunk.equipment.api.equipment.management.delete.item.validator;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.WarningException;

/**
 * C-05 の業務チェック：管理状態が「廃棄」「不明」の備品を削除するときの警告（詳細設計 equipment/management/C-05_備品を削除する.md の5・6章）。
 * ServiceImpl が読んだ管理状態が要るので、ServiceInDto のチェックではなく Validator で確かめる（CLAUDE.md 5章）。読むだけ。
 * エラー用の validateError は作らない（この API のエラーは、すべて ServiceInDto で確かめられるため）。
 */
@Component
public class EquipmentManagementDeleteItemValidator {

	/** 管理状態が「廃棄」のときの警告のコード（メッセージ一覧 3章 S-08。文は errormessage.properties） */
	public static final String WARNING_DISPOSED = "W00088";

	/** 管理状態が「不明」のときの警告のコード */
	public static final String WARNING_MISSING = "W00089";

	/**
	 * 警告を見ていない（warningConfirmed が false）のに、管理状態が「廃棄」「不明」なら、警告を投げる。
	 * 見たあと（true）は、何もせずに戻る。
	 *
	 * @throws WarningException 警告があるとき（削除しない。200 と警告の形で返す）
	 */
	public void validateWarning(EquipmentManagementDeleteItemValidatorDto validatorDto) {
		if (validatorDto.isWarningConfirmed()) {
			return;
		}
		List<String> warnings = new ArrayList<>();
		if (validatorDto.getStatus() == EquipmentStatus.DISPOSED) {
			warnings.add(WARNING_DISPOSED);
		} else if (validatorDto.getStatus() == EquipmentStatus.MISSING) {
			warnings.add(WARNING_MISSING);
		}
		if (!warnings.isEmpty()) {
			throw new WarningException(warnings);
		}
	}
}

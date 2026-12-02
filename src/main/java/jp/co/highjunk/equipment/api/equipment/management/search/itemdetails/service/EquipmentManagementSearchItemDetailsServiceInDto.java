package jp.co.highjunk.equipment.api.equipment.management.search.itemdetails.service;

import jp.co.highjunk.equipment.common.validation.EquipmentExists;
import jp.co.highjunk.equipment.common.validation.ServiceCheckOrder;
import jp.co.highjunk.equipment.common.validation.ServiceErrorType;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * C-02 で Service に渡す値と、DB との整合性のチェック（詳細設計 equipment/management/C-02_備品1件を返す.md の2.5・6章）。
 * Controller が、パスの備品のID から作る（CLAUDE.md 5章）。読むだけなので、ログインしている人のユーザIDは入れない。
 */
@Getter
@AllArgsConstructor
public class EquipmentManagementSearchItemDetailsServiceInDto {

	/** 備品のID（パスの値）。削除されていない備品を指していなければ 404 */
	@EquipmentExists(groups = ServiceCheckOrder.First.class, payload = ServiceErrorType.NotFound.class)
	private final Long id;
}

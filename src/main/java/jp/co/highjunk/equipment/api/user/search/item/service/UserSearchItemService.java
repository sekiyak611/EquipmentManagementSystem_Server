package jp.co.highjunk.equipment.api.user.search.item.service;

import jp.co.highjunk.equipment.api.user.search.item.model.UserSearchItemRestOutDto;

/**
 * G-01 ユーザを探すの業務の処理（中身は UserSearchItemServiceImpl。詳細設計 user/G-01_ユーザを探す.md）。
 */
public interface UserSearchItemService {

	/** 条件に合うユーザの、指定したページを返す。 */
	UserSearchItemRestOutDto search(UserSearchItemServiceInDto serviceInDto);
}

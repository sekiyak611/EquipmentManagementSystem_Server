package jp.co.highjunk.equipment.api.user.search.itemdetails.service;

import jp.co.highjunk.equipment.api.user.search.itemdetails.model.UserSearchItemDetailsRestOutDto;

/**
 * G-02 ユーザ1人を返すの業務の処理（中身は UserSearchItemDetailsServiceImpl。詳細設計 user/G-02_ユーザ1人を返す.md）。
 */
public interface UserSearchItemDetailsService {

	/**
	 * 削除されていないユーザを1人返す。ロック中のユーザも返す。
	 * ユーザがいない・削除済みなら、404（NotFoundException）。
	 */
	UserSearchItemDetailsRestOutDto searchDetails(UserSearchItemDetailsServiceInDto serviceInDto);
}

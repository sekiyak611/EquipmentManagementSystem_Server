package jp.co.highjunk.equipment.api.user.search.itemlist.service;

import java.util.List;

import jp.co.highjunk.equipment.api.user.search.itemlist.model.UserSearchItemListRestOutDto;

/**
 * G-07 借用者の候補を探すの業務の処理（中身は UserSearchItemListServiceImpl。詳細設計 user/G-07_借用者の候補を探す.md）。
 */
public interface UserSearchItemListService {

	/** 氏名かメールアドレスに keyword を含む、削除されていないユーザを、氏名の順に最大20件返す。 */
	List<UserSearchItemListRestOutDto> search(UserSearchItemListServiceInDto serviceInDto);
}

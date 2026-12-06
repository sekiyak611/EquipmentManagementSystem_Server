package jp.co.highjunk.equipment.api.user.search.itemlist.service;

import java.util.List;

import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.api.user.search.itemlist.model.UserSearchItemListRestOutDto;
import jp.co.highjunk.equipment.common.text.LikeEscaper;
import jp.co.highjunk.equipment.dao.mapper.custom.UserCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * G-07 借用者の候補を探すの業務の処理の中身（詳細設計 user/G-07_借用者の候補を探す.md の4・5・7章）。
 * 読むだけで、SQL は1回なので @Transactional は付けない（8章）。
 */
@Service
@RequiredArgsConstructor
public class UserSearchItemListServiceImpl implements UserSearchItemListService {

	/** 返す候補の最大の件数（5章の No.4。G-07 の12章 No.8。設定値にはしない） */
	static final int OPTION_LIMIT = 20;

	private final UserCustomMapper userCustomMapper;

	@Override
	public List<UserSearchItemListRestOutDto> search(UserSearchItemListServiceInDto serviceInDto) {
		// keyword の % _ ! は、ふつうの文字として探す（5章の No.6。打ち消しは common.text の部品）
		String keywordPattern = serviceInDto.getKeyword() == null ? null
				: "%" + LikeEscaper.escape(serviceInDto.getKeyword()) + "%";
		return userCustomMapper.selectOptionsByKeyword(keywordPattern, OPTION_LIMIT).stream()
				.map(option -> new UserSearchItemListRestOutDto(option.getId(), option.getName(), option.getEmail()))
				.toList();
	}
}

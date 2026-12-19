package jp.co.highjunk.equipment.api.user.search.itemdetails.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.user.search.itemdetails.model.UserSearchItemDetailsRestOutDto;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * G-02 ユーザ1人を返すの業務の処理の中身（詳細設計 user/G-02_ユーザ1人を返す.md の4章）。
 * 読むだけだが、ServiceInDto のチェックと読み込みを同じ時点の内容にそろえるため、読み取り専用の
 * {@code @Transactional} を付ける（G-02 の8章・12章の No.3）。行は押さえない。
 */
@Service
@RequiredArgsConstructor
public class UserSearchItemDetailsServiceImpl implements UserSearchItemDetailsService {

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final UserCriteria userCriteria;

	@Override
	@Transactional(readOnly = true)
	public UserSearchItemDetailsRestOutDto searchDetails(UserSearchItemDetailsServiceInDto serviceInDto) {
		serviceInDtoChecker.check(serviceInDto);

		User user = userCriteria.findById(serviceInDto.getId());
		if (user == null) {
			// 確かめたあとに読めないことは、同じまとまりの中では起きない。起きたら見つからない扱いにする（12章の No.4）
			throw new NotFoundException();
		}
		// ロック中のユーザも返す（locked_at は条件にしない。12章の No.9）。返す列は6つだけ
		return new UserSearchItemDetailsRestOutDto(user.getId(), user.getUserCode(), user.getName(), user.getEmail(),
				user.getRoleId(), user.getVersion());
	}
}

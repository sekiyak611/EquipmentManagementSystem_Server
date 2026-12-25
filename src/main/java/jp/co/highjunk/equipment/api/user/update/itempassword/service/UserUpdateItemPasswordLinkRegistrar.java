package jp.co.highjunk.equipment.api.user.update.itempassword.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.constant.PasswordLinkPurpose;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.common.passwordlink.IssuedPasswordLink;
import jp.co.highjunk.equipment.common.passwordlink.PasswordLinkIssuer;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * G-06：ユーザを確かめてから、パスワード設定用のリンクを作るまでを、1つのまとまり（transaction）で行う
 * （詳細設計の4章の4・8章）。
 * ServiceImpl から分けた理由：Slack の送信を、このまとまりが確定したあとにするため（CLAUDE.md 5章）。
 */
@Component
@RequiredArgsConstructor
public class UserUpdateItemPasswordLinkRegistrar {

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final UserCriteria userCriteria;

	private final PasswordLinkIssuer passwordLinkIssuer;

	/**
	 * パスワード設定用のリンク（用途 RESEND）を作る。前のリンクは無効になる。users は書き換えない。
	 *
	 * @throws NotFoundException ユーザがいない・削除されているとき（404）
	 */
	@Transactional
	public UserUpdateItemPasswordIssued register(UserUpdateItemPasswordServiceInDto serviceInDto) {
		// ユーザの行を、このまとまりの最初の読みで押さえる（詳細設計 common.md 3.14 の呼ぶ側の決まり）。
		// 同じ人への別のリンクは、ここで順に進み、あとに作ったリンクだけが有効になる
		userCriteria.findIdByIdForUpdateIncludingDeleted(serviceInDto.getId());
		serviceInDtoChecker.check(serviceInDto);
		User user = userCriteria.findById(serviceInDto.getId());
		if (user == null) {
			throw new NotFoundException();
		}
		IssuedPasswordLink link = passwordLinkIssuer.issue(user.getId(), PasswordLinkPurpose.RESEND);
		return new UserUpdateItemPasswordIssued(user, link);
	}
}

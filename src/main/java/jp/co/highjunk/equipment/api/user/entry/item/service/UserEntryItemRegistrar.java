package jp.co.highjunk.equipment.api.user.entry.item.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.api.user.entry.item.validator.UserEntryItemValidator;
import jp.co.highjunk.equipment.api.user.entry.item.validator.UserEntryItemValidatorDto;
import jp.co.highjunk.equipment.common.constant.PasswordLinkPurpose;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.passwordlink.IssuedPasswordLink;
import jp.co.highjunk.equipment.common.passwordlink.PasswordLinkIssuer;
import jp.co.highjunk.equipment.common.validation.ServiceInDtoChecker;
import jp.co.highjunk.equipment.common.validation.UserChecks;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.Role;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * G-03：確かめから、ユーザを足す・パスワード設定用のリンクを作るまでを、1つのまとまり（transaction）で行う
 * （詳細設計 user/G-03_ユーザを登録する.md の4章の6・8章）。
 * ServiceImpl から分けた理由：Slack の送信を、このまとまりが確定したあとにするため（CLAUDE.md 5章）。
 * 呼ぶ順番は java.md 5章のとおり（Checker → 読む → Validator → 書き換え）。
 */
@Component
@RequiredArgsConstructor
public class UserEntryItemRegistrar {

	private final ServiceInDtoChecker serviceInDtoChecker;

	private final UserEntryItemValidator validator;

	private final UserCriteria userCriteria;

	private final RoleCriteria roleCriteria;

	private final PasswordLinkIssuer passwordLinkIssuer;

	private final Clock clock;

	/**
	 * ユーザを足し、パスワード設定用のリンク（用途 REGISTER）を作る。
	 *
	 * @throws jp.co.highjunk.equipment.common.error.FieldErrorException 重なり・権限がない・権限の入れ忘れ（400）。
	 *         同時に登録されて重複禁止に当たったときも（5章の No.8）
	 * @throws IllegalStateException 一般社員の権限が見つからない・削除されているとき（初期データが壊れている。500）
	 */
	@Transactional
	public UserEntryItemRegistered register(UserEntryItemServiceInDto serviceInDto) {
		serviceInDtoChecker.check(serviceInDto);
		validator.validateError(new UserEntryItemValidatorDto(serviceInDto.isRoleManager(), serviceInDto.getRoleId()));

		// 権限を選べない人は、一般社員（roles.is_default = true）の権限になる
		Long roleId = serviceInDto.getRoleId();
		if (!serviceInDto.isRoleManager()) {
			Role defaultRole = roleCriteria.findDefault();
			if (defaultRole == null) {
				throw new IllegalStateException("一般社員の権限（roles.is_default = true）が見つかりません");
			}
			roleId = defaultRole.getId();
		}
		lockRole(roleId, serviceInDto.isRoleManager());

		LocalDateTime now = LocalDateTime.now(clock);
		User user = new User();
		user.setUserCode(serviceInDto.getUserCode());
		user.setName(serviceInDto.getName());
		user.setEmail(serviceInDto.getEmail());
		user.setRoleId(roleId);
		user.setCreatedAt(now);
		user.setCreatedBy(serviceInDto.getLoginUserId());
		user.setUpdatedAt(now);
		user.setUpdatedBy(serviceInDto.getLoginUserId());
		try {
			// パスワード・ロック・削除の列は入れず、空にする。failed_login_count・version はテーブルの初期値（0）になる
			userCriteria.insert(user);
		} catch (DuplicateKeyException e) {
			// 確かめたあとに、ほかの人が同じユーザID・メールアドレスで先に登録していた（5章の No.8）
			throw UserChecks.duplicateKeyToFieldError(e);
		}

		IssuedPasswordLink link = passwordLinkIssuer.issue(user.getId(), PasswordLinkPurpose.REGISTER);
		return new UserEntryItemRegistered(user, link);
	}

	/**
	 * ユーザに付ける権限の行を、users に足し終わるまで押さえる（詳細設計の4章の6-4・8章。ZPOP-471）。
	 * {@code @RoleExists} の確かめはロックをかけないので、そのあと足すまでの間に、権限が削除されうる。
	 */
	private void lockRole(long roleId, boolean roleManager) {
		if (roleCriteria.findIdByIdForShare(roleId) != null) {
			return;
		}
		if (!roleManager) {
			throw new IllegalStateException("一般社員の権限（roles.is_default = true）が削除されています");
		}
		throw new FieldErrorException("roleId", UserEntryItemValidator.ROLE_REQUIRED);
	}
}

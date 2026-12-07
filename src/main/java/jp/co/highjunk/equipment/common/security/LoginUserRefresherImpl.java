package jp.co.highjunk.equipment.common.security;

import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jp.co.highjunk.equipment.dao.criteria.RolePermissionCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.dao.entity.User;
import lombok.RequiredArgsConstructor;

/**
 * APIを呼ぶたびの権限項目の読み直し（LoginUserRefresher の中身。docs/API設計.md 2.2、詳細設計 common.md 3.10）。
 * API でない処理なので、common に置く（CLAUDE.md 4.1。2026-11-15 に auth から移した）。
 */
@Service
@RequiredArgsConstructor
public class LoginUserRefresherImpl implements LoginUserRefresher {

	private static final Logger log = LoggerFactory.getLogger(LoginUserRefresherImpl.class);

	private final UserCriteria userCriteria;

	private final RolePermissionCriteria rolePermissionCriteria;

	/**
	 * ログインしている人の今の権限項目。
	 * ユーザが削除された、またはログインした日時が session_valid_after より前なら、空（ログアウトさせる）。
	 */
	@Override
	public Optional<List<String>> currentPermissions(LoginUser loginUser) {
		User user = userCriteria.findById(loginUser.userId());
		if (user == null) {
			log.info("削除されたユーザのため、ログアウトさせました（userId={}）", loginUser.userId());
			return Optional.empty();
		}
		// session_valid_after は秒まで（DATETIME）なので、ログインした日時も秒までにそろえて比べる（詳細設計 common.md 3.10）
		if (user.getSessionValidAfter() != null
				&& loginUser.loggedInAt().truncatedTo(ChronoUnit.SECONDS).isBefore(user.getSessionValidAfter())) {
			log.info("パスワードが変わったため、ログアウトさせました（userId={}）", loginUser.userId());
			return Optional.empty();
		}
		return Optional.of(rolePermissionCriteria.listPermissionCodesByRoleId(user.getRoleId()));
	}
}

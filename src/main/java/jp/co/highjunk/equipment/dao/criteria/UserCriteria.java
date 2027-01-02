package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.User;
import jp.co.highjunk.equipment.dao.entity.UserExample;
import jp.co.highjunk.equipment.dao.entity.custom.RoleUserCount;
import jp.co.highjunk.equipment.dao.entity.custom.UserOption;
import jp.co.highjunk.equipment.dao.entity.custom.UserSearchCondition;
import jp.co.highjunk.equipment.dao.mapper.UserMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.UserCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * users（ユーザ）の DB の読み書き（詳細設計 criteria.md 4.1、common.md 3.22）。
 * ServiceImpl・チェック用アノテーションなどは、Mapper・Example を直接使わず、このクラスを呼ぶ。
 * deleted_at がある表なので、名前に IncludingDeleted がないものは、削除されていない行（deleted_at IS NULL）だけを対象にする
 * （例外は、詳細設計 criteria.md 3章の表のとおり）。
 * @Transactional は付けない（呼ぶ側のまとまりの中で動く）。業務の例外も投げない（0件・null を返す）。
 */
@Component
@RequiredArgsConstructor
public class UserCriteria {

	private final UserMapper userMapper;

	private final UserCustomMapper userCustomMapper;

	/**
	 * メールアドレスで、削除されていないユーザを1件読む。ない・削除済みなら null。
	 * メールアドレスは小文字にそろえて保存しているので、呼ぶ側が小文字にしてから渡す。
	 */
	public User findByEmail(String email) {
		UserExample example = new UserExample();
		example.createCriteria().andEmailEqualTo(email).andDeletedAtIsNull();
		List<User> rows = userMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** 削除されていないユーザがいるか（G-02 の @UserExists。RoleCriteria#existsById と同じ作り）。 */
	public boolean existsById(long id) {
		UserExample example = new UserExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return userMapper.countByExample(example) > 0;
	}

	/**
	 * ユーザID（user_code）が同じ、削除されていないユーザがいるか（G-03 の @UserCodeNotDuplicated）。
	 * 大文字と小文字は、照合順序（utf8mb4_ja_0900_as_cs_ks）で区別する。削除済みのユーザは数えない。
	 */
	public boolean existsByUserCode(String userCode) {
		UserExample example = new UserExample();
		example.createCriteria().andUserCodeEqualTo(userCode).andDeletedAtIsNull();
		return userMapper.countByExample(example) > 0;
	}

	/**
	 * ユーザを1行足す（G-03）。パスワード・ロック・削除の列は row に入れず、空（null）のままにする。
	 * failed_login_count と version は、データベースの初期値（0）になる（insertSelective は null の列を入れない）。
	 * user_code_active・email_active は生成列なので入れない。
	 * 重複禁止（uk_users_user_code_active・uk_users_email_active）に当たると、DuplicateKeyException はそのまま通す。
	 * row に、決まった id が入る。
	 *
	 * @return 足した件数（1）
	 */
	public int insert(User row) {
		return userMapper.insertSelective(row);
	}

	/**
	 * ユーザIDで、削除されていないユーザをまとめて読む（I-01）。大文字と小文字は区別する。userCodes が空なら、SQL を出さず空を返す。
	 */
	public List<User> listByUserCodes(Collection<String> userCodes) {
		if (userCodes.isEmpty()) {
			return List.of();
		}
		UserExample example = new UserExample();
		example.createCriteria().andUserCodeIn(List.copyOf(userCodes)).andDeletedAtIsNull();
		return userMapper.selectByExample(example);
	}

	/**
	 * メールアドレスで、削除されていないユーザをまとめて読む（I-01）。呼ぶ側が小文字にしてから渡す。
	 * emails が空なら、SQL を出さず空を返す。
	 */
	public List<User> listByEmails(Collection<String> emails) {
		if (emails.isEmpty()) {
			return List.of();
		}
		UserExample example = new UserExample();
		example.createCriteria().andEmailIn(List.copyOf(emails)).andDeletedAtIsNull();
		return userMapper.selectByExample(example);
	}

	/**
	 * 削除されていないユーザを、すべて読む（I-03。氏名を、空白を除いて照らし合わせるため）。行は押さえない。
	 */
	public List<User> listAll() {
		UserExample example = new UserExample();
		example.createCriteria().andDeletedAtIsNull();
		return userMapper.selectByExample(example);
	}

	/** 削除されていないユーザを1件読む。ない・削除済みなら null。 */
	public User findById(long id) {
		UserExample example = new UserExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		List<User> rows = userMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/**
	 * ID で、ユーザをまとめて読む。<strong>削除済みのユーザも読む</strong>（貸出履歴の借用者の氏名に、削除済みのユーザも出すため）。
	 * ids が空なら、SQL を出さず空を返す。
	 */
	public List<User> listByIdsIncludingDeleted(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		UserExample example = new UserExample();
		example.createCriteria().andIdIn(List.copyOf(ids));
		return userMapper.selectByExample(example);
	}

	/**
	 * ユーザの行を押さえる（FOR UPDATE）。<strong>削除済みの行も押さえる</strong>。同じ人への依頼を1つずつ処理するため。
	 * ロックは、呼んだ側のトランザクションが終わるまで続く。ない（行がない）なら null。
	 */
	public Long findIdByIdForUpdateIncludingDeleted(long id) {
		return userCustomMapper.selectIdForUpdate(id);
	}

	/**
	 * 削除されていないユーザの行を、ID の小さい順に共有ロックで読む（FOR SHARE。B-02・C-07・I-03・D-02）。
	 * 返らない ID は、削除されている（直前に削除された場合も）。ロックは、呼んだ側のトランザクションが終わるまで続く。
	 * ids が空なら、SQL を出さず空を返す。
	 */
	public List<Long> listIdsByIdsForShare(Collection<Long> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return userCustomMapper.selectIdsByIdsForShare(ids);
	}

	/**
	 * パスワードの間違いを1回数える（failed_login_count を 1 増やし、updated_at を now にする）。
	 * ロックされていない・削除されていない行だけが対象。
	 *
	 * @return 書き換えた件数（0 なら、もう数えられない）
	 */
	public int incrementFailedLoginCount(long id, LocalDateTime now) {
		return userCustomMapper.incrementFailedLoginCount(id, now);
	}

	/**
	 * アカウントをロックする（locked_at・updated_at に now）。locked_at が空の行だけを書き換える。
	 * 今の SQL は deleted_at を条件にしない（直前の incrementFailedLoginCount が、削除されていない行を選んでいる）。
	 *
	 * @return 書き換えた件数（0 なら、同時にロックされた）
	 */
	public int lockAccount(long id, LocalDateTime now) {
		User locked = new User();
		locked.setLockedAt(now);
		locked.setUpdatedAt(now);
		UserExample example = new UserExample();
		example.createCriteria().andIdEqualTo(id).andLockedAtIsNull();
		return userMapper.updateByExampleSelective(locked, example);
	}

	/**
	 * 失敗の回数を 0 に戻す（updated_at を now にする）。
	 * 今の SQL は deleted_at を条件にしない（ログインに成功した、削除されていない人だけに呼ぶ）。
	 */
	public int resetFailedLoginCount(long id, LocalDateTime now) {
		User reset = new User();
		reset.setFailedLoginCount(0);
		reset.setUpdatedAt(now);
		UserExample example = new UserExample();
		example.createCriteria().andIdEqualTo(id);
		return userMapper.updateByExampleSelective(reset, example);
	}

	/**
	 * 合言葉でパスワードを決める（A-06）。パスワードのハッシュ・session_valid_after・updated_at を書き換える。
	 *
	 * @return 書き換えた件数（0 なら、ユーザが削除された）
	 */
	public int updatePassword(long id, String passwordHash, LocalDateTime sessionValidAfter, LocalDateTime now) {
		return userCustomMapper.updatePassword(id, passwordHash, sessionValidAfter, now);
	}

	/**
	 * 自分のパスワードを変える（A-07）。読んだあとにパスワードが変わっていたら（expectedHash と違えば）、書き換えない。
	 *
	 * @return 書き換えた件数（0 なら、書き換えなかった）
	 */
	public int changePassword(long id, String expectedHash, String passwordHash, LocalDateTime sessionValidAfter,
			LocalDateTime now) {
		return userCustomMapper.changePassword(id, expectedHash, passwordHash, sessionValidAfter, now);
	}

	/**
	 * 削除されていないユーザを論理削除する（G-05）。version は新しい値を呼ぶ側が渡す。
	 *
	 * @return 書き換えた件数（0 なら、呼ぶ側が NotFoundException）
	 */
	public int markDeleted(long id, Long updatedBy, int version, LocalDateTime now) {
		User row = new User();
		row.setDeletedAt(now);
		row.setUpdatedAt(now);
		row.setUpdatedBy(updatedBy);
		row.setVersion(version);
		UserExample example = new UserExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return userMapper.updateByExampleSelective(row, example);
	}

	/** 条件に合うユーザの数（G-01）。 */
	public long countBySearch(UserSearchCondition condition) {
		return userCustomMapper.countBySearch(condition);
	}

	/** 条件に合うユーザ（G-01）。 */
	public List<User> listBySearch(UserSearchCondition condition) {
		return userCustomMapper.selectBySearch(condition);
	}

	/**
	 * 氏名にキーワードを含むユーザの ID（C-01。借用者の氏名で探す）。<strong>削除済みのユーザも読む</strong>。
	 * keywordPattern は、呼ぶ側が LIKE の特別な文字を打ち消して作る。
	 */
	public List<Long> listIdsByNameContainingIncludingDeleted(String keywordPattern) {
		return userCustomMapper.selectIdsByNameContaining(keywordPattern);
	}

	/**
	 * 氏名かメールアドレスにキーワードを含むユーザの ID（D-01。借用者で探す）。<strong>削除済みのユーザも読む</strong>。
	 * keywordPattern は、呼ぶ側が小文字にして、LIKE の特別な文字を打ち消し、前後に % を付けて作る。
	 */
	public List<Long> listIdsByNameOrEmailContainingIncludingDeleted(String keywordPattern) {
		return userCustomMapper.selectIdsByNameOrEmailContaining(keywordPattern);
	}

	/** 借用者の候補（G-07）。 */
	public List<UserOption> listOptionsByKeyword(String keywordPattern, int limit) {
		return userCustomMapper.selectOptionsByKeyword(keywordPattern, limit);
	}

	/** 削除されていないユーザの数を、権限ごとに数える（H-01）。ロックされている人も数える。人のいない権限は結果に出ない。 */
	public List<RoleUserCount> countGroupByRoleId() {
		return userCustomMapper.countGroupByRoleId();
	}

	/**
	 * その権限を使っている、削除されていないユーザの数（H-05）。ロックされている人も数える
	 * （{@link #countGroupByRoleId} と同じ人を数える）。行は押さえない。
	 */
	public long countByRoleId(long roleId) {
		UserExample example = new UserExample();
		example.createCriteria().andRoleIdEqualTo(roleId).andDeletedAtIsNull();
		return userMapper.countByExample(example);
	}
}

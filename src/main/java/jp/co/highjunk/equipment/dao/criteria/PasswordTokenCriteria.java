package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.PasswordToken;
import jp.co.highjunk.equipment.dao.entity.PasswordTokenExample;
import jp.co.highjunk.equipment.dao.mapper.PasswordTokenMapper;
import lombok.RequiredArgsConstructor;

/**
 * password_tokens（パスワード設定用のリンクの合言葉）の DB の読み書き（詳細設計 criteria.md 4.2、common.md 3.22）。
 * deleted_at がない表。@Transactional は付けない（呼ぶ側のまとまりの中で動く）。業務の例外も投げない。
 */
@Component
@RequiredArgsConstructor
public class PasswordTokenCriteria {

	private final PasswordTokenMapper passwordTokenMapper;

	/** リンクの合言葉を1行足す。 */
	public int insert(PasswordToken row) {
		return passwordTokenMapper.insert(row);
	}

	/**
	 * その人の、まだ使っていない・無効になっていないリンクを、すべて無効にする（revoked_at に now）。用途が違っても無効にする（3.14）。
	 * 2段階：①ロックをかけない普通の読みで、対象の id を集める。②1つもなければ書き換えず 0 を返す。あるときだけ、主キー（id）を
	 * 指定して書き換える。1つの UPDATE（user_id の条件）で書き換えると、0件のときも password_tokens の索引の隙間にロックがかかり、
	 * 同時に動く処理どうしの INSERT が待ち合ってデッドロックになるため（common.md 3.14 の3・3.23 の12。ZPOP-467）。
	 * 呼ぶ処理は、そのユーザの行を、まとまりの最初の読み書きで押さえてから呼ぶ（3.14 の呼ぶ側の決まり。足したばかりのユーザは除く）。
	 *
	 * @return 書き換えた件数
	 */
	public int revokeActiveByUserId(long userId, LocalDateTime now) {
		PasswordTokenExample find = new PasswordTokenExample();
		find.createCriteria().andUserIdEqualTo(userId).andUsedAtIsNull().andRevokedAtIsNull();
		List<Long> ids = passwordTokenMapper.selectByExample(find).stream().map(PasswordToken::getId).toList();
		if (ids.isEmpty()) {
			return 0;
		}
		PasswordToken revoked = new PasswordToken();
		revoked.setRevokedAt(now);
		PasswordTokenExample example = new PasswordTokenExample();
		example.createCriteria().andIdIn(ids).andUsedAtIsNull().andRevokedAtIsNull();
		return passwordTokenMapper.updateByExampleSelective(revoked, example);
	}

	/** その人の、その用途のリンクが、threshold より後に作られているか（A-04 の「5分に1回」の決まり）。 */
	public boolean existsCreatedAfter(long userId, String purpose, LocalDateTime threshold) {
		PasswordTokenExample example = new PasswordTokenExample();
		example.createCriteria().andUserIdEqualTo(userId).andPurposeEqualTo(purpose).andCreatedAtGreaterThan(threshold);
		return passwordTokenMapper.countByExample(example) > 0;
	}

	/** 合言葉のハッシュで、リンクを1件読む。なければ null（token_hash は一意）。 */
	public PasswordToken findByTokenHash(String tokenHash) {
		PasswordTokenExample example = new PasswordTokenExample();
		example.createCriteria().andTokenHashEqualTo(tokenHash);
		List<PasswordToken> rows = passwordTokenMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/**
	 * リンクを使用済みにする（used_at に now）。まだ使っていない・無効でない・期限内の行だけを書き換えるので、
	 * 同時に2回使われても、成功するのは1つだけ。
	 *
	 * @return 書き換えた件数（1 でなければ、呼ぶ側が BusinessRuleException にする）
	 */
	public int markUsed(long id, LocalDateTime now) {
		PasswordToken used = new PasswordToken();
		used.setUsedAt(now);
		PasswordTokenExample example = new PasswordTokenExample();
		example.createCriteria().andIdEqualTo(id).andUsedAtIsNull().andRevokedAtIsNull().andExpiresAtGreaterThan(now);
		return passwordTokenMapper.updateByExampleSelective(used, example);
	}

	/**
	 * 条件なしで、全部の行を消す。<strong>テスト用の部品（PasswordLinkTestSupportService）だけが使う</strong>
	 * （/api/test-support は、本番・開発では動かない。common.md 3.14）。
	 */
	public int deleteAll() {
		return passwordTokenMapper.deleteByExample(new PasswordTokenExample());
	}
}

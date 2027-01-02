package jp.co.highjunk.equipment.dao.criteria;

import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.PersistentLogin;
import jp.co.highjunk.equipment.dao.entity.PersistentLoginExample;
import jp.co.highjunk.equipment.dao.mapper.PersistentLoginMapper;
import lombok.RequiredArgsConstructor;

/**
 * persistent_logins（「ログインしたままにする」の合言葉）の DB の読み書き（詳細設計 criteria.md 4.7、common.md 3.22）。
 * deleted_at がない表。series（端末ごとの番号）が主キー。@Transactional は付けない。業務の例外も投げない。
 */
@Component
@RequiredArgsConstructor
public class PersistentLoginCriteria {

	private final PersistentLoginMapper persistentLoginMapper;

	/** この端末の「ログインしたまま」を、1行足す。 */
	public int insert(PersistentLogin row) {
		return persistentLoginMapper.insert(row);
	}

	/** 番号（series）の行の、合言葉（token）と最後に使った日時（last_used）を新しくする。 */
	public int updateBySeries(PersistentLogin row) {
		return persistentLoginMapper.updateByPrimaryKeySelective(row);
	}

	/** 番号（series）の行を読む。なければ null。 */
	public PersistentLogin findBySeries(String series) {
		return persistentLoginMapper.selectByPrimaryKey(series);
	}

	/** その人（メールアドレス）の行を読む（消す前に、番号（series）を調べる。G-05）。 */
	public List<PersistentLogin> listByUsername(String username) {
		PersistentLoginExample example = new PersistentLoginExample();
		example.createCriteria().andUsernameEqualTo(username);
		return persistentLoginMapper.selectByExample(example);
	}

	/** 番号（series）の行を、まとめて消す（主キーを指定して消す。G-05）。series が空なら、SQL を出さず 0。 */
	public int deleteBySeriesIn(Collection<String> series) {
		if (series.isEmpty()) {
			return 0;
		}
		PersistentLoginExample example = new PersistentLoginExample();
		example.createCriteria().andSeriesIn(List.copyOf(series));
		return persistentLoginMapper.deleteByExample(example);
	}

	/** その人（メールアドレス）の行を、すべて消す。 */
	public int deleteByUsername(String username) {
		PersistentLoginExample example = new PersistentLoginExample();
		example.createCriteria().andUsernameEqualTo(username);
		return persistentLoginMapper.deleteByExample(example);
	}

	/** 番号（series）の行を1つだけ消す（この端末の分だけ）。 */
	public int deleteBySeries(String series) {
		return persistentLoginMapper.deleteByPrimaryKey(series);
	}
}

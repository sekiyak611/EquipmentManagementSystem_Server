package jp.co.highjunk.equipment.dao.criteria;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.dao.entity.Loan;
import jp.co.highjunk.equipment.dao.entity.LoanExample;
import jp.co.highjunk.equipment.dao.entity.custom.LoanSearchCondition;
import jp.co.highjunk.equipment.dao.mapper.LoanMapper;
import jp.co.highjunk.equipment.dao.mapper.custom.LoanCustomMapper;
import lombok.RequiredArgsConstructor;

/**
 * loans（貸出履歴）の DB の読み書き（詳細設計 criteria.md 4.5、common.md 3.22）。
 * ServiceImpl・チェック用アノテーションなどは、Mapper・Example を直接使わず、このクラスを呼ぶ。
 * Example の Criteria（条件の組み立て）は、このクラスの中だけに書く。
 * deleted_at がある表なので、削除されていない行（deleted_at IS NULL）だけを対象にする。
 * 「貸出中」＝返却日が空で、取り消されていない行（データ設計 5.7）。
 * @Transactional は付けない（呼ぶ側のまとまりの中で動く）。業務の例外も投げない（0件・null を返す）。
 */
@Component
@RequiredArgsConstructor
public class LoanCriteria {

	private final LoanMapper loanMapper;

	private final LoanCustomMapper loanCustomMapper;

	/**
	 * 1つの備品の、貸出中（返却日が空で、取り消されていない）の貸出履歴の数。
	 * ロックはかけない普通の読み方。貸出を足す側（B-02・C-07・I-03）が先に備品の行を FOR UPDATE で押さえるので、
	 * 呼ぶ側が備品の行を押さえたあとなら、数えてから書き換えるまでの間に貸出を足されない（C-05 の8章）。
	 */
	public long countLentByEquipmentId(long equipmentId) {
		LoanExample example = new LoanExample();
		example.createCriteria().andEquipmentIdEqualTo(equipmentId).andReturnedOnIsNull().andDeletedAtIsNull();
		return loanMapper.countByExample(example);
	}

	/** 削除されていない貸出履歴を1件読む（行は押さえない）。ない・削除済みなら null。 */
	public Loan findById(long id) {
		LoanExample example = new LoanExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		List<Loan> rows = loanMapper.selectByExample(example);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** 削除されていない貸出履歴を1件読み、行を押さえる（FOR UPDATE）。ない・削除済みなら null。 */
	public Loan findByIdForUpdate(long id) {
		return loanCustomMapper.selectByIdForUpdate(id);
	}

	/** 削除されていない貸出履歴があるか（行は押さえない）。 */
	public boolean existsById(long id) {
		LoanExample example = new LoanExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return loanMapper.countByExample(example) > 0;
	}

	/** 貸出中の貸出履歴の全部（C-01）。 */
	public List<Loan> listLent() {
		LoanExample example = new LoanExample();
		example.createCriteria().andReturnedOnIsNull().andDeletedAtIsNull();
		return loanMapper.selectByExample(example);
	}

	/** 1つの備品の、貸出中の貸出履歴（0〜1件）。 */
	public List<Loan> listLentByEquipmentId(long equipmentId) {
		LoanExample example = new LoanExample();
		example.createCriteria().andEquipmentIdEqualTo(equipmentId).andReturnedOnIsNull().andDeletedAtIsNull();
		return loanMapper.selectByExample(example);
	}

	/**
	 * 備品の ID のまとまりの、貸出中の貸出履歴。ロックはかけない普通の読み方（B-04 の8章：備品を押さえたあとに読む）。
	 * equipmentIds が空なら、SQL を出さず空を返す。
	 */
	public List<Loan> listLentByEquipmentIds(Collection<Long> equipmentIds) {
		if (equipmentIds.isEmpty()) {
			return List.of();
		}
		LoanExample example = new LoanExample();
		example.createCriteria().andEquipmentIdIn(List.copyOf(equipmentIds)).andReturnedOnIsNull().andDeletedAtIsNull();
		return loanMapper.selectByExample(example);
	}

	/**
	 * 備品の ID のまとまりの、取り消されていない貸出履歴のすべて（返却したものも）。ロックはかけない普通の読み方（I-03 の8章：備品を押さえたあとに読む）。
	 * equipmentIds が空なら、SQL を出さず空を返す。
	 */
	public List<Loan> listByEquipmentIds(Collection<Long> equipmentIds) {
		if (equipmentIds.isEmpty()) {
			return List.of();
		}
		LoanExample example = new LoanExample();
		example.createCriteria().andEquipmentIdIn(List.copyOf(equipmentIds)).andDeletedAtIsNull();
		return loanMapper.selectByExample(example);
	}

	/** 1人の、貸出中の貸出履歴。 */
	public List<Loan> listLentByUserId(long userId) {
		LoanExample example = new LoanExample();
		example.createCriteria().andUserIdEqualTo(userId).andReturnedOnIsNull().andDeletedAtIsNull();
		return loanMapper.selectByExample(example);
	}

	/** ユーザの ID のまとまりの、貸出中の貸出履歴。userIds が空なら、SQL を出さず空を返す。 */
	public List<Loan> listLentByUserIds(Collection<Long> userIds) {
		if (userIds.isEmpty()) {
			return List.of();
		}
		LoanExample example = new LoanExample();
		example.createCriteria().andUserIdIn(List.copyOf(userIds)).andReturnedOnIsNull().andDeletedAtIsNull();
		return loanMapper.selectByExample(example);
	}

	/** 1つの備品の、貸出履歴の新しい順の最新 limit 件（C-02）。 */
	public List<Loan> listLatestByEquipmentId(long equipmentId, int limit) {
		return loanCustomMapper.selectLatestByEquipmentId(equipmentId, limit);
	}

	/**
	 * 条件に合う、取り消されていない貸出履歴の数（D-01）。
	 * condition の equipmentIds・userIds が空（null ではない）なら、SQL を出さず 0 を返す（0件の条件。criteria.md 2章 No.9）。
	 */
	public long countBySearch(LoanSearchCondition condition) {
		if (isEmptyIds(condition)) {
			return 0;
		}
		return loanCustomMapper.countBySearch(condition);
	}

	/**
	 * 条件に合う、取り消されていない貸出履歴を、貸出日の新しい順（同じ日は ID の大きい順）に、offset 件を飛ばして limit 件まで読む（D-01）。
	 * condition の equipmentIds・userIds が空（null ではない）なら、SQL を出さず空を返す。
	 * 読む列は id・equipment_id・user_id・lent_on・due_on・returned_on・memo・created_by・version だけ。
	 */
	public List<Loan> listBySearch(LoanSearchCondition condition) {
		if (isEmptyIds(condition)) {
			return List.of();
		}
		return loanCustomMapper.selectBySearch(condition);
	}

	/** 備品か借用者のIDの条件が「空のリスト」＝1件も当たらない条件（null は、その条件なし）。 */
	private static boolean isEmptyIds(LoanSearchCondition condition) {
		return (condition.getEquipmentIds() != null && condition.getEquipmentIds().isEmpty())
				|| (condition.getUserIds() != null && condition.getUserIds().isEmpty());
	}

	/**
	 * その備品の、取り消されていない貸出履歴をすべて、貸出日の古い順（同じ日は ID の小さい順）に読む（D-02）。
	 * ロックはかけない普通の読み方（呼ぶ側が、貸出履歴・備品の行を押さえたあとに読む。D-02 の8章）。直す履歴自身も入る。
	 */
	public List<Loan> listByEquipmentId(long equipmentId) {
		LoanExample example = new LoanExample();
		example.createCriteria().andEquipmentIdEqualTo(equipmentId).andDeletedAtIsNull();
		example.setOrderByClause("lent_on ASC, id ASC");
		return loanMapper.selectByExample(example);
	}

	/**
	 * 貸出履歴を直す（D-02。楽観ロック）。画面を開いたときの version と同じで、取り消されていない行だけを変える。
	 * 生成列（active_equipment_id）以外の全部の列を書き換えるので、row は、読んだ行の、変える列だけを書き換えたものを渡す
	 * （返却予定日・返却日・メモを空にする変更もできるよう、null の列も書く）。返却日を空にすると、貸出中の行になる。
	 * 二重貸出になるとき（ほかに貸出中の行がある）は、DuplicateKeyException をそのまま通す。
	 *
	 * @param version 画面を開いたときの version（今の値）。row には新しい version を入れておく
	 * @return 書き換えた件数（0 なら、呼ぶ側が 409 にする）
	 */
	public int updateByIdAndVersion(long id, int version, Loan row) {
		LoanExample example = new LoanExample();
		example.createCriteria().andIdEqualTo(id).andVersionEqualTo(version).andDeletedAtIsNull();
		return loanMapper.updateByExample(row, example);
	}

	/**
	 * 貸出履歴を1行足す（B-02）。version は入れず、テーブルの初期値（0）にする（null の列は入れない）。
	 * active_equipment_id は生成列なので入れない。二重貸出になるときは、DuplicateKeyException をそのまま通す。
	 *
	 * @return 書き換えた件数（row に、作った id が入る）
	 */
	public int insert(Loan row) {
		return loanMapper.insertSelective(row);
	}

	/**
	 * 貸出履歴を「返した」にする（returned_on・memo・version・updated_at に now・updated_by を入れる。memo が null なら変えない）。
	 * 返却日を入れると、active_equipment_id が自動で空になり、その備品をまた借りられる（B-03 の7章）。
	 *
	 * @param version 新しい version（読んだ今の version に 1 を足した値。呼ぶ側が足して渡す）
	 * @return 書き換えた件数
	 */
	public int markReturned(long id, LocalDate returnedOn, String memo, int version, Long updatedBy, LocalDateTime now) {
		Loan row = new Loan();
		row.setReturnedOn(returnedOn);
		row.setMemo(memo);
		row.setVersion(version);
		row.setUpdatedAt(now);
		row.setUpdatedBy(updatedBy);
		LoanExample example = new LoanExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return loanMapper.updateByExampleSelective(row, example);
	}

	/**
	 * 貸出履歴を取り消す（論理削除。deleted_at・updated_at に now、updated_by、version を入れる。D-03）。
	 * deleted_at を入れると、active_equipment_id（生成列）が自動で空になり、貸出中だった行なら、その備品をまた借りられる。
	 *
	 * @param version 新しい version（読んだ今の version に 1 を足した値。呼ぶ側が足して渡す）
	 * @return 書き換えた件数（行を押さえたあとなら 1。0 なら、呼ぶ側が NotFoundException にする）
	 */
	public int markDeleted(long id, Long updatedBy, int version, LocalDateTime now) {
		Loan row = new Loan();
		row.setDeletedAt(now);
		row.setUpdatedAt(now);
		row.setUpdatedBy(updatedBy);
		row.setVersion(version);
		LoanExample example = new LoanExample();
		example.createCriteria().andIdEqualTo(id).andDeletedAtIsNull();
		return loanMapper.updateByExampleSelective(row, example);
	}
}

package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.dao.entity.Category;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * CategoryCriteria（categories の DB の読み書き）のテスト（詳細設計 criteria.md 4.3・6章 No.2〜5）。
 */
@DisplayName("CategoryCriteria")
class CategoryCriteriaTest extends CriteriaTestBase {

	private static final LocalDateTime LATER = NOW.plusMinutes(5);

	@Autowired
	CategoryCriteria categoryCriteria;

	@Test
	@DisplayName("findById・findByIdForUpdate・findByIdForShare・existsById：削除されていない種別だけを見つける。削除済み・ないIDは null・false")
	void findAndExists() {
		long active = category("読む用", "X", null);
		long deleted = category("削除済み", "Y", NOW);

		assertThat(categoryCriteria.findById(active).getName()).isEqualTo("読む用");
		assertThat(categoryCriteria.findByIdForUpdate(active).getId()).isEqualTo(active);
		assertThat(categoryCriteria.findByIdForShare(active).getId()).isEqualTo(active);
		assertThat(categoryCriteria.existsById(active)).isTrue();

		assertThat(categoryCriteria.findById(deleted)).isNull();
		assertThat(categoryCriteria.findByIdForUpdate(deleted)).isNull();
		assertThat(categoryCriteria.findByIdForShare(deleted)).isNull();
		assertThat(categoryCriteria.existsById(deleted)).isFalse();
		assertThat(categoryCriteria.findById(999_999_999L)).isNull();
		assertThat(categoryCriteria.existsById(999_999_999L)).isFalse();
	}

	@Test
	@DisplayName("existsByName：同じ名前の削除されていない種別があれば true。削除済みの名前は false。excludeId の種別（自分）は除く")
	void existsByName() {
		long self = category("重なり確認", "X", null);
		category("消した名前", "Y", NOW);

		assertThat(categoryCriteria.existsByName("重なり確認", null)).isTrue();
		assertThat(categoryCriteria.existsByName("重なり確認", self)).isFalse();
		assertThat(categoryCriteria.existsByName("重なり確認", 999_999_999L)).isTrue();
		assertThat(categoryCriteria.existsByName("消した名前", null)).isFalse();
		assertThat(categoryCriteria.existsByName("ない名前", null)).isFalse();
	}

	@Test
	@DisplayName("existsByInitial：同じ頭文字の削除されていない種別があれば true。削除済みの頭文字は false。excludeId の種別（自分）は除く")
	void existsByInitial() {
		long self = category("頭文字確認", "X", null);
		category("消した頭文字", "Y", NOW);

		assertThat(categoryCriteria.existsByInitial("X", null)).isTrue();
		assertThat(categoryCriteria.existsByInitial("X", self)).isFalse();
		assertThat(categoryCriteria.existsByInitial("Y", null)).isFalse();
		assertThat(categoryCriteria.existsByInitial("W", null)).isFalse();
	}

	@Test
	@DisplayName("listAllOrdered：削除済みを出さない。頭文字のある種別を頭文字の順に先に、頭文字のないものを名前の順に後ろに並べる")
	void listAllOrdered() {
		category("頭文字なし乙", null, null);
		category("頭文字なし甲", null, null);
		long z = category("末尾の頭文字", "Z", null);
		category("削除済み", "Y", NOW);

		List<Category> rows = categoryCriteria.listAllOrdered();

		assertThat(rows).extracting(Category::getName).doesNotContain("削除済み");
		List<String> initials = rows.stream().map(Category::getInitial).toList();
		int firstNull = initials.indexOf(null);
		assertThat(initials.subList(0, firstNull)).doesNotContain((String) null).isSorted();
		assertThat(initials.subList(firstNull, initials.size())).containsOnlyNulls();
		assertThat(rows.get(firstNull - 1).getId()).isEqualTo(z);
		List<String> noInitialNames = rows.subList(firstNull, rows.size()).stream().map(Category::getName).toList();
		assertThat(noInitialNames).isSorted();
	}

	@Test
	@DisplayName("listByIdsIncludingDeleted：削除済みの種別も返す。ないIDは出ない。空なら空")
	void listByIdsIncludingDeleted() {
		long active = category("読む用", "X", null);
		long deleted = category("削除済み", "Y", NOW);

		assertThat(categoryCriteria.listByIdsIncludingDeleted(List.of(active, deleted, 999_999_999L)))
				.extracting(Category::getId).containsExactlyInAnyOrder(active, deleted);
		assertThat(categoryCriteria.listByIdsIncludingDeleted(List.of())).isEmpty();
	}

	@Test
	@DisplayName("insert：1 を返し、作った id が row に入る。version はテーブルの初期値（0）になる")
	void insert() {
		Category row = new Category();
		row.setName("足す種別");
		row.setInitial("X");
		row.setCreatedAt(NOW);
		row.setUpdatedAt(NOW);

		assertThat(categoryCriteria.insert(row)).isEqualTo(1);

		assertThat(row.getId()).isNotNull();
		assertThat(categoryCriteria.findById(row.getId()).getVersion()).isEqualTo(0);
	}

	@Test
	@DisplayName("insert：同じ名前・同じ頭文字は、DuplicateKeyException がそのまま通る（Criteria で包まない）")
	void insertDuplicate() {
		category("重なる種別", "X", null);

		Category sameName = new Category();
		sameName.setName("重なる種別");
		sameName.setInitial("W");
		sameName.setCreatedAt(NOW);
		sameName.setUpdatedAt(NOW);
		Category sameInitial = new Category();
		sameInitial.setName("別の名前");
		sameInitial.setInitial("X");
		sameInitial.setCreatedAt(NOW);
		sameInitial.setUpdatedAt(NOW);

		assertThatThrownBy(() -> categoryCriteria.insert(sameName)).isInstanceOf(DuplicateKeyException.class);
		assertThatThrownBy(() -> categoryCriteria.insert(sameInitial)).isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	@DisplayName("updateByIdAndVersion：version が同じなら 1 を返して書き換える。違えば 0（例外にしない）で変えない")
	void updateByIdAndVersion() {
		long id = category("変える前", "X", null);
		Category row = categoryCriteria.findById(id);
		row.setName("変えた後");
		row.setVersion(1);
		row.setUpdatedAt(LATER);

		assertThat(categoryCriteria.updateByIdAndVersion(id, 5, row)).isEqualTo(0);
		assertThat(categoryCriteria.findById(id).getName()).isEqualTo("変える前");

		assertThat(categoryCriteria.updateByIdAndVersion(id, 0, row)).isEqualTo(1);
		Category saved = categoryCriteria.findById(id);
		assertThat(saved.getName()).isEqualTo("変えた後");
		assertThat(saved.getVersion()).isEqualTo(1);
	}

	@Test
	@DisplayName("updateByIdAndVersion：削除済みの種別は 0 を返し、変えない。ほかの種別と同じ名前にすると DuplicateKeyException が通る")
	void updateByIdAndVersionDeletedAndDuplicate() {
		long deleted = category("削除済み", "Y", NOW);
		long other = category("ほかの種別", "W", null);
		category("取られた名前", "X", null);

		Category deletedRow = new Category();
		deletedRow.setName("変えたい");
		deletedRow.setVersion(1);
		deletedRow.setCreatedAt(NOW);
		deletedRow.setUpdatedAt(LATER);
		assertThat(categoryCriteria.updateByIdAndVersion(deleted, 0, deletedRow)).isEqualTo(0);

		Category duplicate = categoryCriteria.findById(other);
		duplicate.setName("取られた名前");
		duplicate.setVersion(1);
		assertThatThrownBy(() -> categoryCriteria.updateByIdAndVersion(other, 0, duplicate))
				.isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	@DisplayName("markDeleted：1 を返して論理削除する（deleted_at・version・更新者）。すでに削除済み・ないIDは 0（例外にしない）")
	void markDeleted() {
		long id = category("消す種別", "X", null);

		assertThat(categoryCriteria.markDeleted(id, 1L, 1, LATER)).isEqualTo(1);

		assertThat(categoryCriteria.findById(id)).isNull();
		assertThat(jdbc.queryForObject("SELECT version FROM categories WHERE id = ?", Integer.class, id)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT updated_by FROM categories WHERE id = ?", Long.class, id)).isEqualTo(1L);
		assertThat(categoryCriteria.markDeleted(id, 1L, 2, LATER)).isEqualTo(0);
		assertThat(categoryCriteria.markDeleted(999_999_999L, 1L, 1, LATER)).isEqualTo(0);
	}
}

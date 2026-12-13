package jp.co.highjunk.equipment.dao.criteria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import jp.co.highjunk.equipment.common.constant.EquipmentSort;
import jp.co.highjunk.equipment.dao.entity.Equipment;
import jp.co.highjunk.equipment.dao.entity.custom.AvailableEquipmentSearchCondition;
import jp.co.highjunk.equipment.dao.entity.custom.CategoryEquipmentCount;
import jp.co.highjunk.equipment.dao.entity.custom.EquipmentSearchCondition;
import jp.co.highjunk.equipment.testsupport.CriteriaTestBase;

/**
 * EquipmentCriteria（equipment の DB の読み書き）のテスト（詳細設計 criteria.md 4.4・6章 No.2〜5）。
 * 行を押さえること（FOR UPDATE）は、EquipmentCustomMapperLockTest と、B-04・K-04 の競合のテストで確かめる。
 */
@DisplayName("EquipmentCriteria")
class EquipmentCriteriaTest extends CriteriaTestBase {

	private static final LocalDateTime LATER = NOW.plusMinutes(5);

	private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);

	@Autowired
	EquipmentCriteria equipmentCriteria;

	@Test
	@DisplayName("findById・findByIdForUpdate・existsById：削除されていない備品だけを見つける。削除済み・ないIDは null・false")
	void findAndExists() {
		long active = equipment("EC001", CATEGORY_PC, null);
		long deleted = equipment("EC002", CATEGORY_PC, NOW);

		assertThat(equipmentCriteria.findById(active).getManagementNo()).isEqualTo("EC001");
		assertThat(equipmentCriteria.findByIdForUpdate(active).getId()).isEqualTo(active);
		assertThat(equipmentCriteria.existsById(active)).isTrue();

		assertThat(equipmentCriteria.findById(deleted)).isNull();
		assertThat(equipmentCriteria.findByIdForUpdate(deleted)).isNull();
		assertThat(equipmentCriteria.existsById(deleted)).isFalse();
		assertThat(equipmentCriteria.findById(999_999_999L)).isNull();
	}

	@Test
	@DisplayName("existsByManagementNo：削除されていない備品の管理番号だけ true。削除済みの管理番号は false")
	void existsByManagementNo() {
		equipment("EC010", CATEGORY_PC, null);
		equipment("EC011", CATEGORY_PC, NOW);

		assertThat(equipmentCriteria.existsByManagementNo("EC010")).isTrue();
		assertThat(equipmentCriteria.existsByManagementNo("EC011")).isFalse();
		assertThat(equipmentCriteria.existsByManagementNo("EC999")).isFalse();
	}

	@Test
	@DisplayName("insert：1 を返し、作った id が row に入る。同じ管理番号は DuplicateKeyException がそのまま通る")
	void insert() {
		Equipment row = new Equipment();
		row.setManagementNo("EC020");
		row.setCategoryId(CATEGORY_PC);
		row.setStatus("MANAGED");
		row.setCreatedAt(NOW);
		row.setUpdatedAt(NOW);

		assertThat(equipmentCriteria.insert(row)).isEqualTo(1);
		assertThat(row.getId()).isNotNull();
		assertThat(equipmentCriteria.findById(row.getId()).getVersion()).isEqualTo(0);

		Equipment duplicate = new Equipment();
		duplicate.setManagementNo("EC020");
		duplicate.setCategoryId(CATEGORY_PC);
		duplicate.setStatus("MANAGED");
		duplicate.setCreatedAt(NOW);
		duplicate.setUpdatedAt(NOW);
		assertThatThrownBy(() -> equipmentCriteria.insert(duplicate)).isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	@DisplayName("countByCategoryId：その種別の、削除されていない備品の数。削除済みは数えない")
	void countByCategoryId() {
		long category = category("数える種別", "X", null);
		equipment("EC030", category, null);
		equipment("EC031", category, null);
		equipment("EC032", category, NOW);

		assertThat(equipmentCriteria.countByCategoryId(category)).isEqualTo(2);
		assertThat(equipmentCriteria.countByCategoryId(999_999_999L)).isEqualTo(0);
	}

	@Test
	@DisplayName("countGroupByCategoryId：種別ごとの、削除されていない備品の数。削除済みは数えない")
	void countGroupByCategoryId() {
		long category = category("まとめる種別", "X", null);
		equipment("EC040", category, null);
		equipment("EC041", category, NOW);

		List<CategoryEquipmentCount> counts = equipmentCriteria.countGroupByCategoryId();

		assertThat(counts).filteredOn(count -> count.getCategoryId() == category).singleElement()
				.extracting(CategoryEquipmentCount::getEquipmentCount).isEqualTo(1L);
	}

	@Test
	@DisplayName("listManagedByIds：管理中で削除されていない備品だけ返す。管理中でないもの・削除済み・ないIDは出ない。空なら空")
	void listManagedByIds() {
		long managed = equipment("EC050", CATEGORY_PC, null);
		long missing = equipment("EC051", CATEGORY_PC, "MISSING", null);
		long deleted = equipment("EC052", CATEGORY_PC, NOW);

		List<Equipment> rows = equipmentCriteria.listManagedByIds(List.of(managed, missing, deleted, 999_999_999L));

		assertThat(rows).extracting(Equipment::getId).containsExactly(managed);
		assertThat(equipmentCriteria.listManagedByIds(List.of())).isEmpty();
	}

	@Test
	@DisplayName("listByIdsForUpdate：削除されていない備品を、ID の昇順で返す。空なら空")
	void listByIdsForUpdate() {
		long first = equipment("EC060", CATEGORY_PC, null);
		long second = equipment("EC061", CATEGORY_PC, null);
		long deleted = equipment("EC062", CATEGORY_PC, NOW);

		// 昇順でない順で送る
		List<Equipment> rows = equipmentCriteria.listByIdsForUpdate(List.of(second, deleted, first, 999_999_999L));

		assertThat(rows).extracting(Equipment::getId).containsExactly(first, second);
		assertThat(equipmentCriteria.listByIdsForUpdate(List.of())).isEmpty();
	}

	@Test
	@DisplayName("markConfirmed：確認日・version・更新者を書き換えて 1 を返す。削除済み・ないIDは 0（例外にしない）")
	void markConfirmed() {
		long active = equipment("EC070", CATEGORY_PC, null);
		long deleted = equipment("EC071", CATEGORY_PC, NOW);

		assertThat(equipmentCriteria.markConfirmed(active, TODAY, 1, 1L, LATER)).isEqualTo(1);

		Equipment saved = equipmentCriteria.findById(active);
		assertThat(saved.getLastConfirmedOn()).isEqualTo(TODAY);
		assertThat(saved.getVersion()).isEqualTo(1);
		assertThat(saved.getUpdatedBy()).isEqualTo(1L);
		assertThat(equipmentCriteria.markConfirmed(deleted, TODAY, 1, 1L, LATER)).isEqualTo(0);
		assertThat(equipmentCriteria.markConfirmed(999_999_999L, TODAY, 1, 1L, LATER)).isEqualTo(0);
	}

	@Test
	@DisplayName("markConfirmedByIds：送った備品だけ、SQL の中で version を 1 増やして書き換え、件数を返す。削除済みは書き換えない。空なら 0")
	void markConfirmedByIds() {
		long a = equipment("EC080", CATEGORY_PC, null);
		long b = equipment("EC081", CATEGORY_PC, null);
		long other = equipment("EC082", CATEGORY_PC, null);
		long deleted = equipment("EC083", CATEGORY_PC, NOW);
		jdbc.update("UPDATE equipment SET version = 5 WHERE id = ?", b);

		assertThat(equipmentCriteria.markConfirmedByIds(List.of(a, b, deleted), TODAY, LATER, 1L)).isEqualTo(2);

		assertThat(equipmentCriteria.findById(a).getVersion()).isEqualTo(1);
		assertThat(equipmentCriteria.findById(b).getVersion()).isEqualTo(6);
		assertThat(equipmentCriteria.findById(other).getVersion()).isEqualTo(0);
		assertThat(equipmentCriteria.findById(other).getLastConfirmedOn()).isNull();
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, deleted)).isEqualTo(0);
		assertThat(jdbc.queryForObject("SELECT last_confirmed_on FROM equipment WHERE id = ?", java.sql.Date.class, deleted)).isNull();
		assertThat(equipmentCriteria.markConfirmedByIds(List.of(), TODAY, LATER, 1L)).isEqualTo(0);
	}

	@Test
	@DisplayName("updateByIdAndVersion：id と version が合う行だけ、全部の列を書き換えて 1 を返す。version が違う・削除済み・ないIDは 0（例外にしない）。生成列（管理番号の重複防止）は書き換えない")
	void updateByIdAndVersion() {
		long active = equipment("EC090", CATEGORY_PC, null);
		long deleted = equipment("EC091", CATEGORY_PC, NOW);
		jdbc.update("UPDATE equipment SET note = '古い備考' WHERE id = ?", active);
		Equipment row = equipmentCriteria.findById(active);
		row.setMaker("EIZO");
		row.setNote(null);
		row.setStatus("MISSING");
		row.setVersion(1);
		row.setUpdatedAt(LATER);
		row.setUpdatedBy(1L);

		assertThat(equipmentCriteria.updateByIdAndVersion(active, 0, row)).isEqualTo(1);

		Equipment saved = equipmentCriteria.findById(active);
		assertThat(saved.getMaker()).isEqualTo("EIZO");
		assertThat(saved.getNote()).isNull();
		assertThat(saved.getStatus()).isEqualTo("MISSING");
		assertThat(saved.getVersion()).isEqualTo(1);
		assertThat(saved.getUpdatedAt()).isEqualTo(LATER);
		assertThat(saved.getManagementNo()).isEqualTo("EC090");
		assertThat(saved.getCreatedAt()).isEqualTo(NOW);
		// 同じ version でもう一度：すでに 1 になっているので 0 件。書き換えない
		row.setMaker("別");
		assertThat(equipmentCriteria.updateByIdAndVersion(active, 0, row)).isEqualTo(0);
		assertThat(equipmentCriteria.findById(active).getMaker()).isEqualTo("EIZO");
		// 削除済み・ないIDは 0 件
		Equipment deletedRow = new Equipment();
		deletedRow.setManagementNo("EC091");
		deletedRow.setCategoryId(CATEGORY_PC);
		deletedRow.setStatus("MANAGED");
		deletedRow.setVersion(1);
		deletedRow.setCreatedAt(NOW);
		deletedRow.setUpdatedAt(LATER);
		assertThat(equipmentCriteria.updateByIdAndVersion(deleted, 0, deletedRow)).isEqualTo(0);
		assertThat(equipmentCriteria.updateByIdAndVersion(999_999_999L, 0, deletedRow)).isEqualTo(0);
		assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, deleted)).isEqualTo(0);
	}

	@Test
	@DisplayName("markDeleted：1 を返して論理削除する。すでに削除済み・ないIDは 0（例外にしない）")
	void markDeleted() {
		long id = equipment("EC090", CATEGORY_PC, null);

		assertThat(equipmentCriteria.markDeleted(id, 1L, 1, LATER)).isEqualTo(1);

		assertThat(equipmentCriteria.findById(id)).isNull();
		assertThat(equipmentCriteria.markDeleted(id, 1L, 2, LATER)).isEqualTo(0);
		assertThat(equipmentCriteria.markDeleted(999_999_999L, 1L, 1, LATER)).isEqualTo(0);
	}

	@Test
	@DisplayName("countBySearch・listBySearch：貸出中の備品の ID（lentEquipmentIds）が空なら、SQL を出さず 0・空を返す（criteria.md 6章 No.3）")
	void searchWithEmptyLentIds() {
		equipment("EC100", CATEGORY_PC, null);
		EquipmentSearchCondition condition = new EquipmentSearchCondition();
		condition.setLentEquipmentIds(List.of());
		condition.setLimit(100);

		assertThat(equipmentCriteria.countBySearch(condition)).isEqualTo(0);
		assertThat(equipmentCriteria.listBySearch(condition)).isEmpty();
	}

	@Test
	@DisplayName("countBySearch・listBySearch：lentEquipmentIds が null なら貸出で絞らない。削除済みは数えず、出さない")
	void searchWithoutLentIds() {
		long category = category("探す種別", "X", null);
		long active = equipment("EC110", category, null);
		equipment("EC111", category, NOW);
		EquipmentSearchCondition condition = new EquipmentSearchCondition();
		condition.setCategoryId(category);
		condition.setSort(EquipmentSort.MANAGEMENT_NO);
		condition.setLimit(100);

		assertThat(equipmentCriteria.countBySearch(condition)).isEqualTo(1);
		assertThat(equipmentCriteria.listBySearch(condition)).extracting(Equipment::getId).containsExactly(active);
	}

	@Test
	@DisplayName("countAvailableBySearch・listAvailableBySearch：管理中で削除されていない備品だけ。廃棄・不明・削除済みは数えず、出さない。種別で絞れる（B-05 の7章）")
	void availableOnlyManaged() {
		long category = category("借りられる", "Q", null);
		long managed = equipment("EA001", category, null);
		equipment("EA002", category, "DISPOSED", null);
		equipment("EA003", category, "MISSING", null);
		equipment("EA004", category, NOW);
		equipment("EA005", CATEGORY_PC, null);
		AvailableEquipmentSearchCondition condition = condition(category);

		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(1);
		assertThat(equipmentCriteria.listAvailableBySearch(condition)).extracting(Equipment::getId).containsExactly(managed);
	}

	@Test
	@DisplayName("countAvailableBySearch・listAvailableBySearch：貸出中の備品の ID を除く。null・空なら除かない（空でも SQL が壊れない）")
	void availableExcludesLent() {
		long category = category("貸出で除く", "Q", null);
		long free = equipment("EA010", category, null);
		long lent = equipment("EA011", category, null);
		AvailableEquipmentSearchCondition condition = condition(category);

		condition.setLentEquipmentIds(null);
		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(2);
		condition.setLentEquipmentIds(List.of());
		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(2);
		assertThat(equipmentCriteria.listAvailableBySearch(condition)).hasSize(2);
		condition.setLentEquipmentIds(List.of(lent));
		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(1);
		assertThat(equipmentCriteria.listAvailableBySearch(condition)).extracting(Equipment::getId).containsExactly(free);
		condition.setLentEquipmentIds(List.of(free, lent, 999_999_999L));
		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(0);
		assertThat(equipmentCriteria.listAvailableBySearch(condition)).isEmpty();
	}

	@Test
	@DisplayName("countAvailableBySearch・listAvailableBySearch：キーワード（LIKE の形）は、管理番号・メーカー・モデルを小文字にそろえて比べる。シリアルNo・メモには当たらない。ESCAPE の ! が効く")
	void availableKeyword() {
		long category = category("キーワードで探す", "Q", null);
		long byNo = equipment("EA-KEY-1", category, null);
		long byMaker = equipment("EA021", category, null);
		long byModel = equipment("EA022", category, null);
		long literal = equipment("EA023", category, null);
		long serialOnly = equipment("EA024", category, null);
		jdbc.update("UPDATE equipment SET maker = 'Lenovo' WHERE id = ?", byMaker);
		jdbc.update("UPDATE equipment SET model = 'THINKPAD' WHERE id = ?", byModel);
		jdbc.update("UPDATE equipment SET maker = '100%メーカー' WHERE id = ?", literal);
		jdbc.update("UPDATE equipment SET serial_no = 'thinkpad-sn', note = 'lenovo' WHERE id = ?", serialOnly);
		AvailableEquipmentSearchCondition condition = condition(category);

		condition.setKeywordPattern("%ea-key%");
		assertThat(ids(condition)).containsExactly(byNo);
		condition.setKeywordPattern("%lenovo%");
		assertThat(ids(condition)).containsExactly(byMaker);
		condition.setKeywordPattern("%thinkpad%");
		assertThat(ids(condition)).containsExactly(byModel);
		condition.setKeywordPattern("%!%%");
		assertThat(ids(condition)).containsExactly(literal);
		condition.setKeywordPattern("%");
		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(5);
		condition.setKeywordPattern(null);
		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(5);
	}

	@Test
	@DisplayName("countAvailableBySearch：キーワードの ESCAPE の ! は、管理番号・メーカー・モデルのどの列でも効く（% を文字として探せる）")
	void availableKeywordEscapeInEveryColumn() {
		long category = category("ESCAPE を確かめる", "Q", null);
		long byNo = equipment("EA-5%x", category, null);
		long byMaker = equipment("EA051", category, null);
		long byModel = equipment("EA052", category, null);
		long none = equipment("EA053", category, null);
		jdbc.update("UPDATE equipment SET maker = '5%メーカー' WHERE id = ?", byMaker);
		jdbc.update("UPDATE equipment SET model = '5%型' WHERE id = ?", byModel);
		jdbc.update("UPDATE equipment SET maker = '5xメーカー', model = '5x型' WHERE id = ?", none);
		AvailableEquipmentSearchCondition condition = condition(category);
		condition.setKeywordPattern("%5!%%");

		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(3);
		assertThat(ids(condition)).containsExactlyInAnyOrder(byNo, byMaker, byModel);
	}

	@Test
	@DisplayName("listAvailableBySearch：管理番号の順に、offset 件を飛ばして limit 件読む。借りる画面で選ぶ列だけ読む（シリアルNo・購入日などは入らない）")
	void availableOrderAndPaging() {
		long category = category("ページで読む", "Q", null);
		long third = equipment("EA033", category, null);
		long first = equipment("EA031", category, null);
		long second = equipment("EA032", category, null);
		jdbc.update("UPDATE equipment SET maker = 'A社', model = 'm', size = '24インチ', resolution = '1920×1200',"
				+ " height_adjustable = TRUE, pivot = FALSE, serial_no = 'SN-1', purchased_on = ?, note = 'メモ'"
				+ " WHERE id = ?", TODAY, first);
		AvailableEquipmentSearchCondition condition = condition(category);

		assertThat(ids(condition)).containsExactly(first, second, third);
		condition.setLimit(2);
		assertThat(ids(condition)).containsExactly(first, second);
		condition.setOffset(2);
		assertThat(ids(condition)).containsExactly(third);
		condition.setOffset(3);
		assertThat(ids(condition)).isEmpty();
		// 数は、limit・offset に関わらず、条件に合う全部
		assertThat(equipmentCriteria.countAvailableBySearch(condition)).isEqualTo(3);

		condition.setLimit(100);
		condition.setOffset(0);
		Equipment row = equipmentCriteria.listAvailableBySearch(condition).get(0);
		assertThat(row.getId()).isEqualTo(first);
		assertThat(row.getManagementNo()).isEqualTo("EA031");
		assertThat(row.getCategoryId()).isEqualTo(category);
		assertThat(row.getMaker()).isEqualTo("A社");
		assertThat(row.getModel()).isEqualTo("m");
		assertThat(row.getSize()).isEqualTo("24インチ");
		assertThat(row.getResolution()).isEqualTo("1920×1200");
		assertThat(row.getHeightAdjustable()).isTrue();
		assertThat(row.getPivot()).isFalse();
		assertThat(row.getSerialNo()).isNull();
		assertThat(row.getPurchasedOn()).isNull();
		assertThat(row.getNote()).isNull();
	}

	@Test
	@DisplayName("listAvailableBySearch：offset が int を超えても（long で渡す）、エラーにならず空を返す")
	void availableHugeOffset() {
		long category = category("大きい offset", "Q", null);
		equipment("EA040", category, null);
		AvailableEquipmentSearchCondition condition = condition(category);
		condition.setOffset(((long) Integer.MAX_VALUE - 1) * 20);

		assertThat(equipmentCriteria.listAvailableBySearch(condition)).isEmpty();
	}

	/** 種別で絞り、100件まで読む条件 */
	private AvailableEquipmentSearchCondition condition(long categoryId) {
		AvailableEquipmentSearchCondition condition = new AvailableEquipmentSearchCondition();
		condition.setCategoryId(categoryId);
		condition.setLimit(100);
		return condition;
	}

	private List<Long> ids(AvailableEquipmentSearchCondition condition) {
		return equipmentCriteria.listAvailableBySearch(condition).stream().map(Equipment::getId).toList();
	}
}

package jp.co.highjunk.equipment.api.equipment.category.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.api.equipment.category.entry.item.model.EquipmentCategoryEntryItemRestOutDto;
import jp.co.highjunk.equipment.api.equipment.category.entry.item.service.EquipmentCategoryEntryItemService;
import jp.co.highjunk.equipment.api.equipment.category.entry.item.service.EquipmentCategoryEntryItemServiceInDto;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;
import jp.co.highjunk.equipment.dao.entity.Category;

/**
 * K-02 がほかの処理と同時に動くとき（詳細設計 equipment/category/K-02_種別を追加する.md の4章の6・8章）のテスト。
 * ほかの処理が行を押さえて、確定させずにいる状態を本当に作り、その間に K-02 を動かす。
 * 備品の取り込み（I-02）はまだないので、同じ押さえ方（削除されていない種別の全部を、ID の小さい順に FOR UPDATE）をテストの中で行う。
 * 2つのまとまりを別々に確定させるので、このテストは @Transactional を付けず、最後に消す。
 */
@SpringBootTest
@DisplayName("K-02 種別を追加する：同時に動くとき")
class EquipmentCategoryEntryItemLockTest {

	static final String NAME = "K2LOCK";

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	EquipmentCategoryEntryItemService service;

	@MockitoSpyBean
	CategoryCriteria categoryCriteria;

	/** ID がいちばん小さい種別の、テストの前の頭文字（テストで変えたら戻す）。 */
	private String firstInitial;

	@BeforeEach
	void rememberFirstInitial() {
		firstInitial = jdbc.queryForObject("SELECT initial FROM categories WHERE id = ?", String.class, firstId());
	}

	/** 足した種別を消し、変えた最初のデータの種別（削除した日時・頭文字）を戻す。 */
	@AfterEach
	void cleanUp() {
		jdbc.update("DELETE FROM categories WHERE name = ?", NAME);
		jdbc.update("UPDATE categories SET deleted_at = NULL, initial = ? WHERE id = ?", firstInitial, firstId());
	}

	@Test
	@DisplayName("取り込みと同じ押さえ方（全部の種別を FOR UPDATE）の間：何も足さずに確定まで待ち、そのあと足せる（障害 ZPOP-489）")
	void waitsForImport() throws Exception {
		whileHolding(this::lockAllCategoriesForUpdate, (create, commit) -> {
			assertWaitingForOrderRow(create);
			commit.countDown();
			assertThat(create.get(10, TimeUnit.SECONDS).getName()).isEqualTo(NAME);
		});

		assertThat(countCategories(NAME)).isEqualTo(1);
	}

	@Test
	@DisplayName("順番の行（ID がいちばん小さい種別）だけが FOR UPDATE で押さえられている：待つ（ID の大きい行ではなく、いちばん小さい行を押さえる）")
	void waitsForSmallestId() throws Exception {
		// 最初のデータは ID の順と頭文字の順が同じなので、いちばん小さい ID の種別の頭文字を消して、一覧の順では最後にする
		jdbc.update("UPDATE categories SET initial = NULL WHERE id = ?", firstId());
		whileHolding(() -> lockCategory(firstId(), "FOR UPDATE"), (create, commit) -> {
			assertWaitingForOrderRow(create);
			commit.countDown();
			assertThat(create.get(10, TimeUnit.SECONDS).getName()).isEqualTo(NAME);
		});
	}

	@Test
	@DisplayName("順番の行でない種別が FOR UPDATE で押さえられている（その種別の変更など）：待たされずに足せる（8章）")
	void doesNotWaitForOtherRow() throws Exception {
		long lastId = jdbc.queryForObject("SELECT MAX(id) FROM categories WHERE deleted_at IS NULL", Long.class);
		whileHolding(() -> lockCategory(lastId, "FOR UPDATE"),
				(create, commit) -> assertThat(create.get(5, TimeUnit.SECONDS).getName()).isEqualTo(NAME));
	}

	@Test
	@DisplayName("順番の行が FOR SHARE で押さえられている（備品の登録、ほかの人の種別の追加など）：待たされずに足せる（8章）")
	void doesNotWaitForSharedOrderRow() throws Exception {
		whileHolding(() -> lockCategory(firstId(), "FOR SHARE"),
				(create, commit) -> assertThat(create.get(5, TimeUnit.SECONDS).getName()).isEqualTo(NAME));
	}

	@Test
	@DisplayName("順番の行を待つ間に、同じ名前が確定した：待ったあとの確かめで見つけて、足そうとせずに入力欄 name のエラー（READ_COMMITTED）")
	void sameNameCommittedWhileWaiting() throws Exception {
		whileHolding(() -> {
			lockAllCategoriesForUpdate();
			insertCategory(NAME);
		}, (create, commit) -> {
			assertWaitingForOrderRow(create);
			commit.countDown();
			assertNameDuplicated(create);
		});

		verify(categoryCriteria, never()).insert(any(Category.class));
		assertThat(countCategories(NAME)).isEqualTo(1);
	}

	@Test
	@DisplayName("順番の行を待つ間に、その種別が削除された：次に ID が小さい種別を押さえて、足せる（4章の6）")
	void orderRowDeletedWhileWaiting() throws Exception {
		long firstId = firstId();
		long secondId = jdbc.queryForObject("SELECT MIN(id) FROM categories WHERE id > ?", Long.class, firstId);
		whileHolding(() -> {
			lockCategory(firstId, "FOR UPDATE");
			jdbc.update("UPDATE categories SET deleted_at = NOW() WHERE id = ?", firstId);
		}, (create, commit) -> {
			assertWaitingForOrderRow(create);
			commit.countDown();
			assertThat(create.get(10, TimeUnit.SECONDS).getName()).isEqualTo(NAME);
		});

		verify(categoryCriteria).findByIdForShare(firstId);
		verify(categoryCriteria).findByIdForShare(secondId);
	}

	@Test
	@DisplayName("ほかの人が同じ名前を足して確定させていない：確定を待たされ、確定したあと、重複禁止に当たって入力欄 name のエラー。種別は1つだけ")
	void sameNameNotCommitted() throws Exception {
		whileHolding(() -> insertCategory(NAME), (create, commit) -> {
			// 確かめを通って、足すところまで進んだことを確かめる（そのあとで待たされる）
			verify(categoryCriteria, timeout(5000)).insert(any(Category.class));
			assertStillRunning(create);
			commit.countDown();
			assertNameDuplicated(create);
		});

		assertThat(countCategories(NAME)).isEqualTo(1);
	}

	@Test
	@DisplayName("K-02 が先：順番の行を確定まで持ち続けるので、あとから FOR UPDATE で押さえる側（取り込みなど）は、K-02 が終わるまで待つ（障害 ZPOP-489）")
	void holdsOrderRowUntilCommit() throws Exception {
		long userId = userId();
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch resume = new CountDownLatch(1);
		// 種別の行を足したあと、確定する前で、K-02 を止める
		doAnswer(invocation -> {
			Object result = invocation.callRealMethod();
			inserted.countDown();
			await(resume);
			return result;
		}).when(categoryCriteria).insert(any(Category.class));
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<EquipmentCategoryEntryItemRestOutDto> create = executor
					.submit(() -> service.entry(new EquipmentCategoryEntryItemServiceInDto(NAME, null, userId)));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> later = executor.submit(
					() -> transaction.executeWithoutResult(status -> lockCategory(firstId(), "FOR UPDATE")));
			assertStillRunning(later);

			resume.countDown();
			assertThat(create.get(10, TimeUnit.SECONDS).getName()).isEqualTo(NAME);
			later.get(10, TimeUnit.SECONDS);
		} finally {
			resume.countDown();
			executor.shutdown();
			executor.awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	/** 別のまとまりが work をして確定させずにいる間に、NAME の種別を K-02 で足し始めて、確かめる。 */
	private void whileHolding(Runnable work, Verification verification) throws Exception {
		long userId = userId();
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> other = executor.submit(() -> transaction.executeWithoutResult(status -> {
				work.run();
				held.countDown();
				await(commit);
			}));
			assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();

			Future<EquipmentCategoryEntryItemRestOutDto> create = executor
					.submit(() -> service.entry(new EquipmentCategoryEntryItemServiceInDto(NAME, null, userId)));
			verification.verify(create, commit);

			commit.countDown();
			other.get(10, TimeUnit.SECONDS);
		} finally {
			commit.countDown();
			executor.shutdown();
			executor.awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	/** 備品の取り込み（I-02 の8章）と同じく、削除されていない種別の全部を、ID の小さい順に1件ずつ FOR UPDATE で押さえる。 */
	private void lockAllCategoriesForUpdate() {
		for (Long id : jdbc.queryForList("SELECT id FROM categories WHERE deleted_at IS NULL ORDER BY id",
				Long.class)) {
			lockCategory(id, "FOR UPDATE");
		}
	}

	private void lockCategory(long id, String lock) {
		jdbc.queryForObject("SELECT id FROM categories WHERE id = ? " + lock, Long.class, id);
	}

	private void insertCategory(String name) {
		jdbc.update("INSERT INTO categories (name, created_at, updated_at) VALUES (?, NOW(), NOW())", name);
	}

	/** 最初のデータの中で、ID がいちばん小さい種別（順番の行）。 */
	private long firstId() {
		return jdbc.queryForObject("SELECT MIN(id) FROM categories", Long.class);
	}

	private long userId() {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = 'soumu@example.com'", Long.class);
	}

	/** K-02 が順番の行を読みに行き、そこで待たされていて、まだ何も足していないことを確かめる。 */
	private void assertWaitingForOrderRow(Future<EquipmentCategoryEntryItemRestOutDto> create) throws Exception {
		verify(categoryCriteria, timeout(5000)).findByIdForShare(anyLong());
		assertStillRunning(create);
		verify(categoryCriteria, never()).insert(any(Category.class));
	}

	/** 1秒たっても終わらない（待たされている）ことを確かめる。 */
	private static void assertStillRunning(Future<?> future) throws Exception {
		try {
			future.get(1, TimeUnit.SECONDS);
			throw new AssertionError("待たされずに終わった");
		} catch (TimeoutException expected) {
			// 待たされている
		}
	}

	private static void assertNameDuplicated(Future<EquipmentCategoryEntryItemRestOutDto> create) throws Exception {
		try {
			create.get(10, TimeUnit.SECONDS);
			throw new AssertionError("K-02 がエラーにならなかった");
		} catch (ExecutionException e) {
			assertThat(e.getCause()).isInstanceOfSatisfying(FieldErrorException.class, error -> assertThat(
					error.getErrors()).containsExactly(ErrorItem.ofField("name", "この名前はすでに使われています")));
		}
	}

	private long countCategories(String name) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE name = ?", Long.class, name);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private interface Verification {

		void verify(Future<EquipmentCategoryEntryItemRestOutDto> create, CountDownLatch commit) throws Exception;
	}
}

package jp.co.highjunk.equipment.api.equipment.mine.entry.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import jp.co.highjunk.equipment.api.equipment.mine.entry.item.service.EquipmentMineEntryItemService;
import jp.co.highjunk.equipment.api.equipment.mine.entry.item.service.EquipmentMineEntryItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.item.service.EquipmentMineUpdateItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemServiceInDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.ForbiddenException;
import jp.co.highjunk.equipment.common.error.UnauthorizedException;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * B-02 の、同時に操作されたときの守り（詳細設計 equipment/mine/B-02_備品を借りる.md の8章「実機で確かめること」）のテスト。
 * B-02 は、備品の行だけを FOR UPDATE で押さえ（最初の読み）、そのあとで貸出中を普通の SELECT で読む。貸出履歴の行は待たない。
 * 「待たされている」ことは、B-02 が終わらないこと（1秒）と、そのあとの結果で確かめる。遅い機械でも、動き出す前に
 * 確かめてしまわないよう、先に別の備品で B-02 を1回動かして、温めておく。
 * 2つのまとまりを別々に確定させるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * 8章の確かめる項目：同じ備品の B-02 と B-02、B-02 と B-03、B-02 と B-04、別々の備品（ID が隣り合う3つ）の B-02・B-03・B-02、
 * 借りる人の削除と同時（障害 ZPOP-497）。
 */
@DisplayName("B-02 備品を借りる：同時に操作されたとき")
class EquipmentMineEntryItemLockTest extends EquipmentMineLockTestBase {

	static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	@Autowired
	EquipmentMineEntryItemService borrowService;

	@Autowired
	EquipmentMineUpdateReturnItemService returnService;

	@Autowired
	EquipmentMineUpdateItemService confirmService;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	@Override
	protected String prefix() {
		return "ELOCK";
	}

	// ---------- 同じ備品を、2人が同時に借りる（8章 ①） ----------

	@Test
	@DisplayName("同じ備品を、2人が同時に借りる：どちらか1人だけが成功し、もう1人は 409。貸出中の行は1つだけ。何度やっても、デッドロック・500 にならない")
	void twoBorrowsOfSameEquipment() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(ippan);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long equipmentId = newEquipment(prefix() + "S" + round);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> a = executor.submit(() -> borrowAfter(start, equipmentId, ippan));
				Future<String> b = executor.submit(() -> borrowAfter(start, equipmentId, soumu));
				start.countDown();
				List<String> results = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));

				assertThat(results).containsExactlyInAnyOrder("成功", ALREADY_LENT);
				assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
				// 備品の version は、成功した1回の分だけ増える
				assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("先の人が、備品の行を押さえて貸出を足し、確定する前：B-02 は備品の行で待たされ、確定したあとで確定済みの貸出を見て 409（返却予定日が昨日でも、409 が先）。貸出履歴は増えない。備品を先に押さえ、そのあとで貸出中を読む順を、ここで確かめる")
	void waitsForOtherBorrowAndGetsConflict() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(ippan);
		long equipmentId = newEquipment(prefix() + "1");
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 先に借りる側：備品の行を FOR UPDATE で押さえ、貸出履歴を足して、確定させずに待つ
			Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				insertLoan(equipmentId, soumu);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			// B-02：最初の読みが備品の FOR UPDATE なので、そこで待たされる。返却予定日は「昨日」にしておく：
			// 待ったあとで、確定済みの貸出が見えれば 409（貸出中が返却予定日より先。9章）。順序が逆（貸出履歴を先に普通の SELECT で
			// 読む）だと、古い見え方で「貸出中でない」と判断し、返却予定日の誤り（400）になって、このテストは落ちる。
			// 重複禁止（最後の守り）に頼る実装も、400 にはならず 409 になるため、ここで見分けられる
			LocalDate yesterday = LocalDate.now(clock).minusDays(1);
			Future<?> second = executor.submit(() -> borrowService
					.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, yesterday, ippan)));
			assertThatThrownBy(() -> second.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			// 先の人が確定させると、B-02 が動き、確定済みの貸出が見えて 409 になる
			commit.countDown();
			first.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> second.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(ConflictException.class).hasMessage(ALREADY_LENT);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT user_id FROM loans WHERE equipment_id = ?", Long.class, equipmentId))
				.isEqualTo(soumu);
		// B-02 は、備品に何も書いていない
		assertThat(equipmentVersion(equipmentId)).isEqualTo(0);
	}

	@Test
	@DisplayName("備品の行を、別の人（備品の編集など）が押さえている間：B-02 は待たされ、空いたら借りられる")
	void waitsForEquipmentLockThenBorrows() throws Exception {
		long ippan = ippanId();
		warmUp(ippan);
		long equipmentId = newEquipment(prefix() + "2");
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> holder = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				locked.countDown();
				await(release);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> borrowing = executor.submit(() -> borrowService
					.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, ippan)));
			assertThatThrownBy(() -> borrowing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
			assertThat(activeLoanCount(equipmentId)).isEqualTo(0);

			release.countDown();
			holder.get(10, TimeUnit.SECONDS);
			borrowing.get(10, TimeUnit.SECONDS);
		} finally {
			release.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
	}

	// ---------- 借りる（B-02）と返す（B-03）が同時（8章 ②） ----------

	@Test
	@DisplayName("借りる（B-02）と返す（B-03）を、同じ備品に、何度同時に動かしても、デッドロック・500・二重貸出にならない。返しが先に確定していれば借りられ、まだなら 409")
	void borrowAndReturnDoNotDeadlock() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(ippan);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long loanId = newLoan(prefix() + "R" + round);
				long equipmentId = equipmentIdOf(loanId);
				CountDownLatch start = new CountDownLatch(1);
				Future<?> returning = executor.submit(() -> {
					await(start);
					returnService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, ippan));
				});
				Future<String> borrowing = executor.submit(() -> borrowAfter(start, equipmentId, soumu));
				start.countDown();
				returning.get(20, TimeUnit.SECONDS);
				String result = borrowing.get(20, TimeUnit.SECONDS);

				// 返しは、いつも成功する。B-02 は、成功か、409（まだ返却が確定していない）のどちらかだけ
				assertThat(result).isIn("成功", ALREADY_LENT);
				assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, loanId))
						.isNotNull();
				// 貸出中の行は、借りられたときだけ1つ（二重貸出は、いつもない）
				assertThat(activeLoanCount(equipmentId)).isEqualTo("成功".equals(result) ? 1 : 0);
				assertThat(equipmentVersion(equipmentId)).isEqualTo("成功".equals(result) ? 2 : 1);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 備品の編集・管理状態の変更が同時（8章 ④） ----------

	@Test
	@DisplayName("借りる（B-02）と、備品の管理状態の変更が同時：先の人が備品の行を押さえて、管理中でなくし、確定する前。B-02 は待たされ、確定したあとで最新の状態を読んで 400（この備品は借りられません）。貸出履歴は増えない（備品を FOR UPDATE で押さえている証拠）")
	void waitsForStatusChangeAndGetsNotBorrowable() throws Exception {
		long ippan = ippanId();
		warmUp(ippan);
		long equipmentId = newEquipment(prefix() + "3");
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> editing = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				jdbc.update("UPDATE equipment SET status = 'DISPOSED', version = version + 1 WHERE id = ?", equipmentId);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> borrowing = executor.submit(() -> borrowService
					.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, ippan)));
			assertThatThrownBy(() -> borrowing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			// 備品を、普通の SELECT で読む実装なら、ここで古い「管理中」を読み、借りてしまう
			commit.countDown();
			editing.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> borrowing.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(BusinessRuleException.class)
					.hasMessage("この備品は借りられません。総務へお問い合わせください。");
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
	}

	// ---------- 借りる（B-02）と返す（B-03）が同時：決まった順序（8章 ②） ----------

	@Test
	@DisplayName("返す人（B-03）が、貸出履歴の行だけを押さえて、備品の行はまだ：B-02 は貸出履歴の行を待たず、10秒以内に、まだ貸出中として 409。返却が確定する前の見え方")
	void doesNotWaitForLoanRowOfReturning() throws Exception {
		long soumu = soumuId();
		warmUp(ippanId());
		long loanId = newLoan(prefix() + "4");
		long equipmentId = equipmentIdOf(loanId);
		CountDownLatch loanLocked = new CountDownLatch(1);
		CountDownLatch proceed = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// B-03 と同じ手順の、途中：貸出履歴の行を押さえて、止まる（備品の行は、まだ）
			Future<?> returning = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM loans WHERE id = ? FOR UPDATE", Long.class, loanId);
				loanLocked.countDown();
				await(proceed);
			}));
			assertThat(loanLocked.await(10, TimeUnit.SECONDS)).isTrue();

			// B-02 は、貸出履歴の行を押さえず、普通の SELECT で読むので、待たされない（貸出履歴を FOR UPDATE で読む実装なら、ここで落ちる）
			Future<String> borrowing = executor.submit(() -> {
				try {
					borrowService.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, soumu));
					return "成功";
				} catch (ConflictException e) {
					return e.getMessage();
				}
			});
			assertThat(borrowing.get(10, TimeUnit.SECONDS)).isEqualTo(ALREADY_LENT);

			proceed.countDown();
			returning.get(10, TimeUnit.SECONDS);
		} finally {
			proceed.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(0);
	}

	@Test
	@DisplayName("返す人（B-03）が、貸出履歴 → 備品の行を押さえて、返却日を入れた、確定する前：B-02 は備品の行で待たされ、返却が確定したあとで、借りられる（貸出中の行は新しい1つだけ。備品の version は、返却と借りるの2つ分）")
	void borrowsAfterReturnCommitted() throws Exception {
		long soumu = soumuId();
		warmUp(ippanId());
		long loanId = newLoan(prefix() + "5");
		long equipmentId = equipmentIdOf(loanId);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> returning = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM loans WHERE id = ? FOR UPDATE", Long.class, loanId);
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				jdbc.update("UPDATE loans SET returned_on = ?, version = version + 1 WHERE id = ?", LocalDate.now(clock),
						loanId);
				jdbc.update("UPDATE equipment SET last_confirmed_on = ?, version = version + 1 WHERE id = ?",
						LocalDate.now(clock), equipmentId);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> borrowing = executor.submit(() -> borrowService
					.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, soumu)));
			assertThatThrownBy(() -> borrowing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			returning.get(10, TimeUnit.SECONDS);
			borrowing.get(10, TimeUnit.SECONDS);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT user_id FROM loans WHERE equipment_id = ? AND returned_on IS NULL",
				Long.class, equipmentId)).isEqualTo(soumu);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(2);
	}

	// ---------- 借りる（B-02）と確認した（B-04）が同時（8章 ③） ----------

	@Test
	@DisplayName("借りる（B-02）と、同じ人の確認した（B-04）を、同じ備品に、何度同時に動かしても、デッドロック・500 にならない。B-04 が先なら 403（まだ借りていない）、B-02 が先なら両方成功")
	void borrowAndConfirmDoNotDeadlock() throws Exception {
		long ippan = ippanId();
		warmUp(ippan);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long equipmentId = newEquipment(prefix() + "C" + round);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> borrowing = executor.submit(() -> borrowAfter(start, equipmentId, ippan));
				Future<String> confirming = executor.submit(() -> {
					await(start);
					try {
						confirmService.confirm(new EquipmentMineUpdateItemServiceInDto(List.of(equipmentId), ippan));
						return "成功";
					} catch (ForbiddenException e) {
						return e.getMessage();
					}
				});
				start.countDown();
				assertThat(borrowing.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				String confirmResult = confirming.get(20, TimeUnit.SECONDS);

				assertThat(confirmResult).isIn("成功", "借りていない備品が含まれているため、確認できません。");
				assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
				// B-02 は必ず1つ増える。B-04 も成功したなら、もう1つ増える
				assertThat(equipmentVersion(equipmentId)).isEqualTo("成功".equals(confirmResult) ? 2 : 1);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 別々の備品（ID が隣り合う3つ）を同時に（8章） ----------

	@Test
	@DisplayName("別々の備品（ID が隣り合う3つ）を、B-02・B-03・B-02 で、何十回も同時に動かしても、500・デッドロックの例外が出ない（貸出履歴の一意索引への INSERT が、近い値のあいだに共有のロックを残して、別々の備品の操作を待たせない）")
	void adjacentEquipmentsDoNotDeadlock() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(ippan);
		ExecutorService executor = Executors.newFixedThreadPool(3);
		try {
			for (int round = 0; round < 40; round++) {
				// 備品は、続けて入れる（ID が隣り合う）。真ん中の備品だけ、貸出中にしておく（B-03 が返す）
				long low = newEquipment(prefix() + "A" + round);
				long loanId = newLoan(prefix() + "B" + round);
				long middle = equipmentIdOf(loanId);
				long high = newEquipment(prefix() + "C" + round);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> borrowLow = executor.submit(() -> borrowAfter(start, low, ippan));
				Future<?> returning = executor.submit(() -> {
					await(start);
					returnService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, ippan));
				});
				Future<String> borrowHigh = executor.submit(() -> borrowAfter(start, high, soumu));
				start.countDown();

				// どれも、待たされても 20 秒以内に終わり、例外にならない（別々の備品なので、全部成功する）
				assertThat(borrowLow.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				returning.get(20, TimeUnit.SECONDS);
				assertThat(borrowHigh.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				assertThat(activeLoanCount(low)).isEqualTo(1);
				assertThat(activeLoanCount(middle)).isEqualTo(0);
				assertThat(activeLoanCount(high)).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 借りる人の削除と同時（8章 ⑤。障害 ZPOP-497） ----------

	@Test
	@DisplayName("借りる人の削除が先（削除にして、確定する前）：B-02 は借りる人の行で待たされ、確定したあとは 401（ログインしてください。）。返却予定日が昨日でも 401 が先。貸出は増えない")
	void borrowerDeletedFirst() throws Exception {
		warmUp(ippanId());
		long borrower = newBorrower();
		long equipmentId = newEquipment(prefix() + "D1");
		CountDownLatch deleted = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> deletion = executor.submit(() -> transaction.executeWithoutResult(status -> {
				markDeleted(borrower);
				deleted.countDown();
				await(commit);
			}));
			assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();

			LocalDate yesterday = LocalDate.now(clock).minusDays(1);
			Future<?> borrowing = executor.submit(() -> borrowService
					.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, yesterday, borrower)));
			assertThatThrownBy(() -> borrowing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			deletion.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> borrowing.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(UnauthorizedException.class).hasMessage("ログインしてください。");
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(0);
	}

	@Test
	@DisplayName("B-02 が先（借りる人の行を押さえて、貸出を足す前）：借りる人の削除は待たされ、B-02 が確定したあとで進む（削除する側が、この貸出を数え漏らさない）")
	void deletionWaitsForBorrow() throws Exception {
		warmUp(ippanId());
		long borrower = newBorrower();
		long equipmentId = newEquipment(prefix() + "D2");
		CountDownLatch reached = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		doAnswer(invocation -> {
			reached.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(loanCriteria).listLentByEquipmentId(equipmentId);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> borrowing = executor.submit(() -> borrowService
					.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, borrower)));
			assertThat(reached.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Long> deletion = executor
					.submit(() -> transaction.execute(status -> markDeletedAndCountLent(borrower)));
			assertThatThrownBy(() -> deletion.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			go.countDown();
			borrowing.get(10, TimeUnit.SECONDS);
			// 待ったあとの削除する側は、この貸出を数えられる
			assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(1);
		} finally {
			go.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
	}

	// ---------- 道具 ----------

	/** 合図を待って B-02 を呼び、成功なら「成功」、409 ならその文を返す（それ以外の例外は、そのまま投げて、テストを落とす） */
	private String borrowAfter(CountDownLatch start, long equipmentId, long userId) {
		await(start);
		try {
			borrowService.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, userId));
			return "成功";
		} catch (ConflictException e) {
			return e.getMessage();
		}
	}

	/** 別の備品で B-02 を1回動かし、最初の呼び出しの遅さ（クラスの読み込みなど）が、待ちの確かめに混ざらないようにする。 */
	private void warmUp(long userId) {
		long equipmentId = newEquipment(prefix() + "0");
		borrowService.entry(new EquipmentMineEntryItemServiceInDto(equipmentId, null, userId));
	}

	private void insertLoan(long equipmentId, long userId) {
		LocalDateTime now = LocalDateTime.now(clock);
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
				equipmentId, userId, now.toLocalDate(), now, now);
	}

	private long soumuId() {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EquipmentMineApiTestBase.SOUMU);
	}

	private long activeLoanCount(long equipmentId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				Long.class, equipmentId);
	}

	private int equipmentVersion(long equipmentId) {
		Map<String, Object> row = jdbc.queryForMap("SELECT version FROM equipment WHERE id = ?", equipmentId);
		return ((Number) row.get("version")).intValue();
	}
}

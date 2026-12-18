package jp.co.highjunk.equipment.api.equipment.management.update.itemformanager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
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

import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemService;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemService;
import jp.co.highjunk.equipment.api.equipment.management.update.item.service.EquipmentManagementUpdateItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemServiceInDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.constant.EquipmentStatus;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * C-08 の、同時に操作されたときの守り（詳細設計 equipment/management/C-08_総務の返却登録.md の8章「実機で確かめること」）のテスト。
 * C-08 は、貸出履歴の ID を普通の SELECT で知ったあと、貸出履歴の行を主キーで FOR UPDATE で押さえ、そのあとで備品の行を FOR UPDATE で押さえる（B-03 と同じ順）。
 * 「待たされている」ことは、C-08 が終わらないこと（1秒）と、そのあとの結果で確かめる。遅い機械でも、動き出す前に
 * 確かめてしまわないよう、先に別の備品で C-08 を1回動かして、温めておく。
 * 2つのまとまりを別々に確定させるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * 8章の確かめる項目：同じ貸出の C-08 と C-08、C-08 と B-03。同じ備品の C-08 と C-07、C-08 と C-05・C-04。別々の備品の C-08・C-07・C-08。
 */
@DisplayName("C-08 総務の返却登録：同時に操作されたとき")
class EquipmentManagementUpdateItemForManagerLockTest extends EquipmentMineLockTestBase {

	static final String ALREADY_RETURNED = "この備品はすでに返却されています";

	static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	@Autowired
	EquipmentManagementUpdateItemForManagerService returnService;

	@Autowired
	EquipmentMineUpdateReturnItemService mineReturnService;

	@Autowired
	EquipmentManagementEntryItemForManagerService registerService;

	@Autowired
	EquipmentManagementDeleteItemService deleteService;

	@Autowired
	EquipmentManagementUpdateItemService updateService;

	@Override
	protected String prefix() {
		return "C8LOCK";
	}

	// ---------- 同じ貸出を、同時に返す（8章 ①） ----------

	@Test
	@DisplayName("同じ貸出を、2つの返却登録（C-08）が同時に動く：どちらか1つだけが成功し、もう1つは 409（この備品はすでに返却されています）。何度やっても、デッドロック・500 にならない。貸出履歴・備品の version は、成功した1回の分だけ増える")
	void twoReturnsOfSameLoan() throws Exception {
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long loanId = newLoan(prefix() + "S" + round);
				long equipmentId = equipmentIdOf(loanId);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> a = executor.submit(() -> returnAfter(start, equipmentId));
				Future<String> b = executor.submit(() -> returnAfter(start, equipmentId));
				start.countDown();
				List<String> results = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));

				assertThat(results).containsExactlyInAnyOrder("成功", ALREADY_RETURNED);
				assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
				assertThat(loanVersion(loanId)).isEqualTo(1);
				assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("同じ貸出を、総務の返却登録（C-08）と借りている人の返却（B-03）が同時に動く：どちらか1つだけが成功し、もう1つは 409。何度やっても、デッドロック・500 にならない。version は、成功した1回の分だけ増える")
	void returnAndMineReturnOfSameLoan() throws Exception {
		long ippan = ippanId();
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long loanId = newLoan(prefix() + "M" + round);
				long equipmentId = equipmentIdOf(loanId);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> byManager = executor.submit(() -> returnAfter(start, equipmentId));
				Future<String> byBorrower = executor.submit(() -> {
					await(start);
					try {
						mineReturnService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, ippan));
						return "成功";
					} catch (ConflictException e) {
						return e.getMessage();
					}
				});
				start.countDown();
				List<String> results = List.of(byManager.get(20, TimeUnit.SECONDS), byBorrower.get(20, TimeUnit.SECONDS));

				assertThat(results).containsExactlyInAnyOrder("成功", ALREADY_RETURNED);
				assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
				assertThat(loanVersion(loanId)).isEqualTo(1);
				assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 行を押さえる順：貸出履歴 → 備品（8章） ----------

	@Test
	@DisplayName("備品の行を別の人が押さえている間：C-08 は、貸出履歴の行を先に押さえて、備品の行で待たされる（貸出履歴 → 備品の順の証拠）。空いたら返却を登録できる")
	void holdsLoanRowWhileWaitingForEquipment() throws Exception {
		long soumu = soumuId();
		warmUp();
		long loanId = newLoan(prefix() + "1");
		long equipmentId = equipmentIdOf(loanId);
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

			Future<?> returning = executor.submit(() -> returnService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumu)));

			// C-08 は、備品の行で待たされている間、貸出履歴の行をすでに押さえている（押さえる順が逆なら、貸出履歴の行は空いたまま）
			waitUntilLoanRowIsLocked(loanId);
			waitUntilSomeoneWaitsForLock();
			assertThatThrownBy(() -> returning.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
			// まだ何も書き換えていない
			assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
			assertThat(equipmentVersion(equipmentId)).isEqualTo(0);

			release.countDown();
			holder.get(10, TimeUnit.SECONDS);
			returning.get(10, TimeUnit.SECONDS);
		} finally {
			release.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
		assertThat(loanVersion(loanId)).isEqualTo(1);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
	}

	@Test
	@DisplayName("ほかの人（B-03 と同じ手順）が、貸出履歴 → 備品の行を押さえて返却日を入れ、同じ備品に新しい貸出も入れて、確定する前：C-08 は貸出履歴の行で待たされ、確定したあとで、最新の行（返却済み）を読み直して 409。書き換えは1回分だけ（version は 1）。新しい貸出は、まちがって返されず、そのまま")
	void rereadsLoanAfterOtherReturnCommitted() throws Exception {
		long soumu = soumuId();
		warmUp();
		long loanId = newLoan(prefix() + "2");
		long equipmentId = equipmentIdOf(loanId);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> otherReturn = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM loans WHERE id = ? FOR UPDATE", Long.class, loanId);
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				jdbc.update("UPDATE loans SET returned_on = ?, version = version + 1 WHERE id = ?", today(), loanId);
				jdbc.update("UPDATE equipment SET last_confirmed_on = ?, version = version + 1 WHERE id = ?", today(),
						equipmentId);
				// 返した直後に、同じ備品を別の人が借りた（新しい貸出 L2。確定の前）
				jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
						equipmentId, soumu, today(), java.time.LocalDateTime.now(clock), java.time.LocalDateTime.now(clock));
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			// 確定前の貸出履歴は、普通の SELECT では「貸出中」に見える。C-08 は、その ID を使って、貸出履歴の行で待たされる
			Future<?> returning = executor.submit(() -> returnService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), "メモ", soumu)));
			// C-08 が、貸出履歴の行のロックを待ち始めるまで待つ（動き出しが遅くて、確定したあとに読む形にならないように）
			waitUntilSomeoneWaitsForLock();
			assertThatThrownBy(() -> returning.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			otherReturn.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> returning.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(ConflictException.class).hasMessage(ALREADY_RETURNED);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(loanVersion(loanId)).isEqualTo(1);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
		// C-08 は何も書いていない（メモは入らない）
		assertThat(jdbc.queryForObject("SELECT memo FROM loans WHERE id = ?", String.class, loanId)).isNull();
		// 古い貸出履歴の ID を使っても、新しい貸出（L2）を、まちがって返さない（12章 No.7 の安全の理由）
		java.util.Map<String, Object> second = jdbc.queryForMap(
				"SELECT returned_on, memo, version, updated_by FROM loans WHERE equipment_id = ? AND id <> ?", equipmentId, loanId);
		assertThat(second.get("returned_on")).isNull();
		assertThat(second.get("memo")).isNull();
		assertThat(((Number) second.get("version")).intValue()).isEqualTo(0);
		assertThat(second.get("updated_by")).isNull();
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
	}

	@Test
	@DisplayName("ほかの人が、貸出履歴を取り消して（deleted_at を入れて）確定する前：C-08 は貸出履歴の行で待たされ、確定したあとで、取り消された行を読み直して 409（この備品はすでに返却されています）。何も書き換えない")
	void rereadsLoanAfterCancelCommitted() throws Exception {
		long soumu = soumuId();
		warmUp();
		long loanId = newLoan(prefix() + "6");
		long equipmentId = equipmentIdOf(loanId);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> cancelling = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM loans WHERE id = ? FOR UPDATE", Long.class, loanId);
				jdbc.update("UPDATE loans SET deleted_at = ?, version = version + 1 WHERE id = ?",
						java.time.LocalDateTime.now(clock), loanId);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> returning = executor.submit(() -> returnService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumu)));
			waitUntilSomeoneWaitsForLock();
			assertThatThrownBy(() -> returning.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			cancelling.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> returning.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(ConflictException.class).hasMessage(ALREADY_RETURNED);
		} finally {
			commit.countDown();
			stop(executor);
		}
		// 取り消された行のまま（返却日は空、version は取り消しの1回分）。備品は変わらない
		assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, loanId)).isNull();
		assertThat(loanVersion(loanId)).isEqualTo(1);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(0);
	}

	@Test
	@DisplayName("貸出履歴を押さえたあと、備品の行を待っている間に、備品が削除された（ふつうは起きない。貸出中の備品は削除できない）：C-08 は、備品の行を読み直して 404（対象が見つかりません。）。何も書き換えない")
	void notFoundWhenEquipmentDeletedWhileWaiting() throws Exception {
		long soumu = soumuId();
		warmUp();
		long loanId = newLoan(prefix() + "7");
		long equipmentId = equipmentIdOf(loanId);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> deleting = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				jdbc.update("UPDATE equipment SET deleted_at = ?, version = version + 1 WHERE id = ?",
						java.time.LocalDateTime.now(clock), equipmentId);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> returning = executor.submit(() -> returnService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumu)));
			// 備品の削除が確定する前の、普通の読みでは、備品も貸出中も見えるので、貸出履歴を押さえて、備品の行で待たされる
			waitUntilLoanRowIsLocked(loanId);
			waitUntilSomeoneWaitsForLock();
			assertThatThrownBy(() -> returning.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			deleting.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> returning.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(NotFoundException.class);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, loanId)).isNull();
		assertThat(loanVersion(loanId)).isEqualTo(0);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
	}

	// ---------- 返却（C-08）と貸出（C-07）が同時（8章 ②） ----------

	@Test
	@DisplayName("返却（C-08）と貸出（C-07）を、同じ備品に、何度同時に動かしても、デッドロック・500・二重貸出にならない。C-08 はいつも成功。C-07 は、成功（返却が先に確定）か 409（まだ貸出中）。貸出中の行は、C-07 が成功したときだけ1つ")
	void returnAndRegisterDoNotDeadlock() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long loanId = newLoan(prefix() + "R" + round);
				long equipmentId = equipmentIdOf(loanId);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> returning = executor.submit(() -> returnAfter(start, equipmentId));
				Future<String> registering = executor.submit(() -> {
					await(start);
					try {
						registerService.entry(new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippan,
								today(), null, soumu));
						return "成功";
					} catch (ConflictException e) {
						return e.getMessage();
					}
				});
				start.countDown();
				String returnResult = returning.get(20, TimeUnit.SECONDS);
				String registerResult = registering.get(20, TimeUnit.SECONDS);

				assertThat(returnResult).isEqualTo("成功");
				assertThat(registerResult).isIn("成功", ALREADY_LENT);
				assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, loanId))
						.isNotNull();
				boolean registered = "成功".equals(registerResult);
				assertThat(activeLoanCount(equipmentId)).isEqualTo(registered ? 1 : 0);
				assertThat(equipmentVersion(equipmentId)).isEqualTo(registered ? 2 : 1);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 返却（C-08）と削除（C-05）が同時（8章 ③） ----------

	@Test
	@DisplayName("返却（C-08）と削除（C-05）を、同じ備品に、何度同時に動かしても、デッドロック・500 にならない。どちらの順でも矛盾しない（C-05 が先に貸出中を見て 400 になるか、C-08 が先に確定して C-05 が削除できる）。返却は、いつも成功する")
	void returnAndDeleteDoNotDeadlock() throws Exception {
		long soumu = soumuId();
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long loanId = newLoan(prefix() + "D" + round);
				long equipmentId = equipmentIdOf(loanId);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> returning = executor.submit(() -> returnAfter(start, equipmentId));
				Future<String> deleting = executor.submit(() -> {
					await(start);
					try {
						deleteService.delete(new EquipmentManagementDeleteItemServiceInDto(equipmentId, soumu, false));
						return "成功";
					} catch (BusinessRuleException e) {
						return "貸出中";
					}
				});
				start.countDown();
				String returnResult = returning.get(20, TimeUnit.SECONDS);
				String deleteResult = deleting.get(20, TimeUnit.SECONDS);

				assertThat(returnResult).isEqualTo("成功");
				assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, loanId))
						.isNotNull();
				// 貸出中のまま、備品だけが削除されることはない
				assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
				assertThat(equipmentDeleted(equipmentId)).isEqualTo("成功".equals(deleteResult));
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 返却（C-08）と備品の変更（C-04）が同時（8章 ③） ----------

	@Test
	@DisplayName("返却（C-08）と備品の変更（C-04）を、同じ貸出中の備品に、何度同時に動かしても、デッドロック・500 にならない。返却はいつも成功する。C-04 は、成功か、version が合わない 409（返却が先に備品の version を進めたとき）。備品の version は、成功した分だけ増える")
	void returnAndUpdateDoNotDeadlock() throws Exception {
		long soumu = soumuId();
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long loanId = newLoan(prefix() + "U" + round);
				long equipmentId = equipmentIdOf(loanId);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> returning = executor.submit(() -> returnAfter(start, equipmentId));
				Future<String> updating = executor.submit(() -> {
					await(start);
					try {
						updateService.update(new EquipmentManagementUpdateItemServiceInDto(equipmentId, 0, 1L,
								EquipmentStatus.MANAGED, "変更後", null, null, null, null, null, null, null, null, null, null,
								soumu));
						return "成功";
					} catch (ConflictException e) {
						return "409";
					}
				});
				start.countDown();
				String returnResult = returning.get(20, TimeUnit.SECONDS);
				String updateResult = updating.get(20, TimeUnit.SECONDS);

				assertThat(returnResult).isEqualTo("成功");
				assertThat(updateResult).isIn("成功", "409");
				assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, loanId))
						.isNotNull();
				assertThat(equipmentVersion(equipmentId)).isEqualTo("成功".equals(updateResult) ? 2 : 1);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 別々の備品を同時に（8章） ----------

	@Test
	@DisplayName("別々の備品（続けて入れた3つ）を、C-08・C-07・C-08 で、何十回も同時に動かしても、500・デッドロックの例外が出ない（返却日を入れて貸出履歴の一意索引が変わるあいだ、別々の備品の貸出登録が待たされない）。全部成功する")
	void adjacentEquipmentsDoNotDeadlock() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(3);
		try {
			for (int round = 0; round < 40; round++) {
				// 備品は、続けて入れる（ID が隣り合う）。両端は貸出中（C-08 が返す）、真ん中は貸出中でない（C-07 が貸す）
				long lowLoan = newLoan(prefix() + "A" + round);
				long low = equipmentIdOf(lowLoan);
				long middle = newEquipment(prefix() + "B" + round);
				long highLoan = newLoan(prefix() + "C" + round);
				long high = equipmentIdOf(highLoan);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> returnLow = executor.submit(() -> returnAfter(start, low));
				Future<?> registering = executor.submit(() -> {
					await(start);
					registerService.entry(new EquipmentManagementEntryItemForManagerServiceInDto(middle, ippan, today(),
							null, soumu));
				});
				Future<String> returnHigh = executor.submit(() -> returnAfter(start, high));
				start.countDown();

				// どれも、待たされても 20 秒以内に終わり、例外にならない（別々の備品なので、全部成功する）
				assertThat(returnLow.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				registering.get(20, TimeUnit.SECONDS);
				assertThat(returnHigh.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				assertThat(activeLoanCount(low)).isEqualTo(0);
				assertThat(activeLoanCount(middle)).isEqualTo(1);
				assertThat(activeLoanCount(high)).isEqualTo(0);
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("別々の備品を、2つの返却登録（C-08）で、何十回も同時に動かしても、どちらも成功する（待たされず、デッドロックしない）")
	void differentEquipmentsBothSucceed() throws Exception {
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 40; round++) {
				long first = equipmentIdOf(newLoan(prefix() + "X" + round));
				long second = equipmentIdOf(newLoan(prefix() + "Y" + round));
				CountDownLatch start = new CountDownLatch(1);
				Future<String> a = executor.submit(() -> returnAfter(start, first));
				Future<String> b = executor.submit(() -> returnAfter(start, second));
				start.countDown();
				assertThat(a.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				assertThat(b.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				assertThat(activeLoanCount(first)).isEqualTo(0);
				assertThat(activeLoanCount(second)).isEqualTo(0);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 道具 ----------

	/** 合図を待って C-08 を呼び（返却日は今日。ログインは総務）、成功なら「成功」、409 ならその文を返す（それ以外の例外は、そのまま投げて、テストを落とす） */
	private String returnAfter(CountDownLatch start, long equipmentId) {
		await(start);
		try {
			returnService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumuId()));
			return "成功";
		} catch (ConflictException e) {
			return e.getMessage();
		}
	}

	/** 別の備品で C-08 を1回動かし、最初の呼び出しの遅さ（クラスの読み込みなど）が、待ちの確かめに混ざらないようにする。 */
	private void warmUp() {
		long equipmentId = equipmentIdOf(newLoan(prefix() + "0"));
		returnService.returnItem(
				new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumuId()));
	}

	/** 貸出履歴の行が、だれかに押さえられるまで（最大10秒）待つ。押さえられているかは、「押さえられている行は飛ばす」読み方で確かめる（行が空いていれば、すぐ手放す） */
	private void waitUntilLoanRowIsLocked(long loanId) throws InterruptedException {
		long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < limit) {
			List<Long> free = jdbc.queryForList("SELECT id FROM loans WHERE id = ? FOR UPDATE SKIP LOCKED", Long.class,
					loanId);
			if (free.isEmpty()) {
				return;
			}
			Thread.sleep(20);
		}
		throw new AssertionError("C-08 が、貸出履歴の行を押さえなかった（10秒待った）");
	}

	/**
	 * 別のまとまりが、FOR UPDATE の読みで、行のロックを待ち始めるまで（最大10秒）待つ。
	 * テスト用のユーザには、ロックの待ちを見る権限（performance_schema・PROCESS）がないので、同じユーザの接続の一覧（SHOW FULL PROCESSLIST）で、
	 * FOR UPDATE を含む文が実行中（Query）のまま1秒以上続いていることを「待たされている」と見なす（押さえている側は、動いていない接続＝Sleep）。
	 */
	private void waitUntilSomeoneWaitsForLock() throws InterruptedException {
		long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < limit) {
			for (java.util.Map<String, Object> row : jdbc.queryForList("SHOW FULL PROCESSLIST")) {
				Object command = valueOf(row, "Command");
				Object info = valueOf(row, "Info");
				Object time = valueOf(row, "Time");
				if ("Query".equals(command) && info != null && info.toString().toUpperCase().contains("FOR UPDATE")
						&& time != null && ((Number) time).longValue() >= 1) {
					return;
				}
			}
			Thread.sleep(50);
		}
		throw new AssertionError("C-08 が、行のロックを待ち始めなかった（10秒待った）");
	}

	private static Object valueOf(java.util.Map<String, Object> row, String key) {
		for (java.util.Map.Entry<String, Object> entry : row.entrySet()) {
			if (entry.getKey().equalsIgnoreCase(key)) {
				return entry.getValue();
			}
		}
		return null;
	}

	private LocalDate today() {
		return LocalDate.now(clock);
	}

	private long soumuId() {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EquipmentMineApiTestBase.SOUMU);
	}

	private long activeLoanCount(long equipmentId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				Long.class, equipmentId);
	}

	private int loanVersion(long loanId) {
		return jdbc.queryForObject("SELECT version FROM loans WHERE id = ?", Integer.class, loanId);
	}

	private int equipmentVersion(long equipmentId) {
		return jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId);
	}

	private boolean equipmentDeleted(long equipmentId) {
		return jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
				equipmentId);
	}
}

package jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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

import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemService;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemServiceInDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.testsupport.EquipmentMineApiTestBase;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * C-07 の、同時に操作されたときの守り（詳細設計 equipment/management/C-07_総務の貸出登録.md の8章「実機で確かめること」）のテスト。
 * C-07 は、備品の行を FOR UPDATE で押さえ（最初の読み）、そのあとで貸出中などを普通の SELECT で読む。貸出履歴の行は待たない。
 * 「待たされている」ことは、C-07 が終わらないこと（1秒）と、そのあとの結果で確かめる。遅い機械でも、動き出す前に
 * 確かめてしまわないよう、先に別の備品で C-07 を1回動かして、温めておく。
 * 2つのまとまりを別々に確定させるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * 8章の確かめる項目：同じ備品の C-07 と C-07、C-07 と B-03、C-07 と C-05。別々の備品（ID が隣り合う3つ）の C-07・B-03・C-07。
 * 借用者の削除と同時（障害 ZPOP-497）：借用者の行は FOR SHARE で押さえる。
 */
@DisplayName("C-07 総務の貸出登録：同時に操作されたとき")
class EquipmentManagementEntryItemForManagerLockTest extends EquipmentMineLockTestBase {

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	@Autowired
	EquipmentManagementEntryItemForManagerService registerService;

	@Autowired
	EquipmentMineUpdateReturnItemService returnService;

	@Autowired
	EquipmentManagementDeleteItemService deleteService;

	@Override
	protected String prefix() {
		return "C7LOCK";
	}

	// ---------- 同じ備品を、2人の総務が同時に登録する（8章 ①） ----------

	@Test
	@DisplayName("同じ備品を、2つの登録が同時に動く：どちらか1つだけが成功し、もう1つは 409。貸出中の行は1つだけ。何度やっても、デッドロック・500 にならない")
	void twoRegistrationsOfSameEquipment() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(soumu);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long equipmentId = newEquipment(prefix() + "S" + round);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> a = executor.submit(() -> registerAfter(start, equipmentId, ippan));
				Future<String> b = executor.submit(() -> registerAfter(start, equipmentId, soumu));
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
	@DisplayName("先の登録が、備品の行を押さえて貸出を足し、確定する前：C-07 は備品の行で待たされ、確定したあとで確定済みの貸出を見て 409（貸出日が明日でも、409 が先）。貸出履歴は増えない。備品を先に押さえ、そのあとで貸出中を読む順を、ここで確かめる")
	void waitsForOtherRegistrationAndGetsConflict() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(soumu);
		long equipmentId = newEquipment(prefix() + "1");
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 先に登録する側：備品の行を FOR UPDATE で押さえ、貸出履歴を足して、確定させずに待つ
			Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				insertLoan(equipmentId, soumu);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			// C-07：最初の読みが備品の FOR UPDATE なので、そこで待たされる。貸出日は「明日」にしておく：
			// 待ったあとで、確定済みの貸出が見えれば 409（貸出中が入力欄の誤りより先。9章）。順序が逆（貸出履歴を先に普通の SELECT で
			// 読む）だと、古い見え方で「貸出中でない」と判断し、貸出日の誤り（400）になって、このテストは落ちる
			LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
			Future<?> second = executor.submit(() -> registerService.entry(
					new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippan, tomorrow, null, soumu)));
			assertThatThrownBy(() -> second.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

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
		// C-07 は、備品に何も書いていない
		assertThat(equipmentVersion(equipmentId)).isEqualTo(0);
	}

	@Test
	@DisplayName("備品の行を、別の人（備品の編集など）が押さえている間：C-07 は待たされ、空いたら登録できる")
	void waitsForEquipmentLockThenRegisters() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(soumu);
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

			Future<?> registering = executor.submit(() -> registerService.entry(
					new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippan, today(), null, soumu)));
			assertThatThrownBy(() -> registering.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
			assertThat(activeLoanCount(equipmentId)).isEqualTo(0);

			release.countDown();
			holder.get(10, TimeUnit.SECONDS);
			registering.get(10, TimeUnit.SECONDS);
		} finally {
			release.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
	}

	@Test
	@DisplayName("備品の管理状態の変更が同時：先の人が備品の行を押さえて、管理中でなくし、確定する前。C-07 は待たされ、確定したあとで最新の状態を読んで 400（管理中でない）。貸出履歴は増えない（備品を FOR UPDATE で押さえている証拠）")
	void waitsForStatusChangeAndGetsNotManaged() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(soumu);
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

			Future<?> registering = executor.submit(() -> registerService.entry(
					new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippan, today(), null, soumu)));
			assertThatThrownBy(() -> registering.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			// 備品を、普通の SELECT で読む実装なら、ここで古い「管理中」を読み、登録してしまう
			commit.countDown();
			editing.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> registering.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOf(BusinessRuleException.class).hasMessage("E00096");
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(1);
	}

	// ---------- 登録（C-07）と返す（B-03）が同時（8章 ②） ----------

	@Test
	@DisplayName("登録（C-07）と返す（B-03）を、同じ備品に、何度同時に動かしても、デッドロック・500・二重貸出にならない。返しが先に確定していれば登録でき、まだなら 409")
	void registerAndReturnDoNotDeadlock() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(soumu);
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
				Future<String> registering = executor.submit(() -> registerAfter(start, equipmentId, soumu));
				start.countDown();
				returning.get(20, TimeUnit.SECONDS);
				String result = registering.get(20, TimeUnit.SECONDS);

				// 返しは、いつも成功する。C-07 は、成功か、409（まだ返却が確定していない）のどちらかだけ
				assertThat(result).isIn("成功", ALREADY_LENT);
				assertThat(jdbc.queryForObject("SELECT returned_on FROM loans WHERE id = ?", Object.class, loanId))
						.isNotNull();
				// 貸出中の行は、登録できたときだけ1つ（二重貸出は、いつもない）
				assertThat(activeLoanCount(equipmentId)).isEqualTo("成功".equals(result) ? 1 : 0);
				assertThat(equipmentVersion(equipmentId)).isEqualTo("成功".equals(result) ? 2 : 1);
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("返す人（B-03）が、貸出履歴の行だけを押さえて、備品の行はまだ：C-07 は貸出履歴の行を待たず、10秒以内に、まだ貸出中として 409。返却が確定する前の見え方")
	void doesNotWaitForLoanRowOfReturning() throws Exception {
		long soumu = soumuId();
		warmUp(soumu);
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

			// C-07 は、貸出履歴の行を押さえず、普通の SELECT で読むので、待たされない（貸出履歴を FOR UPDATE で読む実装なら、ここで落ちる）
			Future<String> registering = executor.submit(() -> registerAfter(new CountDownLatch(0), equipmentId, soumu));
			assertThat(registering.get(10, TimeUnit.SECONDS)).isEqualTo(ALREADY_LENT);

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
	@DisplayName("返す人（B-03）が、貸出履歴 → 備品の行を押さえて、返却日を入れた、確定する前：C-07 は備品の行で待たされ、返却が確定したあとで、登録できる（貸出中の行は新しい1つだけ。備品の version は、返却と登録の2つ分）")
	void registersAfterReturnCommitted() throws Exception {
		long soumu = soumuId();
		warmUp(soumu);
		long loanId = newLoan(prefix() + "5");
		long equipmentId = equipmentIdOf(loanId);
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> returning = executor.submit(() -> transaction.executeWithoutResult(status -> {
				jdbc.queryForObject("SELECT id FROM loans WHERE id = ? FOR UPDATE", Long.class, loanId);
				jdbc.queryForObject("SELECT id FROM equipment WHERE id = ? FOR UPDATE", Long.class, equipmentId);
				jdbc.update("UPDATE loans SET returned_on = ?, version = version + 1 WHERE id = ?", today(), loanId);
				jdbc.update("UPDATE equipment SET last_confirmed_on = ?, version = version + 1 WHERE id = ?", today(),
						equipmentId);
				locked.countDown();
				await(commit);
			}));
			assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<?> registering = executor.submit(() -> registerService.entry(
					new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, soumu, today(), null, soumu)));
			assertThatThrownBy(() -> registering.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			returning.get(10, TimeUnit.SECONDS);
			registering.get(10, TimeUnit.SECONDS);
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT user_id FROM loans WHERE equipment_id = ? AND returned_on IS NULL",
				Long.class, equipmentId)).isEqualTo(soumu);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(2);
	}

	// ---------- 登録（C-07）と削除（C-05）が同時（8章 ③） ----------

	@Test
	@DisplayName("登録（C-07）と削除（C-05）を、同じ備品に、何度同時に動かしても、デッドロック・500 にならない。登録が先なら削除は 400（貸出中）、削除が先なら登録は 404。どちらの結果でも、貸出中の備品が削除されることはない")
	void registerAndDeleteDoNotDeadlock() throws Exception {
		long soumu = soumuId();
		warmUp(soumu);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long equipmentId = newEquipment(prefix() + "D" + round);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> registering = executor.submit(() -> {
					await(start);
					try {
						registerService.entry(new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, soumu,
								today(), null, soumu));
						return "成功";
					} catch (NotFoundException e) {
						return "404";
					}
				});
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
				String registerResult = registering.get(20, TimeUnit.SECONDS);
				String deleteResult = deleting.get(20, TimeUnit.SECONDS);

				if ("成功".equals(registerResult)) {
					// 登録が先：貸出中なので、削除はできない
					assertThat(deleteResult).isEqualTo("貸出中");
					assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
					assertThat(equipmentDeleted(equipmentId)).isFalse();
				} else {
					// 削除が先：備品がなくなったので、登録は 404
					assertThat(registerResult).isEqualTo("404");
					assertThat(deleteResult).isEqualTo("成功");
					assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
					assertThat(equipmentDeleted(equipmentId)).isTrue();
				}
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 別々の備品（ID が隣り合う3つ）を同時に（8章） ----------

	@Test
	@DisplayName("別々の備品（ID が隣り合う3つ）を、C-07・B-03・C-07 で、何十回も同時に動かしても、500・デッドロックの例外が出ない（貸出履歴の一意索引への INSERT が、近い値のあいだに共有のロックを残して、別々の備品の操作を待たせない）")
	void adjacentEquipmentsDoNotDeadlock() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(soumu);
		ExecutorService executor = Executors.newFixedThreadPool(3);
		try {
			for (int round = 0; round < 40; round++) {
				// 備品は、続けて入れる（ID が隣り合う）。真ん中の備品だけ、貸出中にしておく（B-03 が返す）
				long low = newEquipment(prefix() + "A" + round);
				long loanId = newLoan(prefix() + "B" + round);
				long middle = equipmentIdOf(loanId);
				long high = newEquipment(prefix() + "C" + round);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> registerLow = executor.submit(() -> registerAfter(start, low, ippan));
				Future<?> returning = executor.submit(() -> {
					await(start);
					returnService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, ippan));
				});
				Future<String> registerHigh = executor.submit(() -> registerAfter(start, high, soumu));
				start.countDown();

				// どれも、待たされても 20 秒以内に終わり、例外にならない（別々の備品なので、全部成功する）
				assertThat(registerLow.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				returning.get(20, TimeUnit.SECONDS);
				assertThat(registerHigh.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				assertThat(activeLoanCount(low)).isEqualTo(1);
				assertThat(activeLoanCount(middle)).isEqualTo(0);
				assertThat(activeLoanCount(high)).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("別々の備品を、2つの登録（C-07）で、何十回も同時に動かしても、どちらも成功する（待たされず、デッドロックしない）")
	void differentEquipmentsBothSucceed() throws Exception {
		long ippan = ippanId();
		long soumu = soumuId();
		warmUp(soumu);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 40; round++) {
				long first = newEquipment(prefix() + "X" + round);
				long second = newEquipment(prefix() + "Y" + round);
				CountDownLatch start = new CountDownLatch(1);
				Future<String> a = executor.submit(() -> registerAfter(start, first, ippan));
				Future<String> b = executor.submit(() -> registerAfter(start, second, soumu));
				start.countDown();
				assertThat(a.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				assertThat(b.get(20, TimeUnit.SECONDS)).isEqualTo("成功");
				assertThat(activeLoanCount(first)).isEqualTo(1);
				assertThat(activeLoanCount(second)).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 借用者の削除と同時（8章。障害 ZPOP-497） ----------

	@Test
	@DisplayName("借用者の削除が先（削除にして、確定する前）：C-07 は借用者の行で待たされ、確定したあとは 400（userId：借用者を選んでください）。貸出は増えない")
	void borrowerDeletedFirst() throws Exception {
		warmUp(soumuId());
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

			Future<?> registering = executor.submit(() -> registerService.entry(
					new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, borrower, today(), null, soumuId())));
			assertThatThrownBy(() -> registering.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			commit.countDown();
			deletion.get(10, TimeUnit.SECONDS);
			assertThatThrownBy(() -> registering.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.cause().isInstanceOfSatisfying(FieldErrorException.class, e -> assertThat(e.getErrors())
							.containsExactly(ErrorItem.ofField("userId", "借用者を選んでください")));
		} finally {
			commit.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(0);
		assertThat(equipmentVersion(equipmentId)).isEqualTo(0);
	}

	@Test
	@DisplayName("C-07 が先（借用者の行を押さえて、貸出を足す前）：借用者の削除は待たされ、C-07 が確定したあとで進む（削除する側が、この貸出を数え漏らさない）")
	void deletionWaitsForRegistration() throws Exception {
		warmUp(soumuId());
		long borrower = newBorrower();
		long equipmentId = newEquipment(prefix() + "D2");
		CountDownLatch reached = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		doAnswer(invocation -> {
			reached.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(loanCriteria).insert(any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> registering = executor.submit(() -> registerService.entry(
					new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, borrower, today(), null, soumuId())));
			assertThat(reached.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Long> deletion = executor
					.submit(() -> transaction.execute(status -> markDeletedAndCountLent(borrower)));
			assertThatThrownBy(() -> deletion.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

			go.countDown();
			registering.get(10, TimeUnit.SECONDS);
			// 待ったあとの削除する側は、この貸出を数えられる
			assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(1);
		} finally {
			go.countDown();
			stop(executor);
		}
		assertThat(activeLoanCount(equipmentId)).isEqualTo(1);
	}

	// ---------- 道具 ----------

	/** 合図を待って C-07 を呼び（貸出日は今日。ログインは総務）、成功なら「成功」、409 ならその文を返す（それ以外の例外は、そのまま投げて、テストを落とす） */
	private String registerAfter(CountDownLatch start, long equipmentId, long borrowerId) {
		await(start);
		try {
			registerService.entry(new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, borrowerId,
					today(), null, soumuId()));
			return "成功";
		} catch (ConflictException e) {
			return e.getMessage();
		}
	}

	/** 別の備品で C-07 を1回動かし、最初の呼び出しの遅さ（クラスの読み込みなど）が、待ちの確かめに混ざらないようにする。 */
	private void warmUp(long soumu) {
		long equipmentId = newEquipment(prefix() + "0");
		registerService.entry(
				new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippanId(), today(), null, soumu));
	}

	private LocalDate today() {
		return LocalDate.now(clock);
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

	private boolean equipmentDeleted(long equipmentId) {
		return jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class,
				equipmentId);
	}
}

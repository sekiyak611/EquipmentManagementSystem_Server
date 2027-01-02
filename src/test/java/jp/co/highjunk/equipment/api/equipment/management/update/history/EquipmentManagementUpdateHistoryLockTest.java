package jp.co.highjunk.equipment.api.equipment.management.update.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemService;
import jp.co.highjunk.equipment.api.equipment.management.delete.item.service.EquipmentManagementDeleteItemServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.entry.itemformanager.service.EquipmentManagementEntryItemForManagerServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.history.service.EquipmentManagementUpdateHistoryService;
import jp.co.highjunk.equipment.api.equipment.management.update.history.service.EquipmentManagementUpdateHistoryServiceInDto;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerService;
import jp.co.highjunk.equipment.api.equipment.management.update.itemformanager.service.EquipmentManagementUpdateItemForManagerServiceInDto;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemService;
import jp.co.highjunk.equipment.api.equipment.mine.update.returnitem.service.EquipmentMineUpdateReturnItemServiceInDto;
import jp.co.highjunk.equipment.common.error.BusinessRuleException;
import jp.co.highjunk.equipment.common.error.ConflictException;
import jp.co.highjunk.equipment.common.error.ErrorItem;
import jp.co.highjunk.equipment.common.error.FieldErrorException;
import jp.co.highjunk.equipment.common.error.NotFoundException;
import jp.co.highjunk.equipment.dao.criteria.LoanCriteria;
import jp.co.highjunk.equipment.testsupport.EquipmentMineLockTestBase;

/**
 * D-02 の、同時に操作されたときの守りと、デッドロックにならないこと
 * （詳細設計 equipment/management/D-02_貸出履歴を直す.md の8章「実機で確かめること」、common.md 3.23）のテスト。
 * D-02 は、貸出履歴の行（最初の読みから FOR UPDATE）→ 備品の行（FOR UPDATE）の順に押さえ、押さえたあとで、同じ備品のほかの履歴を普通の SELECT で読む。
 * 相手のまとまり（トランザクション）を本当に開いたままにして、押さえる順番と待ち方を確かめる。「待たされている」ことは、1秒たっても終わらないことで確かめる。
 * 遅い機械でも、動き出す前に確かめてしまわないよう、最初に別の備品で D-02 を1回動かして、温めておく。
 * 2つのまとまりを別々に確定させるので、@Transactional を付けない（EquipmentMineLockTestBase）。
 * D-02 と D-03（同じ貸出履歴。両方の順）は EquipmentManagementDeleteHistoryLockTest に書いた（同じ組み合わせを重ねて書かない）。
 * 8章の確かめる項目：同じ貸出履歴の D-02 と D-02・C-08・B-03。同じ備品の D-02 と D-02（別の履歴）・C-07・C-05・備品を押さえる処理。
 * ない貸出履歴の ID の D-02 と C-07。別々の備品。デッドロックにならないこと。借用者の削除と同時（障害 ZPOP-497）。
 */
@DisplayName("D-02 貸出履歴を直す：同時に操作されたとき")
class EquipmentManagementUpdateHistoryLockTest extends EquipmentMineLockTestBase {

	static final String VERSION_CONFLICT = "ほかの人が先にこの履歴を更新しました。画面を開き直して、最新の内容を確かめてください。";

	static final String ALREADY_LENT = "この備品はすでに貸し出されています";

	@Autowired
	EquipmentManagementUpdateHistoryService updateService;

	@Autowired
	EquipmentManagementUpdateItemForManagerService returnByManagerService;

	@Autowired
	EquipmentMineUpdateReturnItemService returnByOwnerService;

	@Autowired
	EquipmentManagementEntryItemForManagerService lendService;

	@Autowired
	EquipmentManagementDeleteItemService deleteItemService;

	@MockitoSpyBean
	LoanCriteria loanCriteria;

	@Override
	protected String prefix() {
		return "D2L";
	}

	// ---------- 同じ貸出履歴 ----------

	@Test
	@DisplayName("最初の読みが FOR UPDATE：別の処理が貸出履歴の行を押さえている間、D-02 は待たされ、放されたあとで直せる")
	void firstReadWaitsForLoanRow() throws Exception {
		warmUp();
		long loanId = newLoan("D2L001");
		Holder other = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			other.start(executor, () -> jdbc.queryForObject("SELECT id FROM loans WHERE id = ? AND deleted_at IS NULL FOR UPDATE",
					Long.class, loanId));
			Future<?> update = executor.submit(() -> updateService.update(lentDto(loanId, "直した", 0)));
			assertBlocked(update);

			other.release();
			update.get(10, TimeUnit.SECONDS);
			assertThat(memo(loanId)).isEqualTo("直した");
			assertThat(version(loanId)).isEqualTo(1);
		} finally {
			other.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-02 と D-02 が同じ履歴を同じ version でほぼ同時に直す：1人だけ成功し、あとの人は 409。version は1だけ増える")
	void updateAndUpdateSameLoan() throws Exception {
		warmUp();
		for (int round = 0; round < 10; round++) {
			long loanId = newLoan("D2L01" + round);
			CyclicBarrier start = new CyclicBarrier(2);
			ExecutorService executor = Executors.newFixedThreadPool(2);
			try {
				List<Future<?>> both = new ArrayList<>();
				for (String memo : List.of("甲", "乙")) {
					both.add(executor.submit(() -> {
						start.await(10, TimeUnit.SECONDS);
						updateService.update(lentDto(loanId, memo, 0));
						return null;
					}));
				}
				List<Throwable> errors = new ArrayList<>();
				for (Future<?> f : both) {
					Throwable error = outcome(f);
					if (error != null) {
						errors.add(error);
					}
				}
				assertThat(errors).as("round %d", round).hasSize(1);
				assertThat(errors.get(0)).as("round %d", round).isInstanceOf(ConflictException.class).hasMessage(VERSION_CONFLICT);
				assertThat(version(loanId)).as("round %d", round).isEqualTo(1);
				assertThat(memo(loanId)).as("round %d", round).isIn("甲", "乙");
			} finally {
				stop(executor);
			}
		}
	}

	@Test
	@DisplayName("C-08（総務の返却登録）が貸出履歴の行を押さえている間、D-02 は待たされ、C-08 が確定したあとは、古い version で 409。直らない")
	void updateWaitsForReturnByManager() throws Exception {
		warmUp();
		long loanId = newLoan("D2L020");
		long equipmentId = equipmentIdOf(loanId);
		Holder returning = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			returning.start(executor, () -> returnByManagerService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumuId())));
			Future<?> update = executor.submit(() -> updateService.update(lentDto(loanId, "直した", 0)));
			assertBlocked(update);

			returning.release();
			ConflictException error = failure(update, ConflictException.class);
			assertThat(error).hasMessage(VERSION_CONFLICT);
			assertThat(memo(loanId)).isNull();
			assertThat(version(loanId)).isEqualTo(1);
		} finally {
			returning.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-02 が貸出履歴の行を押さえている間、C-08 は待たされ、D-02 が確定したあと、直した貸出中の履歴を返却できる（どちらも成功。version は2）")
	void returnByManagerWaitsForUpdate() throws Exception {
		warmUp();
		long loanId = newLoan("D2L021");
		long equipmentId = equipmentIdOf(loanId);
		Holder update = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			update.start(executor, () -> updateService.update(lentDto(loanId, "直した", 0)));
			Future<?> returning = executor.submit(() -> returnByManagerService.returnItem(
					new EquipmentManagementUpdateItemForManagerServiceInDto(equipmentId, today(), null, soumuId())));
			assertBlocked(returning);

			update.release();
			returning.get(10, TimeUnit.SECONDS);
			assertThat(version(loanId)).isEqualTo(2);
			assertThat(jdbc.queryForObject("SELECT returned_on IS NOT NULL FROM loans WHERE id = ?", Boolean.class, loanId)).isTrue();
		} finally {
			update.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-02 が貸出履歴の行を押さえている間、B-03（自分の返却）は待たされ、D-02 が確定したあと、返却できる")
	void returnByOwnerWaitsForUpdate() throws Exception {
		warmUp();
		long loanId = newLoan("D2L022");
		Holder update = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			update.start(executor, () -> updateService.update(lentDto(loanId, "直した", 0)));
			Future<?> returning = executor.submit(
					() -> returnByOwnerService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, ippanId())));
			assertBlocked(returning);

			update.release();
			returning.get(10, TimeUnit.SECONDS);
			assertThat(version(loanId)).isEqualTo(2);
			assertThat(memo(loanId)).isEqualTo("直した");
		} finally {
			update.release();
			stop(executor);
		}
	}

	// ---------- 同じ備品（備品の行で並ぶ） ----------

	@Test
	@DisplayName("同じ備品の別の履歴の D-02 と D-02：貸出履歴の行は別々で待たないが、備品の行で並ぶ。あとの人は、先の人が確定した最新の履歴で期間の重なりを確かめる（400）")
	void sameEquipmentOtherLoanSeesLatest() throws Exception {
		warmUp();
		long equipmentId = newEquipment("D2L030");
		long first = returnedLoan(equipmentId, today().minusDays(30), today().minusDays(25));
		long second = returnedLoan(equipmentId, today().minusDays(20), today().minusDays(15));
		Holder firstUpdate = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			// 先の人：first の返却日を 21日前まで延ばす（second の貸出日は 20日前なので重ならない）。備品の行を押さえたまま待つ
			firstUpdate.start(executor, () -> updateService.update(returnedDto(first, today().minusDays(30), today().minusDays(21), 0)));
			// あとの人：second の貸出日を 22日前に早める。直す前の first（返却日 25日前）となら重ならないが、先の人が確定したあとの first（21日前まで）とは重なる
			Future<?> secondUpdate = executor.submit(
					() -> updateService.update(returnedDto(second, today().minusDays(22), today().minusDays(15), 0)));
			assertBlocked(secondUpdate);

			firstUpdate.release();
			// 先の人が確定した最新の履歴（first は 21日前まで）と、second（22日前から）は重なる
			BusinessRuleException error = failure(secondUpdate, BusinessRuleException.class);
			assertThat(error.getMessage()).contains("と期間が重なっています");
			assertThat(version(second)).isZero();
			assertThat(version(first)).isEqualTo(1);
		} finally {
			firstUpdate.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("備品の行を押さえている別の処理（C-04・C-06・B-04 など）の間、D-02 は待たされ、終わったあとで直せる。D-02 は備品を書き換えない（version・最終確認日はそのまま）")
	void waitsForEquipmentHolder() throws Exception {
		warmUp();
		long loanId = newLoan("D2L031");
		long equipmentId = equipmentIdOf(loanId);
		Holder equipmentHolder = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			equipmentHolder.start(executor, () -> jdbc.queryForObject(
					"SELECT id FROM equipment WHERE id = ? AND deleted_at IS NULL FOR UPDATE", Long.class, equipmentId));
			Future<?> update = executor.submit(() -> updateService.update(lentDto(loanId, "直した", 0)));
			assertBlocked(update);

			equipmentHolder.release();
			update.get(10, TimeUnit.SECONDS);
			assertThat(memo(loanId)).isEqualTo("直した");
			assertThat(jdbc.queryForObject("SELECT version FROM equipment WHERE id = ?", Integer.class, equipmentId)).isZero();
			assertThat(jdbc.queryForObject("SELECT last_confirmed_on FROM equipment WHERE id = ?", java.sql.Date.class, equipmentId))
					.isNull();
		} finally {
			equipmentHolder.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("C-07（貸出の登録）が備品の行を押さえている間、D-02 は待たされ、C-07 が確定したあと、新しい貸出を含めて確かめる：返却日を空にする直しは 400（新しい履歴がある）")
	void reopenWaitsForLend() throws Exception {
		warmUp();
		long equipmentId = newEquipment("D2L040");
		long returned = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		Holder lend = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			lend.start(executor, () -> lendService.entry(lendDto(equipmentId)));
			Future<?> reopen = executor.submit(() -> updateService.update(returnedDto(returned, today().minusDays(10), null, 0)));
			assertBlocked(reopen);

			lend.release();
			FieldErrorException error = failure(reopen, FieldErrorException.class);
			assertThat(error.getErrors()).containsExactly(
					ErrorItem.ofField("returnedOn", "この履歴より新しい履歴があるため、返却日は空にできません"));
			assertThat(returnedOn(returned)).isNotNull();
			assertThat(version(returned)).isZero();
		} finally {
			lend.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-02 が備品の行を押さえている間（返却日を空にして貸出中に戻す）、C-07 は待たされ、D-02 が確定したあとは 409（すでに貸し出されています）。二重貸出にならない")
	void lendWaitsForReopen() throws Exception {
		warmUp();
		long equipmentId = newEquipment("D2L041");
		long returned = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		Holder reopen = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			reopen.start(executor, () -> updateService.update(returnedDto(returned, today().minusDays(10), null, 0)));
			Future<?> lend = executor.submit(() -> lendService.entry(lendDto(equipmentId)));
			assertBlocked(lend);

			reopen.release();
			ConflictException error = failure(lend, ConflictException.class);
			assertThat(error).hasMessage(ALREADY_LENT);
			assertThat(activeLoans(equipmentId)).isEqualTo(1);
		} finally {
			reopen.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("C-05（備品の削除）が備品の行を押さえている間、D-02 は待たされ、C-05 が確定して備品が削除済みになったあと、返却日を空にする直しは 400（削除された備品の履歴は、返却日を空にできません）")
	void reopenAfterEquipmentDeleted() throws Exception {
		warmUp();
		long equipmentId = newEquipment("D2L042");
		long returned = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		Holder delete = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			delete.start(executor, () -> deleteItemService.delete(new EquipmentManagementDeleteItemServiceInDto(equipmentId, soumuId(), true)));
			Future<?> reopen = executor.submit(() -> updateService.update(returnedDto(returned, today().minusDays(10), null, 0)));
			assertBlocked(reopen);

			delete.release();
			FieldErrorException error = failure(reopen, FieldErrorException.class);
			assertThat(error.getErrors()).containsExactly(
					ErrorItem.ofField("returnedOn", "削除された備品の履歴は、返却日を空にできません"));
			assertThat(returnedOn(returned)).isNotNull();
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM equipment WHERE id = ?", Boolean.class, equipmentId))
					.isTrue();
		} finally {
			delete.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("D-02 が備品の行を押さえている間（返却日を空にした）、C-05 は待たされ、D-02 が確定したあと、貸出中なので 400（E00022）。備品は削除されない")
	void deleteItemWaitsForReopen() throws Exception {
		warmUp();
		long equipmentId = newEquipment("D2L043");
		long returned = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		Holder reopen = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			reopen.start(executor, () -> updateService.update(returnedDto(returned, today().minusDays(10), null, 0)));
			Future<?> delete = executor.submit(
					() -> deleteItemService.delete(new EquipmentManagementDeleteItemServiceInDto(equipmentId, soumuId(), true)));
			assertBlocked(delete);

			reopen.release();
			BusinessRuleException error = failure(delete, BusinessRuleException.class);
			assertThat(error).hasMessage("E00022");
			assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM equipment WHERE id = ?", Boolean.class, equipmentId)).isTrue();
		} finally {
			reopen.release();
			stop(executor);
		}
	}

	// ---------- ない・別々の備品・デッドロック ----------

	@Test
	@DisplayName("別々の備品：D-02（備品 A の履歴）が確定する前でも、C-07（備品 B）は待たされず、どちらも成功する")
	void differentEquipment() throws Exception {
		warmUp();
		long loanId = newLoan("D2L050");
		long otherEquipment = newEquipment("D2L051");
		Holder update = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			update.start(executor, () -> updateService.update(lentDto(loanId, "直した", 0)));
			Future<?> lend = executor.submit(() -> lendService.entry(lendDto(otherEquipment)));
			lend.get(5, TimeUnit.SECONDS);

			update.release();
			assertThat(memo(loanId)).isEqualTo("直した");
			assertThat(activeLoans(otherEquipment)).isEqualTo(1);
		} finally {
			update.release();
			stop(executor);
		}
	}

	@Test
	@DisplayName("ない貸出履歴の ID の D-02（404）と C-07 が同時：C-07 は待たされず成功し、デッドロックにならない（何度か繰り返す）")
	void missingLoanAndLend() throws Exception {
		warmUp();
		long missing = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 100000 FROM loans", Long.class);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 15; round++) {
				long equipmentId = newEquipment("D2L06" + round);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> update = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					updateService.update(lentDto(missing, "直した", 0));
					return null;
				});
				Future<?> lend = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return lendService.entry(lendDto(equipmentId));
				});
				Throwable updateError = outcome(update);
				Throwable lendError = outcome(lend);
				assertThat(updateError).as("round %d D-02", round).isInstanceOf(NotFoundException.class);
				assertThat(lendError).as("round %d C-07", round).isNull();
				assertThat(activeLoans(equipmentId)).as("round %d", round).isEqualTo(1);
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("同じ備品で、D-02（返却日を空にする）と C-07（貸出の登録）を同時に何度も：デッドロックにならず、貸出中の履歴は多くても1件。二重貸出にならない")
	void noDeadlockWhenRacingWithLend() throws Exception {
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 25; round++) {
				long equipmentId = newEquipment("D2L07" + round);
				long returned = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> reopen = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					updateService.update(returnedDto(returned, today().minusDays(10), null, 0));
					return null;
				});
				Future<?> lend = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return lendService.entry(lendDto(equipmentId));
				});
				Throwable reopenError = outcome(reopen);
				Throwable lendError = outcome(lend);
				assertThat(hasDeadlock(reopenError)).as("round %d D-02: %s", round, reopenError).isFalse();
				assertThat(hasDeadlock(lendError)).as("round %d C-07: %s", round, lendError).isFalse();
				// どちらか一方だけが成功する（先に備品を押さえたほう）
				assertThat(activeLoans(equipmentId)).as("round %d", round).isEqualTo(1);
				assertThat(reopenError == null ^ lendError == null).as("round %d D-02=%s C-07=%s", round, reopenError, lendError).isTrue();
				if (reopenError != null) {
					assertThat(reopenError).as("round %d", round).isInstanceOf(FieldErrorException.class);
				} else {
					assertThat(lendError).as("round %d", round).isInstanceOf(ConflictException.class).hasMessage(ALREADY_LENT);
				}
			}
		} finally {
			stop(executor);
		}
	}

	@Test
	@DisplayName("同じ履歴で、D-02 と B-03（自分の返却）を同時に何度も：デッドロックにならない（どちらも貸出履歴 → 備品の順）")
	void noDeadlockWhenRacingWithReturn() throws Exception {
		warmUp();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				long loanId = newLoan("D2L08" + round);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<?> update = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					updateService.update(lentDto(loanId, "直した", 0));
					return null;
				});
				Future<?> returning = executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					return returnByOwnerService.returnItem(new EquipmentMineUpdateReturnItemServiceInDto(loanId, null, ippanId()));
				});
				Throwable updateError = outcome(update);
				Throwable returnError = outcome(returning);
				assertThat(hasDeadlock(updateError)).as("round %d D-02: %s", round, updateError).isFalse();
				assertThat(hasDeadlock(returnError)).as("round %d B-03: %s", round, returnError).isFalse();
				// B-03 は、D-02 のあとでも成功する（返却日が空のまま）。D-02 は、B-03 が先なら 409（version）
				assertThat(returnError).as("round %d B-03", round).isNull();
				if (updateError != null) {
					assertThat(updateError).as("round %d", round).isInstanceOf(ConflictException.class).hasMessage(VERSION_CONFLICT);
				}
			}
		} finally {
			stop(executor);
		}
	}

	// ---------- 借用者の削除と同時（8章。障害 ZPOP-497） ----------

	@Test
	@DisplayName("借用者の削除が先（削除にして、確定する前）：返却日を空にする D-02（借用者は変えない）は借用者の行で待たされ、確定したあとは 400（returnedOn：E00123）。履歴は変わらない")
	void reopenWaitsForBorrowerDeletion() throws Exception {
		warmUp();
		long borrower = newBorrower();
		long equipmentId = newEquipment("D2LD1");
		long loanId = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		jdbc.update("UPDATE loans SET user_id = ? WHERE id = ?", borrower, loanId);
		Holder deletion = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			deletion.start(executor, () -> markDeleted(borrower));
			Future<?> update = executor.submit(() -> updateService.update(new EquipmentManagementUpdateHistoryServiceInDto(
					loanId, borrower, today().minusDays(10), null, null, null, 0, soumuId())));
			assertBlocked(update);

			deletion.release();
			assertThat(failure(update, FieldErrorException.class).getErrors())
					.containsExactly(ErrorItem.ofField("returnedOn", "E00123"));
		} finally {
			deletion.release();
			stop(executor);
		}
		assertThat(returnedOn(loanId)).isNotNull();
		assertThat(version(loanId)).isEqualTo(0);
	}

	@Test
	@DisplayName("変える先の借用者の削除が先：借用者を変える D-02 は借用者の行で待たされ、確定したあとは 400（userId：借用者を選んでください）。履歴は変わらない")
	void changeBorrowerWaitsForDeletion() throws Exception {
		warmUp();
		long borrower = newBorrower();
		long equipmentId = newEquipment("D2LD2");
		long loanId = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		Holder deletion = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			deletion.start(executor, () -> markDeleted(borrower));
			Future<?> update = executor.submit(() -> updateService.update(new EquipmentManagementUpdateHistoryServiceInDto(
					loanId, borrower, today().minusDays(10), null, today().minusDays(5), null, 0, soumuId())));
			assertBlocked(update);

			deletion.release();
			assertThat(failure(update, FieldErrorException.class).getErrors())
					.containsExactly(ErrorItem.ofField("userId", "借用者を選んでください"));
		} finally {
			deletion.release();
			stop(executor);
		}
		assertThat(jdbc.queryForObject("SELECT user_id FROM loans WHERE id = ?", Long.class, loanId)).isEqualTo(ippanId());
		assertThat(version(loanId)).isEqualTo(0);
	}

	@Test
	@DisplayName("変える先の借用者の削除が先：貸出中の履歴の借用者を変える D-02（返却日は空のまま）は待たされ、確定したあとは 400（userId：借用者を選んでください）。借用者は変わらない")
	void changeBorrowerOfLentLoanWaitsForDeletion() throws Exception {
		warmUp();
		long borrower = newBorrower();
		long loanId = newLoan("D2LD4");
		Holder deletion = new Holder();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			deletion.start(executor, () -> markDeleted(borrower));
			Future<?> update = executor.submit(() -> updateService.update(new EquipmentManagementUpdateHistoryServiceInDto(
					loanId, borrower, today().minusDays(2), null, null, null, 0, soumuId())));
			assertBlocked(update);

			deletion.release();
			assertThat(failure(update, FieldErrorException.class).getErrors())
					.containsExactly(ErrorItem.ofField("userId", "借用者を選んでください"));
		} finally {
			deletion.release();
			stop(executor);
		}
		assertThat(jdbc.queryForObject("SELECT user_id FROM loans WHERE id = ?", Long.class, loanId)).isEqualTo(ippanId());
		assertThat(version(loanId)).isEqualTo(0);
	}

	@Test
	@DisplayName("D-02 が先（返却日を空にする。借用者の行を押さえて、書き換える前）：借用者の削除は待たされ、D-02 が確定したあとで進む（削除する側が、この貸出を数え漏らさない）")
	void deletionWaitsForReopen() throws Exception {
		warmUp();
		long borrower = newBorrower();
		long equipmentId = newEquipment("D2LD3");
		long loanId = returnedLoan(equipmentId, today().minusDays(10), today().minusDays(5));
		jdbc.update("UPDATE loans SET user_id = ? WHERE id = ?", borrower, loanId);
		CountDownLatch reached = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		doAnswer(invocation -> {
			reached.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(loanCriteria).updateByIdAndVersion(anyLong(), anyInt(), any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> update = executor.submit(() -> updateService.update(new EquipmentManagementUpdateHistoryServiceInDto(
					loanId, borrower, today().minusDays(10), null, null, null, 0, soumuId())));
			assertThat(reached.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Long> deletion = executor
					.submit(() -> transaction.execute(status -> markDeletedAndCountLent(borrower)));
			assertBlocked(deletion);

			go.countDown();
			update.get(10, TimeUnit.SECONDS);
			// 待ったあとの削除する側は、この貸出を数えられる
			assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(1);
		} finally {
			go.countDown();
			stop(executor);
		}
		assertThat(activeLoans(equipmentId)).isEqualTo(1);
	}

	// ここから下は、テストの道具

	LocalDate today() {
		return LocalDate.now(clock);
	}

	long soumuId() {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, "soumu@example.com");
	}

	/** 貸出中の履歴（newLoan の貸出日は2日前）を、そのまま（メモだけ）直す DTO */
	EquipmentManagementUpdateHistoryServiceInDto lentDto(long loanId, String memo, int version) {
		return new EquipmentManagementUpdateHistoryServiceInDto(loanId, ippanId(), today().minusDays(2), null, null, memo, version,
				soumuId());
	}

	/** 貸出日と返却日を指定して直す DTO（借用者は変えない） */
	EquipmentManagementUpdateHistoryServiceInDto returnedDto(long loanId, LocalDate lentOn, LocalDate returnedOn, int version) {
		return new EquipmentManagementUpdateHistoryServiceInDto(loanId, ippanId(), lentOn, null, returnedOn, null, version, soumuId());
	}

	EquipmentManagementEntryItemForManagerServiceInDto lendDto(long equipmentId) {
		return new EquipmentManagementEntryItemForManagerServiceInDto(equipmentId, ippanId(), today(), null, soumuId());
	}

	/** 返却済みの貸出履歴を、指定した備品に入れ、ID を返す */
	long returnedLoan(long equipmentId, LocalDate lentOn, LocalDate returnedOn) {
		jdbc.update("INSERT INTO loans (equipment_id, user_id, lent_on, returned_on, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, NOW(), NOW())", equipmentId, ippanId(), lentOn, returnedOn);
		return jdbc.queryForObject("SELECT MAX(id) FROM loans WHERE equipment_id = ?", Long.class, equipmentId);
	}

	String memo(long loanId) {
		return jdbc.queryForObject("SELECT memo FROM loans WHERE id = ?", String.class, loanId);
	}

	int version(long loanId) {
		return jdbc.queryForObject("SELECT version FROM loans WHERE id = ?", Integer.class, loanId);
	}

	Object returnedOn(long loanId) {
		return jdbc.queryForMap("SELECT returned_on FROM loans WHERE id = ?", loanId).get("returned_on");
	}

	int activeLoans(long equipmentId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM loans WHERE equipment_id = ? AND returned_on IS NULL AND deleted_at IS NULL",
				Integer.class, equipmentId);
	}

	/** 最初に別の備品で D-02 を1回動かして、温めておく（動き出す前に「待たされている」と確かめてしまわないため） */
	void warmUp() {
		long loanId = newLoan("D2L000");
		updateService.update(lentDto(loanId, "温め", 0));
	}

	/** まとまりを開いたまま待つ側（確定の合図が来るまで、押さえた行を放さない） */
	class Holder {

		final CountDownLatch commit = new CountDownLatch(1);

		Future<?> future;

		void start(ExecutorService executor, Runnable work) throws Exception {
			CountDownLatch worked = new CountDownLatch(1);
			future = executor.submit(() -> transaction.executeWithoutResult(status -> {
				work.run();
				worked.countDown();
				await(commit);
			}));
			assertThat(worked.await(10, TimeUnit.SECONDS)).isTrue();
		}

		void release() {
			commit.countDown();
			if (future != null) {
				try {
					future.get(10, TimeUnit.SECONDS);
				} catch (Exception ignored) {
					// 後始末。失敗は、テスト本体の確かめで見つかる
				}
			}
		}
	}

	/** 1秒待っても終わらない（待たされている）ことを確かめる。 */
	static void assertBlocked(Future<?> future) throws Exception {
		try {
			future.get(1, TimeUnit.SECONDS);
			throw new AssertionError("待たされずに終わった");
		} catch (TimeoutException expected) {
			// 待たされている
		}
	}

	/** 終わるのを待ち、投げた例外が type であることを確かめて返す。 */
	static <T extends Throwable> T failure(Future<?> future, Class<T> type) throws Exception {
		try {
			future.get(10, TimeUnit.SECONDS);
		} catch (ExecutionException e) {
			assertThat(e.getCause()).isInstanceOf(type);
			return type.cast(e.getCause());
		}
		throw new AssertionError(type.getSimpleName() + " にならなかった");
	}

	/** 終わるのを待ち、成功なら null、失敗なら投げた例外を返す。 */
	static Throwable outcome(Future<?> future) throws Exception {
		try {
			future.get(30, TimeUnit.SECONDS);
			return null;
		} catch (ExecutionException e) {
			return e.getCause();
		}
	}

	static boolean hasDeadlock(Throwable error) {
		List<Throwable> seen = new ArrayList<>();
		for (Throwable t = error; t != null && !seen.contains(t); t = t.getCause()) {
			seen.add(t);
			if (t instanceof DeadlockLoserDataAccessException) {
				return true;
			}
		}
		return false;
	}
}

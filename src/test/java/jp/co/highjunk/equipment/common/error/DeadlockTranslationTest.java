package jp.co.highjunk.equipment.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import jp.co.highjunk.equipment.dao.criteria.CategoryCriteria;

/**
 * 本当にデッドロックを起こして、データベースが処理をやめたときに、Criteria クラス（MyBatis）から出てくる例外が
 * DeadlockLoserDataAccessException であること（GlobalExceptionHandler が 503 に変える対象。詳細設計 common.md 3.6）を確かめる。
 * 種別の2つの行を、2つのまとまりが逆の順に FOR UPDATE で押さえる（行は変えない）。
 */
@SpringBootTest
@DisplayName("デッドロックのとき、MyBatis から DeadlockLoserDataAccessException が出る")
class DeadlockTranslationTest {

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	CategoryCriteria categoryCriteria;

	@Test
	@DisplayName("2つのまとまりが種別の行を逆の順に押さえると、片方が DeadlockLoserDataAccessException になり、もう片方は成功する")
	void deadlockIsTranslated() throws Exception {
		List<Long> ids = jdbc.queryForList("SELECT id FROM categories WHERE deleted_at IS NULL ORDER BY id LIMIT 2",
				Long.class);
		assertThat(ids).hasSize(2);
		long first = ids.get(0);
		long second = ids.get(1);
		CountDownLatch bothHoldFirst = new CountDownLatch(2);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> a = executor.submit(() -> lockInOrder(first, second, bothHoldFirst));
			Future<?> b = executor.submit(() -> lockInOrder(second, first, bothHoldFirst));
			int failures = 0;
			for (Future<?> f : List.of(a, b)) {
				try {
					f.get(30, TimeUnit.SECONDS);
				} catch (ExecutionException e) {
					assertThat(e.getCause()).isInstanceOf(DeadlockLoserDataAccessException.class);
					failures++;
				}
			}
			assertThat(failures).as("デッドロックで処理をやめられたのは、片方だけ").isEqualTo(1);
		} finally {
			executor.shutdownNow();
		}
	}

	private void lockInOrder(long firstId, long secondId, CountDownLatch bothHoldFirst) {
		transaction.executeWithoutResult(status -> {
			categoryCriteria.findByIdForUpdate(firstId);
			bothHoldFirst.countDown();
			try {
				bothHoldFirst.await(10, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			categoryCriteria.findByIdForUpdate(secondId);
		});
	}
}

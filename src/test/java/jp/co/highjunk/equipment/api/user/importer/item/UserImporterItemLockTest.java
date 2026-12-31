package jp.co.highjunk.equipment.api.user.importer.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import jp.co.highjunk.equipment.common.security.LoginUser;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.dao.criteria.RoleCriteria;
import jp.co.highjunk.equipment.dao.criteria.UserCriteria;
import jp.co.highjunk.equipment.testsupport.CsrfTestHelper;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * I-01 の、同時に動いたときの守り（詳細設計 user/I-01_ユーザのCSV取り込み.md の8章の①〜④。common.md 3.23）のテスト。
 * 実際のデータベースで、複数の処理を同時に動かし、デッドロック（503）や不具合（500）にならないことを確かめる。
 * 2つ以上の処理を別々に動かすので、このテストは @Transactional を付けず、最後に足したものを消して元に戻す。
 * 順番を決めて確かめるテストは、片方を users に足す直前などで止めてから、もう片方を動かし、待つことを確かめる。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("I-01 ユーザのCSVを取り込む：同時に動いたとき")
class UserImporterItemLockTest {

	private static final String SOUMU = "soumu@example.com";

	/** 最初のデータの、総務の権限 */
	private static final long SOUMU_ROLE_ID = 1L;

	/** 最初のデータの、一般社員の権限（順番の行） */
	private static final long IPPAN_ROLE_ID = 2L;

	private static final String HEADER = "ユーザID,氏名,メールアドレス,権限";

	/** このテストで足すユーザの userCode の頭 */
	private static final String PREFIX = "IL";

	private static final int ROUNDS = 15;

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	FakeSlackSender slack;

	@MockitoSpyBean
	RoleCriteria roleCriteria;

	@MockitoSpyBean
	UserCriteria userCriteria;

	private long maxTokenId;

	private long maxUserId;

	private long maxRoleId;

	@BeforeEach
	void remember() {
		maxTokenId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM password_tokens", Long.class);
		maxUserId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM users", Long.class);
		maxRoleId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM roles", Long.class);
		slack.clear();
	}

	@AfterEach
	void restore() {
		jdbc.update("DELETE FROM password_tokens WHERE id > ?", maxTokenId);
		jdbc.update("DELETE FROM users WHERE id > ?", maxUserId);
		jdbc.update("DELETE FROM role_permissions WHERE role_id > ?", maxRoleId);
		jdbc.update("DELETE FROM roles WHERE id > ?", maxRoleId);
		slack.clear();
	}

	// ---------------------------------------------------------------- ① 取り込みどうし

	@Test
	@DisplayName("① 同じ人たちを、違う順で同時に取り込む：15回とも、1つは 201、もう1つは 400（すでに使われています）。503・500 にならない")
	void sameUsersInReverseOrderAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			String a = line("a" + round, "");
			String b = line("b" + round, "");
			String c = line("c" + round, "");

			List<Result> results = runAtTheSameTime(List.of(
					() -> importCsv(csrf, a, b, c),
					() -> importCsv(csrf, c, b, a)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactlyInAnyOrder(201, 400);
			for (Result result : results) {
				if (result.getStatus() == 400) {
					assertThat(result.getBody()).contains("このユーザIDはすでに使われています")
							.contains("このメールアドレスはすでに使われています");
				}
			}
		}
		assertThat(userCount()).isEqualTo(ROUNDS * 3);
	}

	@Test
	@DisplayName("① 先の取り込みが users に足している間：あとの取り込みは順番の行で待ち（ほかの行は押さえない）、確定のあと「すでに使われています」")
	void secondImportWaitsForTheFirst() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> first = executor.submit(() -> importCsv(csrf, line("w1", "")));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> second = executor.submit(() -> importCsv(csrf, line("w1", "")));
			// 順番の行を押さえに来て（2回目）、そこで待つ。ほかの権限の行は、先の取り込みの1回だけ
			verify(roleCriteria, timeout(5000).times(2)).findIdByIdForUpdate(IPPAN_ROLE_ID);
			assertStillWaiting(second);
			verify(roleCriteria, times(1)).findIdByIdForUpdate(SOUMU_ROLE_ID);

			go.countDown();
			assertThat(first.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			Result result = second.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).isEqualTo(400);
			assertThat(result.getBody()).contains("このユーザIDはすでに使われています");
		} finally {
			stop(executor, go);
		}
		assertThat(userCount()).isEqualTo(1);
	}

	// ---------------------------------------------------------------- ② 取り込みと G-03

	@Test
	@DisplayName("② 取り込みが先（users に足す直前で止める）：G-03（ファイルにない権限）は権限の行で待ち、確定のあと 400（すでに使われています）。デッドロックにならない")
	void importFirstThenUserEntry() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("IL権限g");
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv(csrf, line("g1", ""), line("g2", "")));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> entry = executor.submit(() -> entry(csrf, PREFIX + "g2", "il-g2@example.com", roleId));
			verify(roleCriteria, timeout(5000)).findIdByIdForShare(roleId);
			assertStillWaiting(entry);

			go.countDown();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			Result result = entry.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).isEqualTo(400);
			assertThat(result.getBody()).contains("このユーザIDはすでに使われています");
		} finally {
			stop(executor, go);
		}
		assertThat(userCount()).isEqualTo(2);
	}

	@Test
	@DisplayName("② G-03 が先（users に足す直前で止める）：取り込みは権限の行で待ち、確定のあと 400（すでに使われています）。何も足さない")
	void userEntryFirstThenImport() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("IL権限h");
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> entry = executor.submit(() -> entry(csrf, PREFIX + "h2", "il-h2@example.com", roleId));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> importing = executor.submit(() -> importCsv(csrf, line("h1", ""), line("h2", "")));
			verify(roleCriteria, timeout(5000)).findIdByIdForUpdate(roleId);
			assertStillWaiting(importing);

			go.countDown();
			assertThat(entry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			Result result = importing.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).isEqualTo(400);
			assertThat(result.getBody()).contains("このユーザIDはすでに使われています");
		} finally {
			stop(executor, go);
		}
		assertThat(userCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("② 取り込みと G-03（一般社員でない権限。同じユーザID・メールアドレス）が同時：15回とも、片方だけ成功し、デッドロック（503）・500 にならない")
	void importAndUserEntryAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("IL権限i");
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			String first = line("i" + r + "x", "");
			String shared = line("i" + r + "y", "");

			List<Result> results = runAtTheSameTime(List.of(
					() -> importCsv(csrf, first, shared),
					() -> entry(csrf, PREFIX + "i" + r + "y", "il-i" + r + "y@example.com", roleId)));

			// 取り込みが勝てば [201, 400]、G-03 が勝てば [400, 201]
			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).containsExactlyInAnyOrder(201, 400);
		}
	}

	@Test
	@DisplayName("② 「権限を管理する」を持たない人の取り込みも、すべての権限の行を押さえる：G-03 が先なら、権限の行で待つ")
	void importWithoutPermissionManageAlsoLocksRoles() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long operatorRoleId = insertRole("IL登録だけ");
		jdbc.update("INSERT INTO role_permissions (role_id, permission_code) VALUES (?, 'USER_CREATE')", operatorRoleId);
		jdbc.update("INSERT INTO users (user_code, name, email, role_id, created_at, updated_at)"
				+ " VALUES ('ILop', '登録だけの人', 'il-operator@example.com', ?, NOW(), NOW())", operatorRoleId);
		long roleId = insertRole("IL権限n");
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> entry = executor.submit(() -> entry(csrf, PREFIX + "n1", "il-n1@example.com", roleId));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> importing = executor
					.submit(() -> importCsvAs("il-operator@example.com", csrf, line("n2", "")));
			verify(roleCriteria, timeout(5000)).findIdByIdForUpdate(roleId);
			assertStillWaiting(importing);

			go.countDown();
			assertThat(entry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
		} finally {
			stop(executor, go);
		}
	}

	// ---------------------------------------------------------------- ③ 取り込みと H-05

	@Test
	@DisplayName("③ 取り込みが先：H-05（ファイルに書いた権限の削除）は順番の行で待ち、確定のあと「1人」で消さない")
	void importFirstThenRoleDelete() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("IL権限j");
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv(csrf, line("j1", "IL権限j")));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> deletion = executor.submit(() -> deleteRole(csrf, roleId));
			// H-05 は順番の行で待つ（消す権限の行は、取り込みの1回だけ）
			verify(roleCriteria, timeout(5000).times(2)).findIdByIdForUpdate(IPPAN_ROLE_ID);
			assertStillWaiting(deletion);
			verify(roleCriteria, times(1)).findIdByIdForUpdate(roleId);

			go.countDown();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			Result result = deletion.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).isEqualTo(400);
			assertThat(result.getBody()).contains("1人");
		} finally {
			stop(executor, go);
		}
		assertThat(deleted(roleId)).isFalse();
		assertThat(userCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("③ H-05 が先（消す書き換えの直前で止める）：取り込みは待ち、確定のあと「この名前の権限はありません」。何も足さない")
	void roleDeleteFirstThenImport() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		long roleId = insertRole("IL権限k");
		CountDownLatch beforeDelete = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		doAnswer(invocation -> {
			beforeDelete.countDown();
			await(go);
			return invocation.callRealMethod();
		}).when(roleCriteria).markDeleted(eq(roleId), any(), anyInt(), any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> deletion = executor.submit(() -> deleteRole(csrf, roleId));
			assertThat(beforeDelete.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> importing = executor.submit(() -> importCsv(csrf, line("k1", "IL権限k")));
			assertStillWaiting(importing);

			go.countDown();
			assertThat(deletion.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
			Result result = importing.get(10, TimeUnit.SECONDS);
			assertThat(result.getStatus()).isEqualTo(400);
			assertThat(result.getBody()).contains("この名前の権限はありません");
		} finally {
			stop(executor, go);
		}
		assertThat(deleted(roleId)).isTrue();
		assertThat(userCount()).isZero();
	}

	@Test
	@DisplayName("③ 取り込みと H-05 が同時：15回とも、取り込みが成功して削除は 400 か、削除が成功して取り込みは 400。削除済みの権限のユーザはできない")
	void importAndRoleDeleteAtTheSameTime() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		for (int round = 0; round < ROUNDS; round++) {
			int r = round;
			String roleName = "IL権限l" + r;
			long roleId = insertRole(roleName);

			List<Result> results = runAtTheSameTime(List.of(
					() -> importCsv(csrf, line("l" + r, roleName)),
					() -> deleteRole(csrf, roleId)));

			assertThat(results).extracting(Result::getStatus).as("%d 回目", round).isIn(List.of(201, 400), List.of(400, 200));
			// 削除できた権限には、ユーザがいない。削除できなかった権限には、取り込んだ1人がいる
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role_id = ?", Integer.class, roleId))
					.as("%d 回目", round).isEqualTo(deleted(roleId) ? 0 : 1);
		}
	}

	// ---------------------------------------------------------------- ④ 取り込みと H-03

	@Test
	@DisplayName("④ 取り込み中の H-03（権限を作る）：取り込みが終わるまで待ってから、201")
	void roleEntryWaitsForImport() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch beforeInsert = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		stopBeforeFirstInsert(beforeInsert, go);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> importing = executor.submit(() -> importCsv(csrf, line("m1", "")));
			assertThat(beforeInsert.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> roleEntry = executor.submit(() -> entryRole(csrf, "IL権限m"));
			verify(roleCriteria, timeout(5000)).findIdByIdForShare(IPPAN_ROLE_ID);
			assertStillWaiting(roleEntry);

			go.countDown();
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertThat(roleEntry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
		} finally {
			stop(executor, go);
		}
	}

	@Test
	@DisplayName("④ H-03 が先（権限を足した直後で止める）：取り込みは待ち、確定のあと、その新しい権限の名前で 201（READ_COMMITTED で読み直す）")
	void roleEntryFirstThenImport() throws Exception {
		RequestPostProcessor csrf = CsrfTestHelper.csrfToken(mockMvc);
		CountDownLatch inserted = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		doAnswer(invocation -> {
			Object result = invocation.callRealMethod();
			inserted.countDown();
			await(go);
			return result;
		}).when(roleCriteria).insert(any());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Result> roleEntry = executor.submit(() -> entryRole(csrf, "IL権限o"));
			assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();

			Future<Result> importing = executor.submit(() -> importCsv(csrf, line("o1", "IL権限o")));
			assertStillWaiting(importing);

			go.countDown();
			assertThat(roleEntry.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
			assertThat(importing.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(201);
		} finally {
			stop(executor, go);
		}
		assertThat(jdbc.queryForObject(
				"SELECT role_id FROM users WHERE user_code = ?", Long.class, PREFIX + "o1")).isEqualTo(
						jdbc.queryForObject("SELECT id FROM roles WHERE name = 'IL権限o'", Long.class));
	}

	// ---------------------------------------------------------------- 道具

	@Getter
	@AllArgsConstructor
	private static class Result {

		private final int status;

		private final String body;
	}

	/** 最初の users への INSERT の直前で止める（2つ目からの INSERT は止めない）。 */
	private void stopBeforeFirstInsert(CountDownLatch reached, CountDownLatch go) {
		AtomicBoolean first = new AtomicBoolean(true);
		doAnswer(invocation -> {
			if (first.getAndSet(false)) {
				reached.countDown();
				await(go);
			}
			return invocation.callRealMethod();
		}).when(userCriteria).insert(any());
	}

	/** 全部の処理を、そろって動き出すように待たせてから、同時に動かし、結果を並べた順に返す。 */
	private List<Result> runAtTheSameTime(List<Callable<Result>> tasks) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
		CountDownLatch ready = new CountDownLatch(tasks.size());
		CountDownLatch go = new CountDownLatch(1);
		try {
			List<Future<Result>> futures = new ArrayList<>();
			for (Callable<Result> task : tasks) {
				futures.add(executor.submit(() -> {
					ready.countDown();
					go.await(10, TimeUnit.SECONDS);
					return task.call();
				}));
			}
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			go.countDown();
			List<Result> results = new ArrayList<>();
			for (Future<Result> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			go.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	/** CSV の1行。メールアドレスは、ユーザIDごとに決まる。 */
	private static String line(String name, String roleName) {
		return PREFIX + name + ",同時テスト,il-" + name + "@example.com," + roleName;
	}

	private Result importCsv(RequestPostProcessor csrf, String... lines) throws Exception {
		return importCsvAs(SOUMU, csrf, lines);
	}

	private Result importCsvAs(String email, RequestPostProcessor csrf, String... lines) throws Exception {
		String content = HEADER + "\r\n" + String.join("\r\n", lines) + "\r\n";
		return send(email, csrf, multipart("/api/imports/users")
				.file(new MockMultipartFile("file", "a.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8))));
	}

	private Result entry(RequestPostProcessor csrf, String userCode, String email, long roleId) throws Exception {
		return send(csrf, post("/api/users").contentType(MediaType.APPLICATION_JSON)
				.content("{\"userCode\":\"" + userCode + "\",\"name\":\"同時テスト\",\"email\":\"" + email
						+ "\",\"roleId\":" + roleId + "}"));
	}

	private Result entryRole(RequestPostProcessor csrf, String name) throws Exception {
		return send(csrf, post("/api/roles").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"" + name + "\",\"permissionCodes\":[\"EQUIPMENT_VIEW\"]}"));
	}

	private Result deleteRole(RequestPostProcessor csrf, long roleId) throws Exception {
		return send(csrf, delete("/api/roles/{id}", roleId));
	}

	/** 総務として送る。 */
	private Result send(RequestPostProcessor csrf, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
		return send(SOUMU, csrf, request);
	}

	private Result send(String email, RequestPostProcessor csrf, AbstractMockHttpServletRequestBuilder<?> request)
			throws Exception {
		LoginUser loginUser = new LoginUser(
				jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email), LocalDateTime.now());
		request.with(authentication(new UsernamePasswordAuthenticationToken(loginUser, null, List.of()))).with(csrf);
		var response = mockMvc.perform(request).andReturn().getResponse();
		return new Result(response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
	}

	private long insertRole(String name) {
		jdbc.update("INSERT INTO roles (name, is_default, created_at, updated_at) VALUES (?, FALSE, NOW(), NOW())", name);
		return jdbc.queryForObject("SELECT id FROM roles WHERE name = ? AND deleted_at IS NULL", Long.class, name);
	}

	private boolean deleted(long roleId) {
		return jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM roles WHERE id = ?", Boolean.class, roleId);
	}

	private int userCount() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id > ?", Integer.class, maxUserId);
	}

	/** 1秒待っても終わらないこと（行のロックを待っている）。 */
	private static void assertStillWaiting(Future<?> future) {
		assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	private static void stop(ExecutorService executor, CountDownLatch go) throws InterruptedException {
		go.countDown();
		executor.shutdownNow();
		executor.awaitTermination(10, TimeUnit.SECONDS);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}

package jp.co.highjunk.equipment.batch.reminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.support.SimpleTriggerContext;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jp.co.highjunk.equipment.common.calendar.ReminderCalendar;
import jp.co.highjunk.equipment.common.config.AppProperties;
import jp.co.highjunk.equipment.common.slack.FakeSlackSender;
import jp.co.highjunk.equipment.common.slack.SlackDirectMessage;
import jp.co.highjunk.equipment.common.slack.SlackSendResult;
import jp.co.highjunk.equipment.dao.criteria.ReminderLogCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderLogItemCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderRunCriteria;
import jp.co.highjunk.equipment.dao.entity.ReminderLog;
import jp.co.highjunk.equipment.dao.entity.ReminderLogItem;
import jp.co.highjunk.equipment.dao.entity.ReminderRun;
import jp.co.highjunk.equipment.testsupport.ReminderTestBase;

/**
 * Slack催促の定期実行のテスト（詳細設計 batch/reminder/reminder.md）。期待する結果は、詳細設計と、そのもとの設計書から決めた。
 * 時計は、テストごとに止める。Slack には送らない（偽物を見張って、だれにどんな文を送ったかを確かめる）。
 * 日付は 2031年（4月25日は金曜、5月25日は日曜）。祝日は、テストが入れたものだけ。
 */
@DisplayName("Slack催促の定期実行")
@ExtendWith(OutputCaptureExtension.class)
class ReminderJobTest extends ReminderTestBase {

	private static final String TITLE = "【備品管理】今月の備品の確認をお願いします";

	private static final String NOT_FOUND_REASON = "Slackのユーザーが見つかりません（メールアドレスがSlackと違う可能性があります）";

	private static final String FAILED_REASON = "Slackへの送信に失敗しました";

	@Autowired
	ReminderJob job;

	@Autowired
	ReminderCalendar reminderCalendar;

	@Autowired
	ReminderTargetCollector targetCollector;

	@Autowired
	ReminderMessageFactory messageFactory;

	@Autowired
	ReminderRecorder recorder;

	@MockitoSpyBean
	Clock clock;

	/** 止めた時計が返す時刻。送っている間に進めるときは、これを入れ直す */
	private Instant now;

	@MockitoSpyBean
	FakeSlackSender slackSender;

	@MockitoSpyBean
	ReminderRunCriteria reminderRunCriteria;

	@MockitoSpyBean
	ReminderLogCriteria reminderLogCriteria;

	@MockitoSpyBean
	ReminderLogItemCriteria reminderLogItemCriteria;

	// ---------- 送る日（1.4、1.5の1） ----------

	@Test
	@DisplayName("催促日（25日）より前の平日は、何もしない：DMを送らず、記録も作らない")
	void doesNothingBeforeReminderDate() {
		newUnconfirmedLoan("A001", newUser("sato"));

		runAt("2031-04-24T09:00");

		verifySendCount(0);
		assertThat(runs()).isEmpty();
	}

	@Test
	@DisplayName("催促日が過ぎていても、土曜・日曜・祝日は送らず、次の平日に送る（催促日に動けなかったとき）")
	void sendsOnNextBusinessDay() {
		newUnconfirmedLoan("A001", newUser("sato"));
		holiday("2031-04-28");

		runAt("2031-04-26T09:00"); // 土曜
		runAt("2031-04-27T09:00"); // 日曜
		runAt("2031-04-28T09:00"); // 祝日
		verifySendCount(0);
		assertThat(runs()).isEmpty();

		runAt("2031-04-29T09:00"); // 次の平日

		verifySendCount(1);
		assertThat(runs()).hasSize(1);
		assertThat(runs().get(0).get("target_month")).isEqualTo("2031-04");
	}

	@Test
	@DisplayName("送るのは月に1回だけ：同じ月の後の日には送らない。次の月は、25日が日曜なら23日（金）に送る")
	void sendsOncePerMonth() {
		newUnconfirmedLoan("A001", newUser("sato"));
		runAt("2031-04-25T09:00");

		runAt("2031-04-28T09:00");
		runAt("2031-05-22T09:00"); // 5月の催促日の前の日

		verifySendCount(1);
		assertThat(runs()).hasSize(1);

		runAt("2031-05-23T09:00");

		verifySendCount(2);
		assertThat(runs()).extracting(row -> row.get("target_month")).containsExactly("2031-04", "2031-05");
	}

	// ---------- 対象と宛先、DMの文面、記録（1.5、1.6、1.7） ----------

	@Test
	@DisplayName("催促日：借用者に、件数と一覧（管理番号の順）のDMを1通送り、実行・宛先・備品を成功で記録する。ログには件数を残し、メールアドレス・本文は出さない")
	void sendsMessageAndRecords(CapturedOutput output) {
		long userId = newUser("sato");
		long monitor = newEquipment("B002", newCategory("モニター"), "EIZO", "EV2430", "MANAGED", null);
		long pc = newEquipment("A001", newCategory("PC"), "Dell", "Latitude 5440", "MANAGED",
				LocalDate.of(2031, 3, 31));
		newLoan(monitor, userId);
		newLoan(pc, userId);

		runAt("2031-04-25T09:00");

		ArgumentCaptor<SlackDirectMessage> message = ArgumentCaptor.forClass(SlackDirectMessage.class);
		verify(slackSender).sendDirectMessage(eq("sato" + DOMAIN), message.capture());
		verifySendCount(1);
		assertThat(message.getValue().getTitle()).isEqualTo(TITLE);
		assertThat(message.getValue().getBody()).isEqualTo("""
				今月まだ確認していない備品が 2件 あります。
				手元にあることを確かめて、「自分の備品」で「確認した」を押してください。

				・RMND-A001 催促テストPC Dell Latitude 5440
				・RMND-B002 催促テストモニター EIZO EV2430

				自分の備品：
				http://localhost:8080/my-equipment

				手元に見当たらない場合は、総務に連絡してください。""");

		LocalDateTime now = LocalDateTime.parse("2031-04-25T09:00");
		assertThat(runs()).hasSize(1);
		assertRun(runs().get(0), "2031-04", now, now, 1, 0);
		assertThat(logs()).hasSize(1);
		assertLog(logs().get(0), userId, now, "SUCCESS", null);
		assertThat(logs().get(0).get("run_id")).isEqualTo(runs().get(0).get("id"));
		assertThat(itemIdsOfLog(logs().get(0).get("id"))).containsExactlyInAnyOrder(monitor, pc);

		List<String> batchLines = batchLines(output).toList();
		assertThat(batchLines)
				.anySatisfy(line -> assertThat(line).contains("INFO", "2031-04", "宛先：1人", "成功：1人", "失敗：0人"));
		assertThat(output.getAll()).doesNotContain(DOMAIN, "手元に見当たらない", "今月まだ確認していない備品");
	}

	@Test
	@DisplayName("開始した日時、宛先ごとの送った日時、終えた日時は、それぞれそのときの時刻を記録する（送るまでは開始の日時）")
	void recordsEachDateTime() {
		newUnconfirmedLoan("U1", newUser("aoki"));
		newUnconfirmedLoan("U2", newUser("baba"));
		List<Object> secondBeforeSending = new ArrayList<>();
		doAnswer(invocation -> {
			setTime("2031-04-25T09:01");
			return SlackSendResult.SENT;
		}).when(slackSender).sendDirectMessage(eq("aoki" + DOMAIN), any());
		doAnswer(invocation -> {
			secondBeforeSending.add(logs().get(1).get("sent_at"));
			setTime("2031-04-25T09:02");
			return SlackSendResult.SENT;
		}).when(slackSender).sendDirectMessage(eq("baba" + DOMAIN), any());

		runAt("2031-04-25T09:00");

		assertThat(secondBeforeSending).containsExactly(LocalDateTime.parse("2031-04-25T09:00"));
		assertThat(logs()).extracting(row -> row.get("sent_at")).containsExactly(
				LocalDateTime.parse("2031-04-25T09:01"), LocalDateTime.parse("2031-04-25T09:02"));
		assertRun(runs().get(0), "2031-04", LocalDateTime.parse("2031-04-25T09:00"),
				LocalDateTime.parse("2031-04-25T09:02"), 2, 0);
	}

	@Test
	@DisplayName("対象は、管理中・貸出中で、今月確認済みでない備品だけ：今月確認済み・不明・廃棄・返却済み・取り消した貸出・削除した備品・貸していない備品は入らない")
	void targetsOnlyUnconfirmedLentManaged() {
		long userId = newUser("sato");
		long empty = newUnconfirmedLoan("T1", userId); // 最終確認日が未記入：対象
		long lastMonth = newEquipment("T2", 1, null, null, "MANAGED", LocalDate.of(2031, 3, 31)); // 先月：対象
		newLoan(lastMonth, userId);
		newLoan(newEquipment("N1", 1, null, null, "MANAGED", LocalDate.of(2031, 4, 1)), userId); // 今月確認済み
		newLoan(newEquipment("N2", 1, null, null, "MISSING", null), userId);
		newLoan(newEquipment("N3", 1, null, null, "DISPOSED", null), userId);
		long returned = newUnconfirmedLoan("N4", userId);
		jdbc.update("UPDATE loans SET returned_on = '2031-04-01' WHERE equipment_id = ?", returned);
		long canceled = newUnconfirmedLoan("N5", userId);
		jdbc.update("UPDATE loans SET deleted_at = '2031-04-01 00:00:00' WHERE equipment_id = ?", canceled);
		long deleted = newUnconfirmedLoan("N6", userId);
		jdbc.update("UPDATE equipment SET deleted_at = '2031-04-01 00:00:00' WHERE id = ?", deleted);
		newEquipment("N7", 1, null, null, "MANAGED", null); // 保管中（貸していない）

		runAt("2031-04-25T09:00");

		assertThat(bodies()).hasSize(1);
		assertThat(bodies().get(0)).startsWith("今月まだ確認していない備品が 2件 あります。")
				.contains("・RMND-T1 PC\n・RMND-T2 PC\n").doesNotContain("RMND-N");
		assertThat(itemIdsOfLog(logs().get(0).get("id"))).containsExactlyInAnyOrder(empty, lastMonth);
	}

	@Test
	@DisplayName("1人に1通にまとめ、ユーザの内部IDの順に送る。メーカー・モデルが未記入なら書かず、「&」「<」「>」は置き換える")
	void oneMessagePerBorrower() {
		long first = newUser("aoki");
		long second = newUser("baba");
		newUnconfirmedLoan("C2", second);
		long special = newEquipment("C1", newCategory("<&>"), "A&B <Co>", null, "MANAGED", null);
		newLoan(special, first);
		long modelOnly = newEquipment("C0", 1, null, "X>1", "MANAGED", null);
		newLoan(modelOnly, first);

		runAt("2031-04-25T09:00");

		ArgumentCaptor<String> email = ArgumentCaptor.forClass(String.class);
		ArgumentCaptor<SlackDirectMessage> message = ArgumentCaptor.forClass(SlackDirectMessage.class);
		verify(slackSender, times(2)).sendDirectMessage(email.capture(), message.capture());
		assertThat(email.getAllValues()).containsExactly("aoki" + DOMAIN, "baba" + DOMAIN);
		assertThat(message.getAllValues().get(0).getBody()).contains(
				"備品が 2件 あります。",
				"\n\n・RMND-C0 PC X&gt;1\n・RMND-C1 催促テスト&lt;&amp;&gt; A&amp;B &lt;Co&gt;\n\n");
		assertThat(message.getAllValues().get(1).getBody()).contains("備品が 1件 あります。", "\n\n・RMND-C2 PC\n\n");
		assertThat(logs()).extracting(row -> row.get("user_id")).containsExactly(first, second);
	}

	@Test
	@DisplayName("削除されているユーザは宛先から外し、ユーザの内部IDを WARN に残す。記録にも入れない")
	void excludesDeletedUser(CapturedOutput output) {
		long deletedUser = newUser("gone");
		newUnconfirmedLoan("D1", deletedUser);
		jdbc.update("UPDATE users SET deleted_at = '2031-04-01 00:00:00' WHERE id = ?", deletedUser);
		long userId = newUser("sato");
		newUnconfirmedLoan("D2", userId);

		runAt("2031-04-25T09:00");

		verifySendCount(1);
		verify(slackSender).sendDirectMessage(eq("sato" + DOMAIN), any());
		assertThat(logs()).extracting(row -> row.get("user_id")).containsExactly(userId);
		assertThat(batchLines(output))
				.anySatisfy(line -> assertThat(line).contains("WARN").endsWith("ユーザの内部ID：" + deletedUser));
	}

	@Test
	@DisplayName("対象が0件の月は、0人の実行だけを記録して送らない。そのあとで未確認の備品が出ても、その月は送らない")
	void recordsZeroTargets(CapturedOutput output) {
		runAt("2031-04-25T09:00");

		LocalDateTime now = LocalDateTime.parse("2031-04-25T09:00");
		assertThat(runs()).hasSize(1);
		assertRun(runs().get(0), "2031-04", now, now, 0, 0);
		assertThat(logs()).isEmpty();
		assertThat(batchLines(output))
				.anySatisfy(line -> assertThat(line).contains("INFO", "2031-04", "宛先：0人", "成功：0人", "失敗：0人"));

		newUnconfirmedLoan("E1", newUser("sato"));
		runAt("2031-04-28T09:00");

		verifySendCount(0);
		assertThat(runs()).hasSize(1);
	}

	@Test
	@DisplayName("送る前に、全員分を「失敗」で記録してある。DMは、まとまり（トランザクション）の外で送る")
	void recordsBeforeSendingOutsideTransaction() {
		newUnconfirmedLoan("F1", newUser("aoki"));
		newUnconfirmedLoan("F2", newUser("baba"));
		List<Object> seen = new ArrayList<>();
		doAnswer(invocation -> {
			if (seen.isEmpty()) {
				seen.add(TransactionSynchronizationManager.isActualTransactionActive());
				seen.addAll(logs().stream().map(row -> row.get("result") + ":" + row.get("failure_reason")).toList());
				seen.add(runs().get(0).get("failure_count"));
				seen.add(String.valueOf(runs().get(0).get("finished_at")));
			}
			return SlackSendResult.SENT;
		}).when(slackSender).sendDirectMessage(anyString(), any());

		runAt("2031-04-25T09:00");

		assertThat(seen).containsExactly(false, "FAILURE:" + FAILED_REASON, "FAILURE:" + FAILED_REASON, 2, "null");
	}

	@Test
	@DisplayName("DMのリンクは、app.base-url の終わりの「/」を除いて /my-equipment を付ける")
	void trimsTrailingSlashOfBaseUrl() {
		AppProperties properties = mock(AppProperties.class);
		when(properties.baseUrl()).thenReturn("https://equipment.example.com//");

		String body = new ReminderMessageFactory(properties)
				.create(new ReminderTarget(1, "sato" + DOMAIN, List.of(new ReminderItem(1, "A001", "PC", null, null))))
				.getBody();

		assertThat(body).contains("\n自分の備品：\nhttps://equipment.example.com/my-equipment\n");
	}

	// ---------- 送った結果（1.5の6の表） ----------

	@Test
	@DisplayName("送った結果ごとに、結果・失敗の理由・件数を記録する。1人でも送れていれば、次の平日に送り直さない")
	void recordsEachResult() {
		long ok = newUser("aoki");
		long unknown = newUser("baba");
		long failed = newUser("chiba");
		newUnconfirmedLoan("G1", ok);
		newUnconfirmedLoan("G2", unknown);
		newUnconfirmedLoan("G3", failed);
		doReturn(SlackSendResult.USER_NOT_FOUND).when(slackSender).sendDirectMessage(eq("baba" + DOMAIN), any());
		doReturn(SlackSendResult.FAILED).when(slackSender).sendDirectMessage(eq("chiba" + DOMAIN), any());

		runAt("2031-04-25T09:00");

		LocalDateTime now = LocalDateTime.parse("2031-04-25T09:00");
		assertLog(logs().get(0), ok, now, "SUCCESS", null);
		assertLog(logs().get(1), unknown, now, "FAILURE", NOT_FOUND_REASON);
		assertLog(logs().get(2), failed, now, "FAILURE", FAILED_REASON);
		assertRun(runs().get(0), "2031-04", now, now, 1, 2);

		runAt("2031-04-28T09:00");

		verifySendCount(3);
		assertThat(logs()).hasSize(3);
	}

	// ---------- 送り直し（1.5の2、R-6） ----------

	@Test
	@DisplayName("1人にも送れなかったときは、同じ日と土日には送らず、次の平日に送り直す。1人でも送れるまで毎平日。実行の行は書き換え、宛先の記録は回ごとに足す")
	void retriesUntilSomeoneReceives(CapturedOutput output) {
		long userId = newUser("sato");
		long equipmentId = newUnconfirmedLoan("H1", userId);
		doReturn(SlackSendResult.FAILED).when(slackSender).sendDirectMessage(anyString(), any());

		runAt("2031-04-25T09:00");
		Object runId = runs().get(0).get("id");
		runAt("2031-04-25T15:00"); // 同じ日のあとの時刻
		runAt("2031-04-26T09:00"); // 土曜
		verifySendCount(1);

		List<Object> finishedAtWhileRetrying = new ArrayList<>();
		doAnswer(invocation -> {
			finishedAtWhileRetrying.add(runs().get(0).get("finished_at"));
			return SlackSendResult.FAILED;
		}).when(slackSender).sendDirectMessage(anyString(), any());
		runAt("2031-04-28T09:00");
		verifySendCount(2);
		assertThat(finishedAtWhileRetrying).containsExactly((Object) null); // 前の回の終えた日時は、空に戻る

		doReturn(SlackSendResult.SENT).when(slackSender).sendDirectMessage(anyString(), any());
		runAt("2031-04-29T09:00");
		runAt("2031-04-30T09:00"); // 送れたので、もう送らない

		verifySendCount(3);
		LocalDateTime sentAt = LocalDateTime.parse("2031-04-29T09:00");
		assertThat(runs()).hasSize(1);
		assertThat(runs().get(0).get("id")).isEqualTo(runId);
		assertRun(runs().get(0), "2031-04", sentAt, sentAt, 1, 0);
		assertThat(logs()).extracting(row -> row.get("result")).containsExactly("FAILURE", "FAILURE", "SUCCESS");
		assertThat(logs()).extracting(row -> row.get("run_id")).containsOnly(runId);
		assertThat(logs()).allSatisfy(row -> assertThat(itemIdsOfLog(row.get("id"))).containsExactly(equipmentId));
		assertThat(batchLines(output).filter(line -> line.contains("送り直し")))
				.hasSize(2).allSatisfy(line -> assertThat(line).contains("INFO", "2031-04", "宛先の人数：1"));
	}

	@Test
	@DisplayName("送り直しは同じ月の中だけ：月が変わったら、次の月の催促日まで送らない")
	void doesNotRetryInNextMonth() {
		newUnconfirmedLoan("I1", newUser("sato"));
		doReturn(SlackSendResult.FAILED).when(slackSender).sendDirectMessage(anyString(), any());
		runAt("2031-04-25T09:00");

		runAt("2031-05-01T09:00");

		verifySendCount(1);
		assertThat(runs()).hasSize(1);
		assertThat(logs()).hasSize(1);
	}

	@Test
	@DisplayName("送り直しの日に対象が0件なら、実行の行を0人に書き換えて終える。前の回の失敗の記録は残る")
	void retryWithNoTargets() {
		long equipmentId = newUnconfirmedLoan("J1", newUser("sato"));
		doReturn(SlackSendResult.FAILED).when(slackSender).sendDirectMessage(anyString(), any());
		runAt("2031-04-25T09:00");
		jdbc.update("UPDATE equipment SET last_confirmed_on = '2031-04-27' WHERE id = ?", equipmentId);

		runAt("2031-04-28T09:00");
		runAt("2031-04-29T09:00");

		verifySendCount(1);
		LocalDateTime now = LocalDateTime.parse("2031-04-28T09:00");
		assertRun(runs().get(0), "2031-04", now, now, 0, 0);
		assertThat(logs()).hasSize(1);
		assertThat(logs().get(0).get("result")).isEqualTo("FAILURE");
	}

	// ---------- 途中で失敗したとき（1.5の4・6・7、1.8） ----------

	@Test
	@DisplayName("記録を作る途中で失敗したら、何も残さず、DMを送らない（例外はそのまま投げる）。次の平日にもう一度試みる")
	void rollsBackWhenStartFails() {
		newUnconfirmedLoan("K1", newUser("sato"));
		doThrow(new IllegalStateException("テストの失敗")).when(reminderLogItemCriteria).insert(any(ReminderLogItem.class));

		assertThatThrownBy(() -> runAt("2031-04-25T09:00")).isInstanceOf(IllegalStateException.class);

		verifySendCount(0);
		assertThat(runs()).isEmpty();
		assertThat(logs()).isEmpty();

		doCallRealMethod().when(reminderLogItemCriteria).insert(any(ReminderLogItem.class));
		runAt("2031-04-28T09:00");

		verifySendCount(1);
		assertThat(runs().get(0).get("success_count")).isEqualTo(1);
	}

	@Test
	@DisplayName("ほかのサーバーが先に始めていた（対象の月の重複禁止に当たった）：何も送らずに終わり、先の記録は変えない")
	void stopsWhenAnotherServerStartedFirst() {
		newUnconfirmedLoan("L1", newUser("sato"));
		insertRun("2031-04", "2031-04-25T09:00", 0, 1);
		Map<String, Object> before = runs().get(0);
		doReturn(null).when(reminderRunCriteria).findByTargetMonth("2031-04"); // 読んだときには、まだなかった

		runAt("2031-04-25T09:00");

		verifySendCount(0);
		assertThat(runs()).containsExactly(before);
		assertThat(logs()).isEmpty();
	}

	@Test
	@DisplayName("送り直しを、ほかのサーバーが先に始めていた：何も送らずに終わり、先の記録は変えない")
	void stopsWhenAnotherServerRetriedFirst() {
		newUnconfirmedLoan("M1", newUser("sato"));
		insertRun("2031-04", "2031-04-28T08:59", 0, 1); // ほかのサーバーが、今日もう始めた
		Map<String, Object> before = runs().get(0);
		ReminderRun stale = new ReminderRun();
		stale.setId((Long) before.get("id"));
		stale.setTargetMonth("2031-04");
		stale.setStartedAt(LocalDateTime.parse("2031-04-25T09:00"));
		stale.setSuccessCount(0);
		stale.setFailureCount(1);
		doReturn(stale).when(reminderRunCriteria).findByTargetMonth("2031-04");

		runAt("2031-04-28T09:00");

		verifySendCount(0);
		assertThat(runs()).containsExactly(before);
		assertThat(logs()).isEmpty();
	}

	@Test
	@DisplayName("結果を書けず、成功の記録が1件もなければ、そこで送るのをやめる。全員「失敗」のまま、終えた日時は空。次の平日に送り直す")
	void stopsWhenResultCannotBeWrittenBeforeAnySuccess(CapturedOutput output) {
		long first = newUser("aoki");
		newUnconfirmedLoan("P1", first);
		newUnconfirmedLoan("P2", newUser("baba"));
		doThrow(new IllegalStateException("テストの失敗")).when(reminderLogCriteria).update(any(ReminderLog.class));

		runAt("2031-04-25T09:00");

		verifySendCount(1);
		assertThat(logs()).extracting(row -> row.get("result")).containsExactly("FAILURE", "FAILURE");
		assertRun(runs().get(0), "2031-04", LocalDateTime.parse("2031-04-25T09:00"), null, 0, 2);
		assertThat(batchLines(output))
				.anySatisfy(line -> assertThat(line).contains("ERROR", "2031-04", "ユーザの内部ID：" + first));

		doCallRealMethod().when(reminderLogCriteria).update(any(ReminderLog.class));
		runAt("2031-04-28T09:00");

		verifySendCount(3);
		assertThat(runs().get(0).get("success_count")).isEqualTo(2);
	}

	@Test
	@DisplayName("結果を書けなくても、成功を記録できていれば、次の人へ進む。書けなかった人は「失敗」のまま。件数は記録と合う。その月は送り直さない")
	void continuesWhenResultCannotBeWrittenAfterSuccess() {
		newUnconfirmedLoan("Q1", newUser("aoki"));
		newUnconfirmedLoan("Q2", newUser("baba"));
		newUnconfirmedLoan("Q3", newUser("chiba"));
		doCallRealMethod().doThrow(new IllegalStateException("テストの失敗")).doCallRealMethod()
				.when(reminderLogCriteria).update(any(ReminderLog.class));

		runAt("2031-04-25T09:00");

		verifySendCount(3);
		LocalDateTime now = LocalDateTime.parse("2031-04-25T09:00");
		assertThat(logs()).extracting(row -> row.get("result")).containsExactly("SUCCESS", "FAILURE", "SUCCESS");
		assertThat(logs().get(1).get("failure_reason")).isEqualTo(FAILED_REASON);
		assertRun(runs().get(0), "2031-04", now, now, 2, 1);

		runAt("2031-04-28T09:00");

		verifySendCount(3);
	}

	@Test
	@DisplayName("宛先の結果と実行の件数は、まとめて書く：件数を書けなければ、宛先の結果も「失敗」のまま残り、送るのをやめる")
	void writesResultAndCountsTogether() {
		newUnconfirmedLoan("V1", newUser("aoki"));
		newUnconfirmedLoan("V2", newUser("baba"));
		doThrow(new IllegalStateException("テストの失敗")).when(reminderRunCriteria).update(any(ReminderRun.class));
		doAnswer(invocation -> {
			setTime("2031-04-25T09:01");
			return SlackSendResult.SENT;
		}).when(slackSender).sendDirectMessage(anyString(), any());

		runAt("2031-04-25T09:00");

		verifySendCount(1);
		LocalDateTime startedAt = LocalDateTime.parse("2031-04-25T09:00");
		assertThat(logs()).extracting(row -> row.get("result")).containsExactly("FAILURE", "FAILURE");
		assertThat(logs()).extracting(row -> row.get("sent_at")).containsExactly(startedAt, startedAt);
		assertRun(runs().get(0), "2031-04", startedAt, null, 0, 2);
	}

	@Test
	@DisplayName("送れなかった結果を記録できていても、成功の記録がなければ、次に書けなかった所で送るのをやめる")
	void stopsWhenOnlyFailuresWereRecorded() {
		newUnconfirmedLoan("W1", newUser("aoki"));
		newUnconfirmedLoan("W2", newUser("baba"));
		newUnconfirmedLoan("W3", newUser("chiba"));
		doReturn(SlackSendResult.FAILED).when(slackSender).sendDirectMessage(eq("aoki" + DOMAIN), any());
		doCallRealMethod().doThrow(new IllegalStateException("テストの失敗")).when(reminderLogCriteria)
				.update(any(ReminderLog.class));

		runAt("2031-04-25T09:00");

		verifySendCount(2);
		verify(slackSender, never()).sendDirectMessage(eq("chiba" + DOMAIN), any());
		assertRun(runs().get(0), "2031-04", LocalDateTime.parse("2031-04-25T09:00"), null, 0, 3);
	}

	@Test
	@DisplayName("送る間の待ちで割り込まれたら、割り込みの印を戻して、そこでやめる。残りの人は「失敗」のまま、終えた日時は空")
	void stopsWhenInterrupted(CapturedOutput output) {
		newUnconfirmedLoan("R1", newUser("aoki"));
		newUnconfirmedLoan("R2", newUser("baba"));
		doAnswer(invocation -> {
			Thread.currentThread().interrupt();
			return SlackSendResult.SENT;
		}).when(slackSender).sendDirectMessage(anyString(), any());

		boolean interrupted;
		try {
			runAt("2031-04-25T09:00");
		} finally {
			interrupted = Thread.interrupted(); // 印を消して、後始末と次のテストに残さない
		}

		assertThat(interrupted).isTrue();
		verifySendCount(1);
		assertThat(logs()).extracting(row -> row.get("result")).containsExactly("SUCCESS", "FAILURE");
		assertRun(runs().get(0), "2031-04", LocalDateTime.parse("2031-04-25T09:00"), null, 1, 1);
		assertThat(batchLines(output))
				.anySatisfy(line -> assertThat(line).contains("WARN", "2031-04"));
	}

	// ---------- 送る間隔と、動かすかの切り替え（1.5の7、2.1、R-8） ----------

	@Test
	@DisplayName("次の人に送るまで、設定した間隔をあける")
	void waitsBetweenMessages() {
		newUnconfirmedLoan("S1", newUser("aoki"));
		newUnconfirmedLoan("S2", newUser("baba"));
		List<Long> times = new ArrayList<>();
		doAnswer(invocation -> {
			times.add(System.nanoTime());
			return SlackSendResult.SENT;
		}).when(slackSender).sendDirectMessage(anyString(), any());
		stopClockAt("2031-04-25T09:00");

		new ReminderJob(reminderCalendar, targetCollector, messageFactory, recorder, slackSender, clock,
				Duration.ofMillis(500)).run();

		assertThat(times).hasSize(2);
		assertThat(Duration.ofNanos(times.get(1) - times.get(0))).isGreaterThanOrEqualTo(Duration.ofMillis(500));
	}

	@Test
	@DisplayName("app.reminder-job.enabled が false なら定期実行を登録しない。指定がないか true なら、app.reminder-cron の時刻で登録する")
	void schedulingSwitch() {
		ApplicationContextRunner runner = new ApplicationContextRunner()
				.withUserConfiguration(ReminderSchedulingConfig.class)
				.withBean(ReminderJob.class, () -> new ReminderJob(null, null, null, null, null, null, Duration.ZERO))
				.withPropertyValues("app.reminder-cron=0 30 10 * * *", "app.time-zone=Asia/Tokyo");

		runner.withPropertyValues("app.reminder-job.enabled=false")
				.run(context -> assertThat(cronExpressions(context.getBeansOfType(ScheduledTaskHolder.class))).isEmpty());
		runner.run(context -> assertThat(cronExpressions(context.getBeansOfType(ScheduledTaskHolder.class)))
				.containsExactly("0 30 10 * * *"));
		runner.withPropertyValues("app.reminder-job.enabled=true")
				.run(context -> assertThat(cronExpressions(context.getBeansOfType(ScheduledTaskHolder.class)))
						.containsExactly("0 30 10 * * *"));
	}

	@Test
	@DisplayName("最後の人のあとは待たない")
	void doesNotWaitAfterLast() {
		newUnconfirmedLoan("X1", newUser("aoki"));
		stopClockAt("2031-04-25T09:00");
		ReminderJob slowJob = new ReminderJob(reminderCalendar, targetCollector, messageFactory, recorder, slackSender,
				clock, Duration.ofHours(1));

		assertTimeoutPreemptively(Duration.ofSeconds(20), slowJob::run);

		verifySendCount(1);
		assertThat(runs().get(0).get("finished_at")).isNotNull();
	}

	@Test
	@DisplayName("定期実行の時刻は、設定 app.time-zone の時間帯で数える")
	void schedulesInConfiguredTimeZone() {
		new ApplicationContextRunner().withUserConfiguration(ReminderSchedulingConfig.class)
				.withBean(ReminderJob.class, () -> new ReminderJob(null, null, null, null, null, null, Duration.ZERO))
				.withPropertyValues("app.reminder-cron=0 30 10 * * *", "app.time-zone=America/New_York")
				.run(context -> {
					CronTask task = (CronTask) context.getBeansOfType(ScheduledTaskHolder.class).values().iterator()
							.next().getScheduledTasks().iterator().next().getTask();
					Clock utc = Clock.fixed(Instant.parse("2031-04-01T00:00:00Z"), ZoneOffset.UTC);
					assertThat(task.getTrigger().nextExecution(new SimpleTriggerContext(utc)))
							.isEqualTo(Instant.parse("2031-04-01T14:30:00Z"));
				});
	}

	@Test
	@DisplayName("本番の設定の値：毎朝9:00（日本時間）に動き、送る間隔は1.5秒")
	void productionSettings() throws Exception {
		var settings = new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yml")).get(0);

		assertThat(settings.getProperty("app.reminder-cron")).isEqualTo("0 0 9 * * *");
		assertThat(settings.getProperty("app.time-zone")).isEqualTo("Asia/Tokyo");
		assertThat(settings.getProperty("app.reminder-job.send-interval")).isEqualTo("1500ms");
	}

	// ---------- 道具 ----------

	private static List<String> cronExpressions(Map<String, ScheduledTaskHolder> holders) {
		return holders.values().stream().flatMap(holder -> holder.getScheduledTasks().stream())
				.map(ScheduledTask::getTask).map(task -> ((CronTask) task).getExpression()).toList();
	}

	private void stopClockAt(String dateTime) {
		setTime(dateTime);
		doAnswer(invocation -> now).when(clock).instant();
	}

	private void setTime(String dateTime) {
		now = LocalDateTime.parse(dateTime).atZone(ZoneId.of("Asia/Tokyo")).toInstant();
	}

	/** 時計をその日時に止めて、定期実行を1回動かす */
	private void runAt(String dateTime) {
		stopClockAt(dateTime);
		job.run();
	}

	private void verifySendCount(int count) {
		verify(slackSender, count == 0 ? never() : times(count)).sendDirectMessage(anyString(), any());
	}

	private List<String> bodies() {
		ArgumentCaptor<SlackDirectMessage> message = ArgumentCaptor.forClass(SlackDirectMessage.class);
		verify(slackSender, atLeast(0)).sendDirectMessage(anyString(), message.capture());
		return message.getAllValues().stream().map(SlackDirectMessage::getBody).toList();
	}

	/** 定期実行（batch.reminder）のクラスが出したログの行。長いクラス名は、ログではパッケージ名が短くなるので、クラス名で見分ける */
	private static Stream<String> batchLines(CapturedOutput output) {
		return output.getAll().lines().filter(line -> line.matches(".*\\.Reminder\\w+ +- .*"));
	}

	private void holiday(String date) {
		jdbc.update("INSERT INTO holidays (holiday_on, name) VALUES (?, ?)", date, "テストの祝日");
	}

	private void insertRun(String month, String startedAt, int success, int failure) {
		jdbc.update("INSERT INTO reminder_runs (target_month, started_at, success_count, failure_count)"
				+ " VALUES (?, ?, ?, ?)", month, LocalDateTime.parse(startedAt), success, failure);
	}

	private static void assertRun(Map<String, Object> run, String month, LocalDateTime startedAt,
			LocalDateTime finishedAt, int success, int failure) {
		assertThat(Arrays.asList(run.get("target_month"), run.get("started_at"), run.get("finished_at"),
				run.get("success_count"), run.get("failure_count")))
				.containsExactly(month, startedAt, finishedAt, success, failure);
	}

	private static void assertLog(Map<String, Object> log, long userId, LocalDateTime sentAt, String result,
			String reason) {
		assertThat(Arrays.asList(log.get("user_id"), log.get("sent_at"), log.get("result"), log.get("failure_reason")))
				.containsExactly(userId, sentAt, result, reason);
	}
}

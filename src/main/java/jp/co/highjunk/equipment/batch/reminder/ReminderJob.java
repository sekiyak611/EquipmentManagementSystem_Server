package jp.co.highjunk.equipment.batch.reminder;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jp.co.highjunk.equipment.common.calendar.ReminderCalendar;
import jp.co.highjunk.equipment.common.slack.SlackSendResult;
import jp.co.highjunk.equipment.common.slack.SlackSender;
import jp.co.highjunk.equipment.dao.entity.ReminderRun;
import lombok.extern.slf4j.Slf4j;

/**
 * Slack催促の定期実行（詳細設計 batch/reminder/reminder.md 1.4・1.5。機能一覧 7章）。
 * 毎朝動き、催促を送ってよい日で、その月の催促をまだ送っていないときだけ送る。
 * {@code @Transactional} は付けない（トランザクションは {@link ReminderRecorder} だけ。Slack の呼び出しを含めないため）。
 */
@Slf4j
@Component
public class ReminderJob {

	private final ReminderCalendar reminderCalendar;

	private final ReminderTargetCollector targetCollector;

	private final ReminderMessageFactory messageFactory;

	private final ReminderRecorder recorder;

	private final SlackSender slackSender;

	private final Clock clock;

	/** 次の人に送るまで待つ時間（API設計 6章）。 */
	private final Duration sendInterval;

	public ReminderJob(ReminderCalendar reminderCalendar, ReminderTargetCollector targetCollector,
			ReminderMessageFactory messageFactory, ReminderRecorder recorder, SlackSender slackSender, Clock clock,
			@Value("${app.reminder-job.send-interval}") Duration sendInterval) {
		this.reminderCalendar = reminderCalendar;
		this.targetCollector = targetCollector;
		this.messageFactory = messageFactory;
		this.recorder = recorder;
		this.slackSender = slackSender;
		this.clock = clock;
		this.sendInterval = sendInterval;
	}

	@Scheduled(cron = "${app.reminder-cron}", zone = "${app.time-zone}")
	public void run() {
		LocalDate today = LocalDate.now(clock);
		if (!reminderCalendar.isReminderDue(today)) {
			return;
		}
		String targetMonth = YearMonth.from(today).toString();
		ReminderRun previous = recorder.findByMonth(targetMonth);
		if (previous != null && !isRetryTarget(previous, today)) {
			return;
		}

		List<ReminderTarget> targets = targetCollector.collect();
		Optional<ReminderRunRecord> record;
		try {
			record = recorder.start(targetMonth, previous == null ? null : previous.getId(), targets);
		} catch (DuplicateKeyException e) {
			// ほかのサーバーが先に始めている
			return;
		}
		if (record.isEmpty()) {
			return;
		}
		if (previous != null) {
			log.info("催促の送り直しを始めます。対象の月：{}、宛先の人数：{}", targetMonth, targets.size());
		}
		if (targets.isEmpty()) {
			logFinished(targetMonth, 0, 0, 0);
			return;
		}
		send(targetMonth, targets, record.get());
	}

	/** 送り直す対象か（成功が0人・宛先がいた・今日より前に始めた）。 */
	private boolean isRetryTarget(ReminderRun run, LocalDate today) {
		return run.getSuccessCount() == 0 && run.getFailureCount() > 0
				&& run.getStartedAt().toLocalDate().isBefore(today);
	}

	private void send(String targetMonth, List<ReminderTarget> targets, ReminderRunRecord record) {
		boolean successRecorded = false;
		for (int i = 0; i < targets.size(); i++) {
			if (i > 0 && !waitInterval(targetMonth)) {
				return;
			}
			ReminderTarget target = targets.get(i);
			SlackSendResult result = slackSender.sendDirectMessage(target.getEmail(), messageFactory.create(target));
			try {
				recorder.recordResult(record.getRunId(), record.logIdOf(target.getUserId()), result);
				successRecorded |= result == SlackSendResult.SENT;
			} catch (RuntimeException e) {
				log.error("催促の結果を書けませんでした。対象の月：{}、ユーザの内部ID：{}", targetMonth, target.getUserId(), e);
				// 成功の記録がないまま続けると、次の平日の送り直しで、同じDMが何度も届く
				if (!successRecorded) {
					return;
				}
			}
		}
		ReminderRun run = recorder.finish(record.getRunId());
		logFinished(targetMonth, targets.size(), run.getSuccessCount(), run.getFailureCount());
	}

	/** 次の人に送るまで待つ。割り込まれたら、割り込みの印を戻して false を返す。 */
	private boolean waitInterval(String targetMonth) {
		try {
			Thread.sleep(sendInterval);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			log.warn("催促の処理を、途中でやめました。対象の月：{}", targetMonth);
			return false;
		}
	}

	private void logFinished(String targetMonth, int targetCount, int successCount, int failureCount) {
		log.info("催促を送り終えました。対象の月：{}、宛先：{}人、成功：{}人、失敗：{}人", targetMonth, targetCount, successCount,
				failureCount);
	}
}

package jp.co.highjunk.equipment.batch.reminder;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import jp.co.highjunk.equipment.common.constant.ReminderResult;
import jp.co.highjunk.equipment.common.slack.SlackSendResult;
import jp.co.highjunk.equipment.dao.criteria.EquipmentCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderLogCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderLogItemCriteria;
import jp.co.highjunk.equipment.dao.criteria.ReminderRunCriteria;
import jp.co.highjunk.equipment.dao.entity.ReminderLog;
import jp.co.highjunk.equipment.dao.entity.ReminderLogItem;
import jp.co.highjunk.equipment.dao.entity.ReminderRun;
import lombok.RequiredArgsConstructor;

/**
 * 催促の記録（催促履歴）を読み書きする（詳細設計 batch/reminder/reminder.md 1.5・1.9。機能一覧 7章の6）。
 * トランザクションはこのクラスだけ（Slack の呼び出しを含めないため。CLAUDE.md 5章）。
 */
@Component
@RequiredArgsConstructor
public class ReminderRecorder {

	/** 失敗の理由（画面設計 15章。メッセージ一覧 M-093）。 */
	private static final String REASON_USER_NOT_FOUND = "Slackのユーザーが見つかりません（メールアドレスがSlackと違う可能性があります）";

	/** 失敗の理由（画面設計 15章。メッセージ一覧 M-094）。まだ送っていない宛先にも、この文を入れておく。 */
	private static final String REASON_FAILED = "Slackへの送信に失敗しました";

	private final EquipmentCriteria equipmentCriteria;

	private final ReminderRunCriteria reminderRunCriteria;

	private final ReminderLogCriteria reminderLogCriteria;

	private final ReminderLogItemCriteria reminderLogItemCriteria;

	private final Clock clock;

	/** 対象の月（yyyy-MM）の実行。なければ null。 */
	public ReminderRun findByMonth(String targetMonth) {
		return reminderRunCriteria.findByTargetMonth(targetMonth);
	}

	/**
	 * 実行・宛先・備品を記録する。宛先は、すべて「失敗」で入れる。宛先がなければ、0人の実行だけを記録する。
	 *
	 * @param previousRunId 送り直すときは、今月の reminder_runs の ID（その行を書き換える）。初めてなら null
	 * @return 作った記録の ID。送り直しの条件に合わない（ほかのサーバーが先に始めた）ときは空
	 * @throws org.springframework.dao.DuplicateKeyException 同じ月の実行を、ほかのサーバーが先に足したとき
	 */
	@Transactional
	public Optional<ReminderRunRecord> start(String targetMonth, Long previousRunId, List<ReminderTarget> targets) {
		// このトランザクションの最初の読み。対象の備品を内部IDの順に押さえてから書く（common.md 3.23）
		List<Long> equipmentIds = targets.stream().flatMap(target -> target.getItems().stream())
				.map(ReminderItem::getEquipmentId).sorted().toList();
		if (!equipmentIds.isEmpty()) {
			equipmentCriteria.listByIdsForUpdate(equipmentIds);
		}

		LocalDateTime now = LocalDateTime.now(clock);
		ReminderRun run = new ReminderRun();
		run.setId(previousRunId);
		run.setTargetMonth(targetMonth);
		run.setStartedAt(now);
		run.setFinishedAt(targets.isEmpty() ? now : null);
		run.setSuccessCount(0);
		run.setFailureCount(targets.size());
		if (previousRunId == null) {
			reminderRunCriteria.insert(run);
		} else if (reminderRunCriteria.updateForRetry(run, now.toLocalDate().atStartOfDay()) == 0) {
			return Optional.empty();
		}

		Map<Long, Long> logIdByUserId = new HashMap<>();
		for (ReminderTarget target : targets) {
			ReminderLog row = new ReminderLog();
			row.setRunId(run.getId());
			row.setUserId(target.getUserId());
			row.setSentAt(now);
			row.setResult(ReminderResult.FAILURE.name());
			row.setFailureReason(REASON_FAILED);
			reminderLogCriteria.insert(row);
			for (ReminderItem item : target.getItems()) {
				ReminderLogItem itemRow = new ReminderLogItem();
				itemRow.setLogId(row.getId());
				itemRow.setEquipmentId(item.getEquipmentId());
				reminderLogItemCriteria.insert(itemRow);
			}
			logIdByUserId.put(target.getUserId(), row.getId());
		}
		return Optional.of(new ReminderRunRecord(run.getId(), logIdByUserId));
	}

	/**
	 * 1人に送った結果を書く。成功のときは、実行の成功・失敗の件数も直す。件数は、毎回データベースから読む。
	 */
	@Transactional
	public void recordResult(long runId, long logId, SlackSendResult result) {
		ReminderLog row = reminderLogCriteria.findById(logId);
		row.setSentAt(LocalDateTime.now(clock));
		boolean sent = result == SlackSendResult.SENT;
		row.setResult((sent ? ReminderResult.SUCCESS : ReminderResult.FAILURE).name());
		row.setFailureReason(failureReason(result));
		reminderLogCriteria.update(row);
		if (sent) {
			ReminderRun run = reminderRunCriteria.findById(runId);
			run.setSuccessCount(run.getSuccessCount() + 1);
			run.setFailureCount(run.getFailureCount() - 1);
			reminderRunCriteria.update(run);
		}
	}

	/** 終えた日時を書く。書いたあとの実行を返す。 */
	@Transactional
	public ReminderRun finish(long runId) {
		ReminderRun run = reminderRunCriteria.findById(runId);
		run.setFinishedAt(LocalDateTime.now(clock));
		reminderRunCriteria.update(run);
		return run;
	}

	private static String failureReason(SlackSendResult result) {
		return switch (result) {
			case SENT -> null;
			case USER_NOT_FOUND -> REASON_USER_NOT_FOUND;
			case FAILED -> REASON_FAILED;
		};
	}
}

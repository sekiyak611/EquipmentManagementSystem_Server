package jp.co.highjunk.equipment.batch.reminder;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 定期実行を動かすかの切り替え（詳細設計 batch/reminder/reminder.md 2.1）。
 * app.reminder-job.enabled が false（自動テスト）なら、時刻が来ても勝手に動かない。
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.reminder-job.enabled", matchIfMissing = true)
public class ReminderSchedulingConfig {
}

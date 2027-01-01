package com.arx.cloudnest

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Background inbox automation (2.3.0): every ~15 minutes (WorkManager
 * minimum periodic interval) it polls the bot inbox, auto-replies when
 * enabled, updates lead scores, sends due follow-ups and drains the
 * outbound queue. Requires network; retries with exponential backoff.
 *
 * Telegram Bot API is pull-based (getUpdates) — there is no push unless a
 * webhook server is hosted, so periodic polling is the correct model here.
 * When nothing is configured/enabled the worker exits quietly (no crash
 * loop, no battery drain beyond the scheduled wake-up).
 */
class InboxAutomationWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val crm = CrmStore(ctx)
        if (!crm.settingBool(CrmStore.S_INBOX_AUTO, false)) return Result.success()
        val token = SecureStore(ctx).get(SecureStore.KEY_BOT_TOKEN).trim()
        if (token.isBlank()) return Result.success() // not configured yet
        return runCatching {
            val client = TelegramBotClient(token)
            val ai = AiAgentEngine.aiClient(ctx)
            val engine = InboxAutomationEngine(ctx)
            val r = engine.processUpdates(client, ai, autoReply = true)
            val followUps = engine.runFollowUps(client, ai)
            val queued = engine.processOutboundQueue(client)
            ActivityLog(ctx).add(
                "InboxAutomationWorker: new=${r.newMessages} replied=${r.autoReplied} " +
                    "welcomed=${r.welcomed} leads=${r.leadsUpdated} followUps=$followUps queued=$queued"
            )
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<InboxAutomationWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "cloudnest_inbox_automation", ExistingPeriodicWorkPolicy.UPDATE, request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork("cloudnest_inbox_automation")
        }
    }
}

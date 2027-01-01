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
 * Periodic automatic backup: scans the device library and uploads every
 * not-yet-uploaded approved file to the configured Telegram cloud chat.
 * Runs only on unmetered/metered network per constraints below, retries
 * with backoff, and never deletes a local file before verification
 * (deletion itself is handled inside CloudBackupEngine flow in UI;
 * the worker only uploads + records the manifest).
 */
class AutoBackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val secure = SecureStore(ctx)
        val crm = CrmStore(ctx)
        val token = secure.get(SecureStore.KEY_BOT_TOKEN).trim()
        val chatId = crm.settingLong(CrmStore.S_CLOUD_CHAT_ID, 0L)
        if (token.isBlank() || chatId == 0L) return Result.success() // not configured yet: nothing to do, no crash loop
        if (!crm.settingBool(CrmStore.S_AUTO_BACKUP, false)) return Result.success()
        return runCatching {
            val scanner = DeviceScanner(ctx)
            val prefs = CloudNestPrefs(ctx)
            val pending = scanner.pending(scanner.scan(), crm.manifest(), prefs.approved())
            val client = TelegramBotClient(token)
            val engine = CloudBackupEngine(ctx)
            var uploaded = 0
            for (f in pending.take(50)) { // batch cap per run; next run continues
                runCatching {
                    engine.uploadOne(client, chatId, f.uri, f.name, f.category)
                    uploaded++
                }
            }
            ActivityLog(ctx).add("AutoBackup run: uploaded=$uploaded pending=${pending.size}")
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "cloudnest_auto_backup", ExistingPeriodicWorkPolicy.UPDATE, request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork("cloudnest_auto_backup")
        }
    }
}

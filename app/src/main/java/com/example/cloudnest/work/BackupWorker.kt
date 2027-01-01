package com.example.cloudnest.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.cloudnest.CloudNestApp
import com.example.cloudnest.R
import com.example.cloudnest.data.Settings
import java.util.concurrent.TimeUnit

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as CloudNestApp
        var foregroundStarted = false
        try {
            val outcome = BackupEngine.run(
                app,
                force = inputData.getBoolean(KEY_FORCE, false),
                progress = { label, index, total ->
                    setProgress(workDataOf(KEY_LABEL to label, KEY_INDEX to index, KEY_TOTAL to total))
                    if (!foregroundStarted || index % 10 == 0) {
                        foregroundStarted = true
                        runCatching { setForeground(foregroundInfo(label, index, total)) }
                    }
                },
                shouldStop = { isStopped },
            )
            return when {
                outcome.fatal -> Result.failure()
                outcome.failed > 0 || outcome.stopped -> Result.retry()
                else -> Result.success()
            }
        } finally {
            val policy = if (tags.contains(BackupScheduler.TAG_TRIGGER)) {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            } else {
                ExistingWorkPolicy.KEEP
            }
            BackupScheduler.armTrigger(applicationContext, app.settings, policy)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(applicationContext.getString(R.string.backup_running), 0, 0)

    private fun foregroundInfo(label: String, index: Int, total: Int): ForegroundInfo {
        val builder = NotificationCompat.Builder(applicationContext, CloudNestApp.CHANNEL_BACKUP)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(applicationContext.getString(R.string.app_name))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (total > 0) {
            builder.setContentText(applicationContext.getString(R.string.backup_progress, index, total))
                .setSubText(label)
                .setProgress(total, index, false)
        } else {
            builder.setContentText(label)
        }
        return ForegroundInfo(NOTIFICATION_ID, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val KEY_LABEL = "label"
        const val KEY_INDEX = "index"
        const val KEY_TOTAL = "total"
        const val KEY_FORCE = "force"
        private const val NOTIFICATION_ID = 1001
    }
}

object BackupScheduler {
    const val TAG_BACKUP = "cloudnest-backup"
    const val TAG_TRIGGER = "cloudnest-trigger"
    private const val PERIODIC = "cloudnest-periodic"
    private const val TRIGGER = "cloudnest-trigger-work"
    private const val NOW = "cloudnest-now"

    private fun network(settings: Settings) =
        if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

    fun apply(context: Context, settings: Settings) {
        val manager = WorkManager.getInstance(context)
        if (settings.isConfigured && settings.backupActive) {
            val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(network(settings))
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .addTag(TAG_BACKUP)
                .build()
            manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
            armTrigger(context, settings, ExistingWorkPolicy.REPLACE)
        } else {
            manager.cancelUniqueWork(PERIODIC)
            manager.cancelUniqueWork(TRIGGER)
        }
    }

    /** Wakes the backup shortly after any photo, video, download or other media file changes. */
    fun armTrigger(context: Context, settings: Settings, policy: ExistingWorkPolicy) {
        if (!settings.isConfigured || !settings.backupActive) return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(network(settings))
            .setTriggerContentUpdateDelay(45, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(10, TimeUnit.MINUTES)
            .apply {
                listOf(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    MediaStore.Files.getContentUri("external"),
                ).forEach { addContentUriTrigger(it, true) }
            }
            .build()
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(constraints)
            .addTag(TAG_BACKUP)
            .addTag(TAG_TRIGGER)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(TRIGGER, policy, request)
    }

    fun runNow(context: Context, settings: Settings) {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf(BackupWorker.KEY_FORCE to true))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network(settings)).build())
            .addTag(TAG_BACKUP)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
    }

    fun cancelAll(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(PERIODIC)
        manager.cancelUniqueWork(TRIGGER)
        manager.cancelUniqueWork(NOW)
    }
}

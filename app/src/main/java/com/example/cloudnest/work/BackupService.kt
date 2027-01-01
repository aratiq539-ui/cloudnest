package com.example.cloudnest.work

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.cloudnest.CloudNestApp
import com.example.cloudnest.MainActivity
import com.example.cloudnest.R
import com.example.cloudnest.data.DeviceCleaner
import com.example.cloudnest.data.hasAllFilesAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps running while backup is switched on. It watches the phone's media database for new files,
 * reacts to the network or charger coming back, and also rescans every few minutes, so uploads do not
 * depend on the app being open.
 */
class BackupService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val kick = Channel<Unit>(Channel.CONFLATED)
    private var loop: Job? = null
    private var observer: ContentObserver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var powerReceiver: BroadcastReceiver? = null

    private val cloudApp: CloudNestApp
        get() = application as CloudNestApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        scope.launch {
            SyncBus.state.collect { state ->
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> togglePause()
            ACTION_FREE_NOW -> scope.launch { freeNow() }
        }
        val settings = cloudApp.settings
        if (settings.isConfigured && settings.backupActive) {
            startLoop()
            kick.trySend(Unit)
        } else if (intent?.action != ACTION_FREE_NOW) {
            stopSelf()
        }
        return START_STICKY
    }

    /** The "Delete from phone" notification action: remove everything that is safely in Telegram. */
    private suspend fun freeNow() {
        val app = cloudApp
        val removed = withContext(Dispatchers.IO) {
            if (hasAllFilesAccess()) {
                DeviceCleaner.cleanup(app, app.db, app.settings, app.api, System.currentTimeMillis(), delayHours = 0)
            } else {
                0
            }
        }
        Notifier.freed(app, removed)
        if (!app.settings.backupActive) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        observer?.let { contentResolver.unregisterContentObserver(it) }
        networkCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        powerReceiver?.let { unregisterReceiver(it) }
        super.onDestroy()
    }

    private fun goForeground() {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(SyncBus.state.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST,
            )
        } catch (e: Exception) {
            stopSelf()
        }
    }

    private fun togglePause() {
        val settings = cloudApp.settings
        val now = System.currentTimeMillis()
        settings.pausedUntil = if (settings.pausedUntil > now) 0L else now + PAUSE_MS
        SyncBus.state.update { it.copy(block = if (settings.pausedUntil > now) Block.PAUSED else Block.NONE) }
    }

    private fun buildNotification(state: SyncState): Notification {
        val settings = cloudApp.settings
        val paused = settings.pausedUntil > System.currentTimeMillis()
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            flags,
        )
        val toggle = PendingIntent.getService(
            this, 1,
            Intent(this, BackupService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            flags,
        )
        val text = when {
            state.running && state.total > 0 -> getString(R.string.backup_progress, state.index, state.total)
            state.running -> getString(R.string.notif_scanning)
            paused -> getString(R.string.notif_paused)
            state.block == Block.NO_NETWORK -> getString(R.string.notif_waiting_network)
            state.block == Block.WIFI_ONLY -> getString(R.string.notif_waiting_wifi)
            state.block == Block.CHARGING_ONLY -> getString(R.string.notif_waiting_charger)
            settings.pendingCount > 0 -> getString(R.string.notif_waiting_count, settings.pendingCount)
            else -> getString(R.string.notif_watching)
        }
        val builder = NotificationCompat.Builder(this, CloudNestApp.CHANNEL_BACKUP)
            .setSmallIcon(if (state.running) android.R.drawable.stat_sys_upload else android.R.drawable.stat_sys_upload_done)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, getString(if (paused) R.string.notif_resume else R.string.notif_pause), toggle)
        if (state.running && state.label.isNotBlank()) builder.setSubText(state.label)
        if (state.running && state.total > 0) builder.setProgress(state.total, state.index, false)
        return builder.build()
    }

    private fun startLoop() {
        if (loop?.isActive == true) return
        registerWatchers()
        loop = scope.launch {
            while (isActive) {
                val settings = cloudApp.settings
                if (!settings.isConfigured || !settings.backupActive) {
                    stopSelf()
                    return@launch
                }
                val outcome = BackupEngine.run(
                    cloudApp,
                    force = false,
                    progress = { _, _, _ -> },
                    shouldStop = { !isActive },
                )
                val wait = when {
                    SyncBus.state.value.block != Block.NONE -> BLOCKED_WAIT_MS
                    outcome.uploaded > 0 || outcome.stopped -> BUSY_WAIT_MS
                    else -> IDLE_WAIT_MS
                }
                withTimeoutOrNull(wait) { kick.receive() }
                delay(DEBOUNCE_MS)
                while (kick.tryReceive().isSuccess) { /* coalesce a burst of changes */ }
            }
        }
    }

    private fun registerWatchers() {
        if (observer == null) {
            val watcher = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    kick.trySend(Unit)
                }
            }
            listOf(
                MediaStore.Files.getContentUri("external"),
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ).forEach { contentResolver.registerContentObserver(it, true, watcher) }
            observer = watcher
        }
        if (networkCallback == null) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    kick.trySend(Unit)
                }
            }
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback)
            networkCallback = callback
        }
        if (powerReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    kick.trySend(Unit)
                }
            }
            ContextCompat.registerReceiver(
                this, receiver, IntentFilter(Intent.ACTION_POWER_CONNECTED), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            powerReceiver = receiver
        }
    }

    companion object {
        const val ACTION_TOGGLE_PAUSE = "com.example.cloudnest.TOGGLE_PAUSE"
        const val ACTION_FREE_NOW = "com.example.cloudnest.FREE_NOW"
        private const val NOTIFICATION_ID = 1002
        private const val PAUSE_MS = 3_600_000L
        private const val DEBOUNCE_MS = 8_000L
        private const val IDLE_WAIT_MS = 300_000L
        private const val BUSY_WAIT_MS = 45_000L
        private const val BLOCKED_WAIT_MS = 60_000L

        /** Starts the service while backup is switched on, stops it otherwise. */
        fun sync(context: Context, settings: com.example.cloudnest.data.Settings) {
            val intent = Intent(context, BackupService::class.java)
            if (settings.isConfigured && settings.backupActive) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (e: Exception) {
                    // Android refuses to start it from the background; it starts the next time the app opens.
                }
            } else {
                context.stopService(intent)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as CloudNestApp
        BackupService.sync(context, app.settings)
        BackupScheduler.apply(context, app.settings)
    }
}

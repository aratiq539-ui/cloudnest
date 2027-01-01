package com.example.cloudnest

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.example.cloudnest.data.CloudDb
import com.example.cloudnest.data.CloudRepository
import com.example.cloudnest.data.Settings
import com.example.cloudnest.data.ThumbCache
import com.example.cloudnest.net.ModeBackend
import com.example.cloudnest.net.StorageBackend
import com.example.cloudnest.net.TdlibBackend
import com.example.cloudnest.net.TelegramApi
import com.example.cloudnest.work.BackupScheduler
import com.example.cloudnest.work.Notifier

class CloudNestApp : Application() {

    lateinit var settings: Settings
        private set
    lateinit var db: CloudDb
        private set
    lateinit var botApi: TelegramApi
        private set
    lateinit var userApi: TdlibBackend
        private set
    lateinit var api: StorageBackend
        private set
    lateinit var repo: CloudRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        db = CloudDb(this)
        botApi = TelegramApi(settings)
        userApi = TdlibBackend(this, settings)
        api = ModeBackend(settings, botApi, userApi)
        repo = CloudRepository(this, db, api, settings)

        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_BACKUP, getString(R.string.notif_channel_backup), NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(Notifier.CHANNEL_DONE, getString(R.string.notif_channel_done), NotificationManager.IMPORTANCE_DEFAULT)
        )
        if (settings.isUserMode && settings.userLoggedIn) userApi.start()
        BackupScheduler.apply(this, settings)
        Thread { ThumbCache.cleanOld(this, 30L * 24 * 3_600_000, 24L * 3_600_000) }.start()
    }

    companion object {
        const val CHANNEL_BACKUP = "backup"
    }
}

package com.example.cloudnest.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import com.example.cloudnest.data.Settings
import kotlinx.coroutines.flow.MutableStateFlow

enum class Block { NONE, PAUSED, NO_NETWORK, WIFI_ONLY, CHARGING_ONLY }

data class SyncState(
    val running: Boolean = false,
    val label: String = "",
    val index: Int = 0,
    val total: Int = 0,
    val startedAt: Long = 0L,
    val pending: Int = -1,
    val failed: Int = 0,
    val block: Block = Block.NONE,
)

/** One place that always knows what the backup is doing, whoever started it (service, worker or button). */
object SyncBus {
    val state = MutableStateFlow(SyncState())
}

object BackupPolicy {

    /** Why the backup may not run right now. A manual "Back up now" ([force]) skips the optional rules. */
    fun blockReason(context: Context, settings: Settings, force: Boolean): Block {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return Block.NO_NETWORK
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return Block.NO_NETWORK
        if (force) return Block.NONE
        if (settings.pausedUntil > System.currentTimeMillis()) return Block.PAUSED
        if (settings.wifiOnly && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
            return Block.WIFI_ONLY
        }
        if (settings.chargingOnly && !context.getSystemService(BatteryManager::class.java).isCharging) {
            return Block.CHARGING_ONLY
        }
        return Block.NONE
    }
}

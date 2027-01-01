package com.example.cloudnest.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloudnest.MainViewModel
import com.example.cloudnest.R
import com.example.cloudnest.data.hasAllFilesAccess
import com.example.cloudnest.data.isAutoRevokeExempt
import com.example.cloudnest.data.openAutoRevokeSettings
import com.example.cloudnest.data.hasMediaPermission
import com.example.cloudnest.data.hasNotificationPermission
import com.example.cloudnest.data.isBatteryUnrestricted
import com.example.cloudnest.data.mediaPermissions
import com.example.cloudnest.data.openAllFilesAccessSettings
import com.example.cloudnest.data.openAppSettings
import com.example.cloudnest.data.openBatterySettings
import kotlinx.coroutines.delay

private val Green = Color(0xFF16A34A)

@Composable
fun Staggered(index: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index * 70L)
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 4 },
    ) {
        content()
    }
}

/** Used twice: as the first-run permission wizard and as the "Health and permissions" check screen. */
@Composable
fun PermissionsScreen(vm: MainViewModel, wizard: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val tg by vm.tg.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        tick++
        vm.reloadPrefs()
    }
    LaunchedEffect(Unit) {
        vm.checkTelegram()
        vm.scanPending()
    }

    val allFiles = remember(tick) { hasAllFilesAccess() }
    val media = remember(tick) { hasMediaPermission(context) }
    val notifications = remember(tick) { hasNotificationPermission(context) }
    val battery = remember(tick) { isBatteryUnrestricted(context) }
    val exempt = remember(tick) { isAutoRevokeExempt(context) }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val mediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!wizard) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = null) }
            }
            Column(Modifier.padding(horizontal = 12.dp)) {
                Text(
                    stringResource(if (wizard) R.string.perm_wizard_title else R.string.health_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(if (wizard) R.string.perm_wizard_sub else R.string.health_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Staggered(0) {
                StatusRow(
                    title = stringResource(R.string.perm_all_files),
                    detail = stringResource(R.string.perm_all_files_desc),
                    ok = allFiles,
                    action = if (allFiles) null else stringResource(R.string.btn_grant),
                    onAction = { openAllFilesAccessSettings(context) },
                )
            }
            if (!allFiles) {
                Staggered(1) {
                    AppCard(Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.perm_all_files_steps),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
                Staggered(1) {
                    StatusRow(
                        title = stringResource(R.string.perm_media),
                        detail = stringResource(R.string.perm_media_desc),
                        ok = media,
                        action = if (media) null else stringResource(R.string.btn_grant),
                        onAction = { mediaLauncher.launch(mediaPermissions()) },
                    )
                }
            }
            Staggered(2) {
                StatusRow(
                    title = stringResource(R.string.perm_notifications),
                    detail = stringResource(R.string.perm_notifications_desc),
                    ok = notifications,
                    action = if (notifications) null else stringResource(R.string.btn_grant),
                    onAction = {
                        notificationLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    },
                )
            }
            Staggered(3) {
                StatusRow(
                    title = stringResource(R.string.perm_battery),
                    detail = stringResource(R.string.perm_battery_desc),
                    ok = battery,
                    action = if (battery) null else stringResource(R.string.btn_open_settings),
                    onAction = { openBatterySettings(context) },
                )
            }
            Staggered(3) {
                StatusRow(
                    title = stringResource(R.string.perm_unused),
                    detail = stringResource(R.string.perm_unused_desc),
                    ok = exempt,
                    action = if (exempt) null else stringResource(R.string.btn_open_settings),
                    onAction = { openAutoRevokeSettings(context) },
                )
            }
            Staggered(3) {
                StatusRow(
                    title = stringResource(R.string.perm_autostart),
                    detail = stringResource(R.string.perm_autostart_desc),
                    ok = null,
                    action = stringResource(R.string.btn_app_settings),
                    onAction = { openAppSettings(context) },
                )
            }
            Staggered(4) {
                StatusRow(
                    title = stringResource(R.string.health_telegram),
                    detail = if (tg.detail.isBlank()) stringResource(R.string.health_telegram_desc) else tg.detail,
                    ok = tg.ok,
                    loading = tg.running,
                    action = stringResource(R.string.btn_test),
                    onAction = { vm.checkTelegram() },
                )
            }
            if (!wizard) {
                Staggered(5) {
                    StatusRow(
                        title = stringResource(R.string.health_backup),
                        detail = when {
                            prefs.backupAll -> stringResource(R.string.health_backup_all)
                            prefs.autoSaveNew -> stringResource(R.string.health_backup_new)
                            else -> stringResource(R.string.health_backup_off)
                        },
                        ok = if (prefs.backupAll || prefs.autoSaveNew) true else null,
                    )
                }
                Staggered(6) {
                    StatusRow(
                        title = stringResource(R.string.health_delete),
                        detail = when {
                            !prefs.autoDelete -> stringResource(R.string.health_delete_off)
                            prefs.deleteDelayHours == 0 -> stringResource(R.string.health_delete_now)
                            else -> stringResource(R.string.health_delete_after, prefs.deleteDelayHours)
                        },
                        ok = if (prefs.autoDelete) allFiles else null,
                    )
                }
                Staggered(7) {
                    StatusRow(
                        title = stringResource(R.string.health_index),
                        detail = if (prefs.indexSavedAt > 0) formatDateTime(prefs.indexSavedAt)
                        else stringResource(R.string.health_index_none),
                        ok = prefs.indexSavedAt > 0,
                        action = stringResource(R.string.btn_save_now),
                        onAction = { vm.backupIndex() },
                    )
                }
                Staggered(8) {
                    StatusRow(
                        title = stringResource(R.string.health_pending),
                        detail = pending?.let { stringResource(R.string.health_pending_count, it) }
                            ?: stringResource(R.string.health_pending_unknown),
                        ok = pending?.let { it == 0 },
                        action = stringResource(R.string.btn_scan),
                        onAction = { vm.scanPending() },
                    )
                }
                Staggered(9) {
                    StatusRow(
                        title = stringResource(R.string.health_stored),
                        detail = stringResource(
                            R.string.health_stored_detail,
                            stats.total, stats.backedUpCount, stats.deletedCount,
                        ),
                        ok = null,
                    )
                }
                if (prefs.lastError.isNotBlank()) {
                    Staggered(10) {
                        StatusRow(
                            title = stringResource(R.string.health_error),
                            detail = prefs.lastError,
                            ok = false,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (wizard) {
            Column(Modifier.padding(16.dp)) {
                Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.btn_continue))
                }
                TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.btn_skip_for_now))
                }
            }
        }
    }
}

@Composable
private fun StatusRow(
    title: String,
    detail: String,
    ok: Boolean?,
    loading: Boolean = false,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val state = when {
                loading -> 0
                ok == true -> 1
                ok == false -> 2
                else -> 3
            }
            Crossfade(targetState = state, animationSpec = tween(300), label = "status") { s ->
                when (s) {
                    0 -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    1 -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Green, modifier = Modifier.size(26.dp))
                    2 -> Icon(
                        Icons.Filled.ErrorOutline, contentDescription = null,
                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(26.dp),
                    )

                    else -> Icon(
                        Icons.Filled.Info, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(26.dp),
                    )
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (action != null) {
                FilledTonalButton(onClick = onAction) { Text(action) }
            }
        }
    }
}

package com.example.cloudnest.ui

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.biometric.BiometricManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloudnest.MainViewModel
import com.example.cloudnest.R
import com.example.cloudnest.data.Category
import com.example.cloudnest.data.hasAllFilesAccess
import com.example.cloudnest.data.isBatteryUnrestricted
import com.example.cloudnest.data.openAllFilesAccessSettings
import com.example.cloudnest.data.openAppSettings
import com.example.cloudnest.data.openBatterySettings

private enum class Consent { BACKUP_ALL, AUTO_SAVE, AUTO_DELETE, RESTORE, DISCONNECT, FREE_NOW }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onOpenHealth: () -> Unit) {
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val working by vm.working.collectAsStateWithLifecycle()
    val freeable by vm.freeable.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    var consent by remember { mutableStateOf<Consent?>(null) }
    val storage by vm.storage.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        tick++
        vm.reloadPrefs()
        vm.loadFolders()
    }
    LaunchedEffect(Unit) { vm.refreshStorage() }
    val allFiles = remember(tick) { hasAllFilesAccess() }
    val battery = remember(tick) { isBatteryUnrestricted(context) }
    val canLock = remember {
        BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }
    val primary = MaterialTheme.colorScheme.primary

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.settings_sub),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Group(Icons.Filled.Link, stringResource(R.string.sec_connection), Color(0xFF38BDF8)) {
            Text(stringResource(R.string.connected_to, prefs.chatTitle), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { consent = Consent.DISCONNECT }) {
                    Text(stringResource(R.string.btn_disconnect))
                }
                TextButton(onClick = onOpenHealth) { Text(stringResource(R.string.btn_health)) }
            }
        }

        Group(Icons.Filled.CloudUpload, stringResource(R.string.sec_backup), primary) {
            ToggleRow(
                title = stringResource(R.string.backup_all),
                subtitle = stringResource(R.string.backup_all_sub),
                checked = prefs.backupAll,
                onChange = { if (it) consent = Consent.BACKUP_ALL else vm.setBackupAll(false) },
            )
            ToggleRow(
                title = stringResource(R.string.auto_save_new),
                subtitle = stringResource(R.string.auto_save_new_sub),
                checked = prefs.autoSaveNew,
                onChange = { if (it) consent = Consent.AUTO_SAVE else vm.setAutoSaveNew(false) },
            )
            ToggleRow(
                title = stringResource(R.string.wifi_only),
                subtitle = null,
                checked = prefs.wifiOnly,
                onChange = { vm.setWifiOnly(it) },
            )
            ToggleRow(
                title = stringResource(R.string.charging_only),
                subtitle = null,
                checked = prefs.chargingOnly,
                onChange = { vm.setChargingOnly(it) },
            )
            ToggleRow(
                title = stringResource(R.string.bundle_small),
                subtitle = stringResource(R.string.bundle_small_sub),
                checked = prefs.bundleSmall,
                onChange = { vm.setBundleSmall(it) },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(stringResource(R.string.include_types), style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Category.shown.forEach { category ->
                    val selected = category in prefs.categories
                    FilterChip(
                        selected = selected,
                        onClick = { vm.toggleCategory(category) },
                        label = { Text(category.label()) },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        } else {
                            null
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = category.color().copy(alpha = 0.22f),
                            selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                            selectedLeadingIconColor = category.color(),
                        ),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.backup_folders),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (allFiles && folders.isNotEmpty()) {
                    TextButton(onClick = { vm.setAllFolders(true) }) { Text(stringResource(R.string.btn_select_all)) }
                    TextButton(onClick = { vm.setAllFolders(false) }) { Text(stringResource(R.string.btn_select_none)) }
                }
            }
            if (!allFiles) {
                Text(
                    stringResource(R.string.folders_need_access),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { openAllFilesAccessSettings(context) }) {
                    Text(stringResource(R.string.btn_grant))
                }
            } else {
                Text(
                    stringResource(R.string.backup_folders_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                folders.forEach { name ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(name, modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp))
                            Switch(checked = name !in prefs.excludedFolders, onCheckedChange = { vm.toggleFolder(name) })
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val last = if (prefs.lastBackupAt > 0) formatDateTime(prefs.lastBackupAt) else stringResource(R.string.never)
            Text(stringResource(R.string.last_backup, last), style = MaterialTheme.typography.bodySmall)
            if (prefs.lastError.isNotBlank()) {
                Text(prefs.lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = { vm.backupNow() }, enabled = prefs.backupAll || prefs.autoSaveNew) {
                Text(stringResource(R.string.btn_backup_now))
            }
        }

        Group(Icons.Filled.CleaningServices, stringResource(R.string.sec_free_space), Color(0xFFFB923C)) {
            ToggleRow(
                title = stringResource(R.string.auto_delete),
                subtitle = stringResource(R.string.auto_delete_sub),
                checked = prefs.autoDelete,
                onChange = { if (it) consent = Consent.AUTO_DELETE else vm.setAutoDelete(false) },
            )
            if (prefs.autoDelete) {
                Text(stringResource(R.string.delete_delay), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to R.string.delay_now, 24 to R.string.delay_1d, 168 to R.string.delay_7d).forEach { (hours, label) ->
                        FilterChip(
                            selected = prefs.deleteDelayHours == hours,
                            onClick = { vm.setDeleteDelay(hours) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            }
            if ((prefs.autoDelete || freeable.first > 0) && !allFiles) {
                Text(
                    stringResource(R.string.delete_needs_access),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = { openAllFilesAccessSettings(context) }) {
                    Text(stringResource(R.string.btn_grant))
                }
            }
            if (freeable.first > 0 && allFiles) {
                OutlinedButton(onClick = { consent = Consent.FREE_NOW }, enabled = !working) {
                    Text(stringResource(R.string.btn_free_up_size, formatSize(freeable.second)))
                }
            }
            Text(
                stringResource(R.string.delete_safety),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Group(Icons.Filled.Bolt, stringResource(R.string.sec_background), Color(0xFFFBBF24)) {
            Text(
                stringResource(if (battery) R.string.bg_ok else R.string.bg_restricted),
                style = MaterialTheme.typography.bodyMedium,
                color = if (battery) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(
                stringResource(R.string.bg_tip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { openBatterySettings(context) }) { Text(stringResource(R.string.btn_battery)) }
                OutlinedButton(onClick = { openAppSettings(context) }) { Text(stringResource(R.string.btn_app_settings)) }
            }
        }

        Group(Icons.Filled.ColorLens, stringResource(R.string.sec_appearance), Color(0xFFF472B6)) {
            Text(stringResource(R.string.theme_label), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "system" to R.string.theme_system,
                    "light" to R.string.theme_light,
                    "dark" to R.string.theme_dark,
                    "amoled" to R.string.theme_amoled,
                )
                    .forEach { (key, label) ->
                        FilterChip(
                            selected = prefs.themeMode == key,
                            onClick = { vm.setThemeMode(key) },
                            label = { Text(stringResource(label)) },
                        )
                    }
            }
            Text(stringResource(R.string.accent_label), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Accent.entries.forEach { accent ->
                    val selected = prefs.accent == accent.key
                    Box(
                        Modifier
                            .size(34.dp)
                            .background(accent.dark, CircleShape)
                            .clickable { vm.setAccent(accent.key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                Text(stringResource(R.string.language_label), style = MaterialTheme.typography.titleSmall)
                val manager = remember { context.getSystemService(LocaleManager::class.java) }
                var current by remember { mutableStateOf(manager.applicationLocales.toLanguageTags()) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("" to R.string.lang_system, "en" to R.string.lang_en, "bn" to R.string.lang_bn).forEach { (tag, label) ->
                        FilterChip(
                            selected = if (tag.isEmpty()) current.isEmpty() else current.startsWith(tag),
                            onClick = {
                                manager.applicationLocales = LocaleList.forLanguageTags(tag)
                                current = tag
                            },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            }
        }

        Group(Icons.Filled.DeleteSweep, stringResource(R.string.sec_storage), Color(0xFF94A3B8)) {
            Text(stringResource(R.string.storage_note), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.storage_cache, formatSize(storage.first)), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.storage_index, formatSize(storage.second)), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { vm.clearCache() }) { Text(stringResource(R.string.btn_clear_cache)) }
        }

        Group(Icons.Filled.Lock, stringResource(R.string.sec_security), Color(0xFFA78BFA)) {
            ToggleRow(
                title = stringResource(R.string.app_lock),
                subtitle = stringResource(if (canLock) R.string.app_lock_sub else R.string.lock_unavailable),
                checked = prefs.appLock,
                enabled = canLock || prefs.appLock,
                onChange = { vm.setAppLock(it) },
            )
        }

        Group(Icons.Filled.Storage, stringResource(R.string.sec_index), Color(0xFF34D399)) {
            Text(stringResource(R.string.index_desc), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.backupIndex() }, enabled = !working) {
                    Text(stringResource(R.string.btn_index_save))
                }
                OutlinedButton(onClick = { consent = Consent.RESTORE }, enabled = !working) {
                    Text(stringResource(R.string.btn_index_restore))
                }
            }
        }

        Group(Icons.Filled.Info, stringResource(R.string.sec_about), Color(0xFF94A3B8)) {
            Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.about_version, vm.versionName),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }

    when (consent) {
        Consent.BACKUP_ALL -> ConfirmActionDialog(
            title = stringResource(R.string.consent_backup_title),
            body = stringResource(R.string.consent_backup_body),
            action = stringResource(R.string.btn_allow),
            onDismiss = { consent = null },
            onConfirm = {
                consent = null
                vm.setBackupAll(true)
                if (!allFiles) openAllFilesAccessSettings(context)
            },
        )

        Consent.AUTO_SAVE -> ConfirmActionDialog(
            title = stringResource(R.string.consent_save_title),
            body = stringResource(R.string.consent_save_body),
            action = stringResource(R.string.btn_allow),
            onDismiss = { consent = null },
            onConfirm = {
                consent = null
                vm.setAutoSaveNew(true)
                if (!allFiles) openAllFilesAccessSettings(context)
            },
        )

        Consent.AUTO_DELETE -> ConfirmActionDialog(
            title = stringResource(R.string.consent_delete_title),
            body = stringResource(R.string.consent_delete_body),
            action = stringResource(R.string.btn_allow_delete),
            onDismiss = { consent = null },
            onConfirm = {
                consent = null
                vm.setAutoDelete(true)
                if (!allFiles) openAllFilesAccessSettings(context)
            },
        )

        Consent.FREE_NOW -> ConfirmActionDialog(
            title = stringResource(R.string.home_free_title),
            body = stringResource(R.string.home_free_confirm, freeable.first, formatSize(freeable.second)),
            action = stringResource(R.string.btn_free_up),
            onDismiss = { consent = null },
            onConfirm = {
                consent = null
                vm.freeUpNow()
            },
        )

        Consent.RESTORE -> ConfirmActionDialog(
            title = stringResource(R.string.btn_index_restore),
            body = stringResource(R.string.confirm_restore),
            action = stringResource(R.string.ok),
            onDismiss = { consent = null },
            onConfirm = {
                consent = null
                vm.restoreIndex()
            },
        )

        Consent.DISCONNECT -> ConfirmActionDialog(
            title = stringResource(R.string.btn_disconnect),
            body = stringResource(R.string.confirm_disconnect),
            action = stringResource(R.string.ok),
            onDismiss = { consent = null },
            onConfirm = {
                consent = null
                vm.disconnect()
            },
        )

        null -> Unit
    }
}

@Composable
private fun Group(icon: ImageVector, title: String, tint: Color, content: @Composable ColumnScope.() -> Unit) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GradientBadge(icon, tint, size = 36.dp)
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

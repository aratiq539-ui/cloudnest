package com.example.cloudnest.ui

import android.text.format.DateUtils
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloudnest.MainViewModel
import com.example.cloudnest.R
import com.example.cloudnest.data.Category
import com.example.cloudnest.data.CategoryStat
import com.example.cloudnest.data.hasAllFilesAccess
import com.example.cloudnest.data.hasNotificationPermission
import com.example.cloudnest.data.isAutoRevokeExempt
import com.example.cloudnest.data.isBatteryUnrestricted
import com.example.cloudnest.work.Block

private val Good = Color(0xFF86EFAC)
private val Warn = Color(0xFFFCD34D)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    vm: MainViewModel,
    onOpenHealth: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCategory: (Category) -> Unit,
) {
    val context = LocalContext.current
    val stats by vm.stats.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val freeable by vm.freeable.collectAsStateWithLifecycle()
    val activity by vm.activity.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    var confirmFree by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        tick++
        vm.reloadPrefs()
        vm.refresh()
        vm.refreshFreeable()
    }
    val allFiles = remember(tick) { hasAllFilesAccess() }
    val steps = remember(tick) {
        listOf(
            R.string.step_connected to true,
            R.string.step_files to allFiles,
            R.string.step_notifications to hasNotificationPermission(context),
            R.string.step_battery to isBatteryUnrestricted(context),
            R.string.step_unused to isAutoRevokeExempt(context),
        )
    }
    val stepsDone = steps.count { it.second }
    val active = prefs.backupAll || prefs.autoSaveNew
    val paused = prefs.pausedUntil > System.currentTimeMillis()
    val hasError = prefs.lastError.isNotBlank()
    val attention = hasError || stepsDone < steps.size
    val byCategory = stats.byCategory.associateBy { it.category }

    val progress: Float? = when {
        sync.running && sync.total > 0 -> sync.index.toFloat() / sync.total
        sync.running -> null
        else -> 1f
    }
    val statusText = when {
        sync.running && sync.total > 0 -> stringResource(R.string.home_saving_named, sync.index, sync.total, sync.label)
        sync.running -> stringResource(R.string.home_scanning)
        paused -> stringResource(R.string.notif_paused)
        sync.block == Block.NO_NETWORK -> stringResource(R.string.notif_waiting_network)
        sync.block == Block.WIFI_ONLY -> stringResource(R.string.notif_waiting_wifi)
        sync.block == Block.CHARGING_ONLY -> stringResource(R.string.notif_waiting_charger)
        active && prefs.lastBackupAt > 0 -> stringResource(R.string.home_status_on_last, formatDateTime(prefs.lastBackupAt))
        active -> stringResource(R.string.home_status_on)
        else -> stringResource(R.string.home_status_off)
    }
    val dotColor = if (active && !paused && sync.block == Block.NONE) Good else Warn
    val primary = MaterialTheme.colorScheme.primary
    val second = LocalAccentSecond.current
    val allSynced = active && stats.total > 0 && prefs.pendingCount == 0 && !sync.running

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            brush = Brush.linearGradient(listOf(primary, second)),
                        ),
                    )
                    Text(
                        stringResource(R.string.connected_to, prefs.chatTitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenHealth) {
                    BadgedBox(badge = { if (attention) Badge() }) {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = stringResource(R.string.btn_health))
                    }
                }
            }
        }

        item {
            Staggered(0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(
                            Brush.linearGradient(listOf(primary.darken(0.62f), second.darken(0.45f), primary.darken(0.3f)))
                        )
                        .shimmerSweep(sync.running)
                        .padding(18.dp)
                ) {
                    Text(
                        stringResource(R.string.home_unlimited),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ProgressRing(
                            progress = progress,
                            modifier = Modifier.size(88.dp),
                            trackColor = Color.White.copy(alpha = 0.2f),
                            color = Color.White,
                            strokeWidth = 8.dp,
                        ) {
                            if (allSynced) {
                                AnimatedCheck(Color.White, Modifier.size(34.dp))
                            } else {
                                Icon(
                                    if (sync.running) Icons.Filled.CloudUpload else Icons.Filled.CloudDone,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(
                                stringResource(R.string.home_safe),
                                color = Color.White.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Row(verticalAlignment = Alignment.Bottom) {
                                CountUpText(
                                    stats.total,
                                    MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    Color.White,
                                )
                                Text(
                                    " " + stringResource(R.string.home_files),
                                    color = Color.White.copy(alpha = 0.8f),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            Text(
                                stringResource(R.string.home_stored, formatSize(stats.totalSize)),
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.Top) {
                                PulseDot(active = sync.running, color = dotColor, modifier = Modifier.padding(top = 1.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    statusText,
                                    color = Color.White.copy(alpha = 0.92f),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Staggered(1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { if (active) vm.backupNow() else onOpenSettings() },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (active) R.string.btn_backup_now else R.string.btn_setup_backup))
                    }
                    if (active) {
                        OutlinedButton(
                            onClick = { if (paused) vm.resumeBackup() else vm.pauseBackup(1) },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                        ) {
                            Icon(
                                if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (paused) R.string.btn_resume else R.string.btn_pause_1h))
                        }
                    }
                }
            }
        }

        if (stepsDone < steps.size) {
            item {
                Staggered(2) {
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.setup_checklist, stepsDone, steps.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onOpenHealth) { Text(stringResource(R.string.btn_fix)) }
                            }
                            val fraction by animateFloatAsState(stepsDone.toFloat() / steps.size, tween(600), label = "setup")
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                            )
                            steps.filter { !it.second }.forEach { (label, _) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        stringResource(label),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (hasError) {
            item {
                Staggered(2) {
                    AppCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Filled.Warning, MaterialTheme.colorScheme.error, size = 36.dp)
                            Text(
                                prefs.lastError,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (sync.running || prefs.pendingCount > 0) {
            item {
                Staggered(3) {
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconBadge(Icons.Filled.Bolt, MaterialTheme.colorScheme.primary, size = 36.dp)
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .padding(start = 10.dp)
                                ) {
                                    Text(stringResource(R.string.home_queue_title), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        if (sync.running && sync.total > 0) {
                                            stringResource(R.string.home_queue_progress, sync.index, sync.total)
                                        } else {
                                            stringResource(R.string.home_waiting, prefs.pendingCount)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (sync.running && sync.total > 0) {
                                LinearProgressIndicator(
                                    progress = { (sync.index.toFloat() / sync.total).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                )
                                val elapsed = System.currentTimeMillis() - sync.startedAt
                                val left = if (sync.index > 1 && sync.startedAt > 0) {
                                    ((sync.total - sync.index) * (elapsed / sync.index) / 60_000L).toInt()
                                } else {
                                    -1
                                }
                                val eta = when {
                                    left < 0 -> ""
                                    left < 1 -> stringResource(R.string.home_eta_soon)
                                    else -> stringResource(R.string.home_eta, left)
                                }
                                Text(
                                    listOf(sync.label, eta).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (sync.failed > 0) {
                                Text(
                                    stringResource(R.string.home_failed, sync.failed),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (freeable.first > 0 && !prefs.autoDelete && allFiles) {
            item {
                Staggered(4) {
                    AppCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Filled.CleaningServices, Color(0xFF38BDF8), size = 36.dp)
                            Column(
                                Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp)
                            ) {
                                Text(stringResource(R.string.home_free_title), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(R.string.home_free_body, freeable.first, formatSize(freeable.second)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(onClick = { confirmFree = true }) { Text(stringResource(R.string.btn_free_up)) }
                        }
                    }
                }
            }
        }

        if (stats.totalSize > 0) {
            item {
                Staggered(5) {
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.home_storage),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    stringResource(R.string.home_freed, formatSize(stats.freedBytes)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DonutChart(stats.byCategory, stats.totalSize, Modifier.size(108.dp), formatSize(stats.totalSize))
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .padding(start = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    stats.byCategory.filter { it.size > 0 }.sortedByDescending { it.size }.take(5).forEach { stat ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .background(stat.category.color(), CircleShape)
                                            )
                                            Text(
                                                " ${stat.category.label()}",
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                formatSize(stat.size),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                stringResource(R.string.home_storage_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(stringResource(R.string.home_your_files), style = MaterialTheme.typography.titleMedium)
        }
        Category.shown.chunked(2).forEachIndexed { rowIndex, pair ->
            item(key = "row-$rowIndex") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEachIndexed { col, category ->
                        Staggered(rowIndex * 2 + col, Modifier.weight(1f)) {
                            CategoryTile(category, byCategory[category]) { onOpenCategory(category) }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        if (stats.recent.isNotEmpty()) {
            item {
                Text(stringResource(R.string.home_recent), style = MaterialTheme.typography.titleMedium)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(stats.recent, key = { it.id }) { file ->
                        Column(
                            Modifier
                                .width(92.dp)
                                .clickable { vm.openFile(file) }
                        ) {
                            CloudThumb(file, Modifier.size(92.dp), RoundedCornerShape(14.dp))
                            Text(
                                file.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        if (activity.isNotEmpty()) {
            item {
                Text(stringResource(R.string.home_activity), style = MaterialTheme.typography.titleMedium)
            }
            item {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        activity.forEach { event ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    when (event.kind) {
                                        "upload" -> Icons.Filled.CloudUpload
                                        "free" -> Icons.Filled.CleaningServices
                                        else -> Icons.Filled.Warning
                                    },
                                    contentDescription = null,
                                    tint = when (event.kind) {
                                        "error" -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    event.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp),
                                )
                                Text(
                                    DateUtils.getRelativeTimeSpanString(
                                        event.ts, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                                    ).toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmFree) {
        ConfirmActionDialog(
            title = stringResource(R.string.home_free_title),
            body = stringResource(R.string.home_free_confirm, freeable.first, formatSize(freeable.second)),
            action = stringResource(R.string.btn_free_up),
            onDismiss = { confirmFree = false },
            onConfirm = {
                confirmFree = false
                vm.freeUpNow()
            },
        )
    }
}

@Composable
private fun DonutChart(stats: List<CategoryStat>, total: Long, modifier: Modifier, centerText: String) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(if (shown) 1f else 0f, tween(1000), label = "donut")
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val topLeft = Offset(stroke / 2, stroke / 2)
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            var start = -90f
            stats.filter { it.size > 0 }.sortedByDescending { it.size }.forEach { stat ->
                val sweep = 360f * stat.size / total * progress
                drawArc(
                    stat.category.color(), start, (sweep - 2f).coerceAtLeast(0.5f), false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Butt),
                )
                start += sweep
            }
        }
        Text(
            centerText,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CategoryTile(category: Category, stat: CategoryStat?, onClick: () -> Unit) {
    AppCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GradientBadge(category.icon(), category.color(), size = 38.dp)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 10.dp)
            ) {
                Text(category.label(), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.home_tile_info, stat?.count ?: 0, formatSize(stat?.size ?: 0L)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

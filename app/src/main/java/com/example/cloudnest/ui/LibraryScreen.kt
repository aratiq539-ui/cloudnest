package com.example.cloudnest.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloudnest.MainViewModel
import com.example.cloudnest.R
import com.example.cloudnest.data.Category
import com.example.cloudnest.data.CloudFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(vm: MainViewModel) {
    val category by vm.libraryCategory.collectAsStateWithLifecycle()
    val files by vm.library.collectAsStateWithLifecycle()
    val starred by vm.libraryStarred.collectAsStateWithLifecycle()
    var deleteTarget by remember { mutableStateOf<CloudFile?>(null) }

    LaunchedEffect(Unit) { vm.refreshLibrary() }

    Column(Modifier.fillMaxSize()) {
        Text(
            stringResource(R.string.library_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            item {
                FilterChip(
                    selected = category == null && !starred,
                    onClick = { vm.selectCategory(null) },
                    label = { Text(stringResource(R.string.cat_all)) },
                )
            }
            item {
                FilterChip(
                    selected = starred,
                    onClick = { vm.selectStarred() },
                    label = { Text(stringResource(R.string.cat_starred)) },
                    leadingIcon = { Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
            items(Category.shown) { c ->
                FilterChip(
                    selected = category == c,
                    onClick = { vm.selectCategory(c) },
                    label = { Text(c.label()) },
                    leadingIcon = { Icon(c.icon(), contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }

        when {
            files.isEmpty() -> EmptyState(stringResource(R.string.library_empty))
            category == Category.PHOTO || category == Category.VIDEO -> {
                val format = remember { SimpleDateFormat("LLLL yyyy", Locale.getDefault()) }
                val groups = remember(files) { files.groupBy { format.format(Date(it.displayDate)) } }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    groups.forEach { (label, list) ->
                        item(key = "h-$label", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                label,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(list, key = { it.id }) { file ->
                            CloudThumb(
                                file,
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clickable { vm.openFile(file) },
                                shape = RoundedCornerShape(4.dp),
                            )
                        }
                    }
                }
            }

            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(files, key = { it.id }) { file ->
                    LibraryRow(
                        file = file,
                        modifier = Modifier.animateItem(),
                        onOpen = { vm.openFile(file) },
                        onStar = { vm.toggleStar(file) },
                        onDownload = { vm.download(file) },
                        onDelete = { deleteTarget = file },
                    )
                }
            }
        }
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.confirm_delete_title),
            body = stringResource(R.string.confirm_delete_file, target.name),
            onDismiss = { deleteTarget = null },
            onConfirm = {
                vm.deleteFile(target)
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun LibraryRow(
    file: CloudFile,
    modifier: Modifier,
    onOpen: () -> Unit,
    onStar: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val date = remember(file.displayDate) {
        java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(Date(file.displayDate))
    }
    ListItem(
        modifier = modifier.clickable(onClick = onOpen),
        leadingContent = { CloudThumb(file, Modifier.size(48.dp)) },
        headlineContent = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text((if (file.starred) "★ " else "") + "${formatSize(file.size)} · $date") },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = null) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (file.starred) R.string.action_unstar else R.string.action_star)) },
                        onClick = {
                            menu = false
                            onStar()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_download)) },
                        onClick = {
                            menu = false
                            onDownload()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete)) },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        },
    )
}

@Composable
fun EmptyState(text: String) {
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bobY",
    )
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
            modifier = Modifier
                .size(72.dp)
                .graphicsLayer { translationY = bob },
        )
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

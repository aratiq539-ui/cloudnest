package com.example.cloudnest.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment as UiAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloudnest.MainViewModel
import com.example.cloudnest.R
import com.example.cloudnest.Transfer
import com.example.cloudnest.data.CloudDb
import com.example.cloudnest.data.CloudFile
import com.example.cloudnest.data.Folder
import java.text.DateFormat
import java.util.Date

@Composable
fun CloudScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val listing by vm.listing.collectAsStateWithLifecycle()
    val transfer by vm.transfer.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.upload(uris)
    }
    var fabMenu by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var renameFolder by remember { mutableStateOf<Folder?>(null) }
    var renameFile by remember { mutableStateOf<CloudFile?>(null) }
    var deleteFolder by remember { mutableStateOf<Folder?>(null) }
    var deleteFile by remember { mutableStateOf<CloudFile?>(null) }

    LaunchedEffect(Unit) { vm.refresh() }
    BackHandler(enabled = listing.folderId != CloudDb.ROOT || listing.query.isNotEmpty()) { vm.goUp() }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = listing.query,
                onValueChange = { vm.search(it) },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (listing.query.isNotEmpty()) {
                        IconButton(onClick = { vm.search("") }) {
                            Icon(Icons.Filled.Close, contentDescription = null)
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (listing.query.isEmpty()) {
                Breadcrumbs(
                    crumbs = listing.crumbs,
                    onRoot = { vm.openFolder(CloudDb.ROOT) },
                    onOpen = { vm.openFolder(it.id) },
                )
            }
            transfer?.let { TransferBanner(it) }

            if (listing.folders.isEmpty() && listing.files.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = UiAlignment.Center) {
                    Text(
                        stringResource(R.string.empty_cloud),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(listing.folders, key = { "d" + it.id }) { folder ->
                        FolderRow(
                            folder = folder,
                            modifier = Modifier.animateItem(),
                            onOpen = { vm.openFolder(folder.id) },
                            onRename = { renameFolder = folder },
                            onDelete = { deleteFolder = folder },
                        )
                    }
                    items(listing.files, key = { "f" + it.id }) { file ->
                        FileRow(
                            file = file,
                            modifier = Modifier.animateItem(),
                            onOpen = { vm.openFile(file) },
                            onDownload = { vm.download(file) },
                            onRename = { renameFile = file },
                            onDelete = { deleteFile = file },
                        )
                    }
                }
            }
        }

        Box(
            Modifier
                .align(UiAlignment.BottomEnd)
                .padding(16.dp),
        ) {
            FloatingActionButton(onClick = { fabMenu = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.fab_add))
            }
            DropdownMenu(expanded = fabMenu, onDismissRequest = { fabMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_upload)) },
                    leadingIcon = { Icon(Icons.Filled.UploadFile, contentDescription = null) },
                    onClick = {
                        fabMenu = false
                        picker.launch(arrayOf("*/*"))
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_new_folder)) },
                    leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                    onClick = {
                        fabMenu = false
                        newFolder = true
                    },
                )
            }
        }
    }

    if (newFolder) {
        NameDialog(
            title = stringResource(R.string.dialog_new_folder),
            initial = "",
            onDismiss = { newFolder = false },
            onConfirm = {
                vm.createFolder(it)
                newFolder = false
            },
        )
    }
    renameFolder?.let { target ->
        NameDialog(
            title = stringResource(R.string.dialog_rename),
            initial = target.name,
            onDismiss = { renameFolder = null },
            onConfirm = {
                vm.renameFolder(target, it)
                renameFolder = null
            },
        )
    }
    renameFile?.let { target ->
        NameDialog(
            title = stringResource(R.string.dialog_rename),
            initial = target.name,
            onDismiss = { renameFile = null },
            onConfirm = {
                vm.renameFile(target, it)
                renameFile = null
            },
        )
    }
    deleteFolder?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.confirm_delete_title),
            body = stringResource(R.string.confirm_delete_folder, target.name),
            onDismiss = { deleteFolder = null },
            onConfirm = {
                vm.deleteFolder(target)
                deleteFolder = null
            },
        )
    }
    deleteFile?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.confirm_delete_title),
            body = stringResource(R.string.confirm_delete_file, target.name),
            onDismiss = { deleteFile = null },
            onConfirm = {
                vm.deleteFile(target)
                deleteFile = null
            },
        )
    }
}

@Composable
private fun Breadcrumbs(crumbs: List<Folder>, onRoot: () -> Unit, onOpen: (Folder) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = UiAlignment.CenterVertically,
    ) {
        TextButton(onClick = onRoot) { Text(stringResource(R.string.cloud_root)) }
        crumbs.forEach { crumb ->
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { onOpen(crumb) }) { Text(crumb.name) }
        }
    }
}

@Composable
private fun TransferBanner(t: Transfer) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            val label = if (t.upload) R.string.transfer_upload else R.string.transfer_download
            Text(
                stringResource(label, t.name, t.index, t.count),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            if (t.total > 0) {
                LinearProgressIndicator(
                    progress = { (t.done.toFloat() / t.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${formatSize(t.done)} / ${formatSize(t.total)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun FolderRow(folder: Folder, modifier: Modifier, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        modifier = modifier.clickable(onClick = onOpen),
        leadingContent = {
            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = null)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_rename)) },
                        onClick = {
                            menu = false
                            onRename()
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
private fun FileRow(
    file: CloudFile,
    modifier: Modifier,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val date = remember(file.createdAt) {
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(file.createdAt))
    }
    ListItem(
        modifier = modifier.clickable(onClick = onOpen),
        leadingContent = { CloudThumb(file, Modifier.size(44.dp)) },
        headlineContent = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("${formatSize(file.size)} · $date") },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = null)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_download)) },
                        onClick = {
                            menu = false
                            onDownload()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_rename)) },
                        onClick = {
                            menu = false
                            onRename()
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

package com.example.ui.screens

import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.media.ExplorerBreadcrumb
import com.example.media.ExplorerCategory
import com.example.media.PhoneExplorerEntry
import com.example.ui.components.EmptyArtworkState
import com.example.ui.components.NineDmIcons
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDate
import com.example.ui.viewmodel.PhoneExplorerUiState

@Composable
fun PhoneFilesExplorerTab(
    state: PhoneExplorerUiState,
    compactUi: Boolean,
    onConnectRoot: (Uri) -> Unit,
    onDisconnectRoot: (ExplorerBreadcrumb) -> Unit,
    onOpenRoot: (ExplorerBreadcrumb) -> Unit,
    onOpenFolder: (PhoneExplorerEntry) -> Unit,
    onClickBreadcrumb: (Int) -> Unit,
    onNavigateUp: () -> Boolean,
    onReload: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRename: (PhoneExplorerEntry, String) -> Unit,
    onDeleteMultiple: (List<PhoneExplorerEntry>) -> Unit,
    onCompressZip: (List<PhoneExplorerEntry>, String) -> Unit,
    onOpenEntry: (PhoneExplorerEntry) -> Unit,
    onShareEntry: (PhoneExplorerEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = state.breadcrumbs.size > 1) {
        onNavigateUp()
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onConnectRoot(uri)
    }

    val initialRootUri = remember {
        Uri.parse("content://com.android.externalstorage.documents/document/primary%3A")
    }

    val diskStats = remember {
        runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            val total = stat.totalBytes
            val free = stat.availableBytes
            (total - free).coerceAtLeast(0L) to total.coerceAtLeast(1L)
        }.getOrDefault(0L to 1L)
    }

    var searchQuery by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(ExplorerCategory.ALL) }
    var selectedUris by remember { mutableStateOf(setOf<String>()) }
    val inSelection = selectedUris.isNotEmpty()

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PhoneExplorerEntry?>(null) }
    var zipTargets by remember { mutableStateOf<List<PhoneExplorerEntry>?>(null) }
    var deleteTargets by remember { mutableStateOf<List<PhoneExplorerEntry>?>(null) }

    val displayed = remember(state.entries, searchQuery, category) {
        val q = searchQuery.trim().lowercase()
        state.entries.filter { e ->
            val matchCat = category == ExplorerCategory.ALL || e.isDirectory || e.category == category
            val matchSearch = q.isBlank() || e.name.lowercase().contains(q)
            matchCat && matchSearch
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Storage Space Summary + Quick Root Grant
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                val (used, total) = diskStats
                val ratio = (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(NineDmIcons.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Text("Armazenamento Interno", style = MaterialTheme.typography.labelLarge)
                    }
                    Text(
                        text = "${formatBytes(used)} / ${formatBytes(total)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                )
            }
        }

        // Connected storage roots + actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(onClick = { folderPicker.launch(initialRootUri) }) {
                Icon(NineDmIcons.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (state.roots.isEmpty()) "Liberar Armazenamento" else "Adicionar Pasta")
            }

            state.roots.forEach { root ->
                val isCurrentRoot = state.breadcrumbs.firstOrNull()?.uriString == root.uriString
                InputChip(
                    selected = isCurrentRoot,
                    onClick = { onOpenRoot(root) },
                    label = { Text(root.title) },
                    leadingIcon = { Icon(NineDmIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    trailingIcon = {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remover",
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onDisconnectRoot(root) }
                        )
                    }
                )
            }
        }

        if (state.roots.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyArtworkState(
                    title = "Acesso ao armazenamento do celular",
                    subtitle = "Conceda acesso às pastas do celular para gerenciar vídeos, imagens, músicas, documentos e ZIPs.",
                    icon = NineDmIcons.Folder,
                    action = {
                        Button(onClick = { folderPicker.launch(initialRootUri) }) {
                            Icon(NineDmIcons.CreateNewFolder, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Conceder Permissão de Pasta")
                        }
                    }
                )
            }
        } else {
            // Breadcrumbs + folder toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.breadcrumbs.size > 1) {
                    IconButton(onClick = { onNavigateUp() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar pasta", modifier = Modifier.size(18.dp))
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.breadcrumbs.forEachIndexed { idx, crumb ->
                        if (idx > 0) {
                            Icon(NineDmIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            text = crumb.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (idx == state.breadcrumbs.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clickable { onClickBreadcrumb(idx) }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
                IconButton(onClick = { showNewFolderDialog = true }, modifier = Modifier.size(34.dp)) {
                    Icon(NineDmIcons.CreateNewFolder, contentDescription = "Nova pasta", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onReload, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar", modifier = Modifier.size(18.dp))
                }
            }

            if (inSelection) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedUris = emptySet() }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancelar")
                            }
                            Text("${selectedUris.size}", style = MaterialTheme.typography.titleMedium)
                        }
                        Row {
                            IconButton(onClick = {
                                val chosen = state.entries.filter { it.uriString in selectedUris }
                                zipTargets = chosen
                            }) {
                                Icon(NineDmIcons.FolderZip, contentDescription = "Compactar em ZIP")
                            }
                            IconButton(onClick = {
                                val chosen = state.entries.filter { it.uriString in selectedUris }
                                deleteTargets = chosen
                            }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filtrar nesta pasta…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Limpar", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ExplorerCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            if (state.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (displayed.isEmpty() && !state.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = state.error ?: "Pasta vazia",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compactUi) 5.dp else 8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(displayed, key = { it.uriString }) { entry ->
                        val isSelected = entry.uriString in selectedUris
                        ExplorerEntryRow(
                            entry = entry,
                            compact = compactUi,
                            isSelected = isSelected,
                            onTap = {
                                if (inSelection) {
                                    selectedUris = if (isSelected) selectedUris - entry.uriString else selectedUris + entry.uriString
                                } else if (entry.isDirectory) {
                                    onOpenFolder(entry)
                                } else {
                                    onOpenEntry(entry)
                                }
                            },
                            onLongPress = {
                                selectedUris = selectedUris + entry.uriString
                            },
                            onRename = { renameTarget = entry },
                            onShare = { onShareEntry(entry) },
                            onZip = { zipTargets = listOf(entry) },
                            onDelete = { deleteTargets = listOf(entry) }
                        )
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Nova Pasta") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Nome da pasta") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreateFolder(name)
                        showNewFolderDialog = false
                    },
                    enabled = name.isNotBlank()
                ) { Text("Criar") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancelar") }
            }
        )
    }

    renameTarget?.let { target ->
        var text by remember(target.uriString) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renomear") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(target, text)
                        renameTarget = null
                    },
                    enabled = text.isNotBlank()
                ) { Text("Salvar") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancelar") }
            }
        )
    }

    zipTargets?.let { list ->
        var archiveName by remember { mutableStateOf("pacote_9dm") }
        AlertDialog(
            onDismissRequest = { zipTargets = null },
            title = { Text("Compactar em ZIP") },
            text = {
                OutlinedTextField(
                    value = archiveName,
                    onValueChange = { archiveName = it },
                    label = { Text("Nome do arquivo .zip") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCompressZip(list, archiveName)
                        zipTargets = null
                        selectedUris = emptySet()
                    },
                    enabled = archiveName.isNotBlank()
                ) { Text("Compactar") }
            },
            dismissButton = {
                TextButton(onClick = { zipTargets = null }) { Text("Cancelar") }
            }
        )
    }

    deleteTargets?.let { list ->
        AlertDialog(
            onDismissRequest = { deleteTargets = null },
            title = { Text("Excluir ${list.size} item(ns)?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteMultiple(list)
                    deleteTargets = null
                    selectedUris = emptySet()
                }) { Text("Excluir", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargets = null }) { Text("Cancelar") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerEntryRow(
    entry: PhoneExplorerEntry,
    compact: Boolean,
    isSelected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onZip: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    val icon = when {
        entry.isDirectory -> NineDmIcons.Folder
        entry.category == ExplorerCategory.VIDEO -> NineDmIcons.VideoFile
        entry.category == ExplorerCategory.AUDIO -> NineDmIcons.AudioFile
        entry.category == ExplorerCategory.IMAGE -> NineDmIcons.Image
        entry.category == ExplorerCategory.ARCHIVE -> NineDmIcons.FolderZip
        entry.category == ExplorerCategory.DOCS -> NineDmIcons.Description
        else -> NineDmIcons.InsertDriveFile
    }
    val tint = when {
        entry.isDirectory -> MaterialTheme.colorScheme.primary
        entry.category == ExplorerCategory.VIDEO -> MaterialTheme.colorScheme.primary
        entry.category == ExplorerCategory.AUDIO -> MaterialTheme.colorScheme.tertiary
        entry.category == ExplorerCategory.ARCHIVE -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = if (compact) 7.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!isSelected && entry.category == ExplorerCategory.IMAGE && !entry.isDirectory) {
                AsyncImage(
                    model = Uri.parse(entry.uriString),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else tint,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = if (entry.isDirectory) {
                    "Pasta"
                } else {
                    "${formatBytes(entry.sizeBytes)} • ${formatDate(entry.lastModified)}"
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (entry.isDirectory) {
                Icon(NineDmIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Ações", modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Abrir") },
                            leadingIcon = { Icon(NineDmIcons.OpenInNew, contentDescription = null) },
                            onClick = { menuOpen = false; onTap() }
                        )
                        DropdownMenuItem(
                            text = { Text("Compartilhar") },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = { menuOpen = false; onShare() }
                        )
                        DropdownMenuItem(
                            text = { Text("Compactar (.zip)") },
                            leadingIcon = { Icon(NineDmIcons.FolderZip, contentDescription = null) },
                            onClick = { menuOpen = false; onZip() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Renomear") },
                        leadingIcon = { Icon(NineDmIcons.DriveFileRenameOutline, contentDescription = null) },
                        onClick = { menuOpen = false; onRename() }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Excluir", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

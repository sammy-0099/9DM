package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadFormat
import com.example.media.DeviceMediaRepository
import com.example.ui.components.EmptyArtworkState
import com.example.ui.components.FormatBadge
import com.example.ui.components.MediaThumbnailBox
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDate
import com.example.ui.components.formatDuration
import java.io.File

private enum class FileFilter(val label: String) {
    ALL("Todos"),
    MP4("Vídeos MP4"),
    HLS("Streams HLS"),
    AUDIO("Áudios")
}

private enum class FileSort(val label: String) {
    RECENT("Mais recentes"),
    NAME("Nome A–Z"),
    SIZE("Maior tamanho")
}

@Composable
fun FilesScreen(
    files: List<DownloadEntity>,
    isGridView: Boolean,
    hlsExportProgress: Int?,
    deviceMediaRepo: DeviceMediaRepository,
    onToggleGridView: (Boolean) -> Unit,
    onPlay: (DownloadEntity) -> Unit,
    onRename: (DownloadEntity, String) -> Unit,
    onShare: (DownloadEntity) -> Unit,
    onExportToDownloads: (DownloadEntity) -> Unit,
    onDelete: (DownloadEntity) -> Unit,
    onDeleteMultiple: (List<DownloadEntity>) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(FileFilter.ALL) }
    var sort by remember { mutableStateOf(FileSort.RECENT) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    val inSelectionMode = selectedIds.isNotEmpty()

    var renameTarget by remember { mutableStateOf<DownloadEntity?>(null) }
    var detailsTarget by remember { mutableStateOf<DownloadEntity?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<DownloadEntity?>(null) }

    val displayedFiles = remember(files, searchQuery, filter, sort) {
        val q = searchQuery.trim().lowercase()
        files.filter { item ->
            val matchesFilter = when (filter) {
                FileFilter.ALL -> true
                FileFilter.MP4 -> item.format == DownloadFormat.MP4
                FileFilter.HLS -> item.format == DownloadFormat.HLS_M3U8
                FileFilter.AUDIO -> item.format == DownloadFormat.AUDIO
            }
            val matchesSearch = q.isBlank() || item.title.lowercase().contains(q)
            matchesFilter && matchesSearch
        }.let { list ->
            when (sort) {
                FileSort.RECENT -> list.sortedByDescending { it.completedAt ?: it.createdAt }
                FileSort.NAME -> list.sortedBy { it.title.lowercase() }
                FileSort.SIZE -> list.sortedByDescending { it.downloadedBytes }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))

        if (inSelectionMode) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cancelar seleção")
                        }
                        Text(
                            text = "${selectedIds.size} selecionado(s)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Row {
                        IconButton(onClick = {
                            selectedIds = if (selectedIds.size == displayedFiles.size) {
                                emptySet()
                            } else {
                                displayedFiles.map { it.id }.toSet()
                            }
                        }) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = "Selecionar todos")
                        }
                        IconButton(onClick = {
                            val toDelete = files.filter { it.id in selectedIds }
                            onDeleteMultiple(toDelete)
                            selectedIds = emptySet()
                        }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Excluir selecionados",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Buscar arquivos salvos…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Limpar busca")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("files_search_input")
                )

                Box {
                    IconButton(onClick = { sortMenuExpanded = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Ordenar arquivos")
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        FileSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.label,
                                        fontWeight = if (sort == option) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    sort = option
                                    sortMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                IconButton(onClick = { onToggleGridView(!isGridView) }) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = if (isGridView) "Ver em lista" else "Ver em grade"
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FileFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) }
                )
            }
        }

        if (hlsExportProgress != null) {
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Convertendo stream HLS para MP4… $hlsExportProgress%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (hlsExportProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (displayedFiles.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyArtworkState(
                    title = if (files.isEmpty()) "Sua biblioteca está vazia" else "Nenhum arquivo encontrado",
                    subtitle = if (files.isEmpty()) {
                        "Os downloads concluídos aparecem aqui para você assistir, renomear, exportar ou compartilhar."
                    } else {
                        "Tente buscar outro termo ou mudar o filtro."
                    },
                    icon = Icons.Rounded.FolderOpen
                )
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(displayedFiles, key = { it.id }) { item ->
                    SavedFileGridCard(
                        item = item,
                        isSelected = item.id in selectedIds,
                        deviceMediaRepo = deviceMediaRepo,
                        onTap = {
                            if (inSelectionMode) {
                                selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                            } else {
                                onPlay(item)
                            }
                        },
                        onLongPress = {
                            selectedIds = selectedIds + item.id
                        },
                        onRename = { renameTarget = item },
                        onShare = { onShare(item) },
                        onExport = { onExportToDownloads(item) },
                        onDetails = { detailsTarget = item },
                        onDelete = { deleteConfirmTarget = item }
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(displayedFiles, key = { it.id }) { item ->
                    SavedFileListCard(
                        item = item,
                        isSelected = item.id in selectedIds,
                        deviceMediaRepo = deviceMediaRepo,
                        onTap = {
                            if (inSelectionMode) {
                                selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                            } else {
                                onPlay(item)
                            }
                        },
                        onLongPress = {
                            selectedIds = selectedIds + item.id
                        },
                        onRename = { renameTarget = item },
                        onShare = { onShare(item) },
                        onExport = { onExportToDownloads(item) },
                        onDetails = { detailsTarget = item },
                        onDelete = { deleteConfirmTarget = item }
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        RenameFileDialog(
            currentTitle = target.title,
            onConfirm = { newName ->
                onRename(target, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    detailsTarget?.let { target ->
        FileDetailsDialog(
            item = target,
            onDismiss = { detailsTarget = null }
        )
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Excluir arquivo?") },
            text = { Text("Remover \"${target.title}\" do armazenamento do 9DM?") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(target)
                    deleteConfirmTarget = null
                }) {
                    Text("Excluir", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedFileListCard(
    item: DownloadEntity,
    isSelected: Boolean,
    deviceMediaRepo: DeviceMediaRepository,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val thumbUri = item.localFilePath?.let { File(it).toURI().toString() }

    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(64.dp)) {
                MediaThumbnailBox(
                    uriString = thumbUri,
                    isVideo = item.format != DownloadFormat.AUDIO,
                    deviceMediaRepo = deviceMediaRepo,
                    modifier = Modifier.fillMaxSize()
                )
                if (isSelected) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(20.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(2.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                FormatBadge(format = item.format, qualityLabel = item.qualityLabel)
                val durStr = if (item.durationMs > 0L) " • ${formatDuration(item.durationMs)}" else ""
                Text(
                    text = "${formatBytes(item.downloadedBytes)}$durStr",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onTap) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "Reproduzir",
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Opções do arquivo")
                }
                FileActionsMenu(
                    expanded = menuExpanded,
                    isHls = item.format == DownloadFormat.HLS_M3U8,
                    onDismiss = { menuExpanded = false },
                    onPlay = onTap,
                    onRename = onRename,
                    onExport = onExport,
                    onShare = onShare,
                    onDetails = onDetails,
                    onDelete = onDelete
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedFileGridCard(
    item: DownloadEntity,
    isSelected: Boolean,
    deviceMediaRepo: DeviceMediaRepository,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val thumbUri = item.localFilePath?.let { File(it).toURI().toString() }

    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
            ) {
                MediaThumbnailBox(
                    uriString = thumbUri,
                    isVideo = item.format != DownloadFormat.AUDIO,
                    deviceMediaRepo = deviceMediaRepo,
                    modifier = Modifier.fillMaxSize()
                )
                if (item.durationMs > 0L) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = formatDuration(item.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatBytes(item.downloadedBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Opções")
                    }
                    FileActionsMenu(
                        expanded = menuExpanded,
                        isHls = item.format == DownloadFormat.HLS_M3U8,
                        onDismiss = { menuExpanded = false },
                        onPlay = onTap,
                        onRename = onRename,
                        onExport = onExport,
                        onShare = onShare,
                        onDetails = onDetails,
                        onDelete = onDelete
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            FormatBadge(format = item.format, qualityLabel = item.qualityLabel)
        }
    }
}

@Composable
private fun FileActionsMenu(
    expanded: Boolean,
    isHls: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Reproduzir") },
            leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
            onClick = { onDismiss(); onPlay() }
        )
        DropdownMenuItem(
            text = { Text("Renomear") },
            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
            onClick = { onDismiss(); onRename() }
        )
        DropdownMenuItem(
            text = { Text(if (isHls) "Converter para MP4" else "Salvar em Downloads") },
            leadingIcon = { Icon(Icons.Rounded.DownloadForOffline, contentDescription = null) },
            onClick = { onDismiss(); onExport() }
        )
        if (!isHls) {
            DropdownMenuItem(
                text = { Text("Compartilhar") },
                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                onClick = { onDismiss(); onShare() }
            )
        }
        DropdownMenuItem(
            text = { Text("Detalhes") },
            leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
            onClick = { onDismiss(); onDetails() }
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Excluir", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
                Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            },
            onClick = { onDismiss(); onDelete() }
        )
    }
}

@Composable
private fun RenameFileDialog(
    currentTitle: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(currentTitle) { mutableStateOf(currentTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renomear arquivo") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("Novo nome") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun FileDetailsDialog(
    item: DownloadEntity,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Detalhes do arquivo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow("Nome", item.title)
                DetailRow("Formato", "${item.format.name} (${item.qualityLabel.ifBlank { "Padrão" }})")
                DetailRow("Tamanho", formatBytes(item.downloadedBytes))
                if (item.durationMs > 0L) DetailRow("Duração", formatDuration(item.durationMs))
                DetailRow("Concluído em", formatDate(item.completedAt ?: item.createdAt))
                DetailRow("Local", item.localFilePath ?: "Cache Offline HLS 9DM")
                DetailRow("URL", item.url)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Fechar") }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

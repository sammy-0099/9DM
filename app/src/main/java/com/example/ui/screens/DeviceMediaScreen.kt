package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.ConnectedFolderEntity
import com.example.data.db.LocalMediaEntity
import com.example.media.DeviceMediaRepository
import com.example.ui.components.EmptyArtworkState
import com.example.ui.components.MediaThumbnailBox
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDuration

@Composable
fun DeviceMediaScreen(
    audioList: List<LocalMediaEntity>,
    videoList: List<LocalMediaEntity>,
    connectedFolders: List<ConnectedFolderEntity>,
    currentPlayingUri: String?,
    isPlaying: Boolean,
    isScanning: Boolean,
    deviceMediaRepo: DeviceMediaRepository,
    onConnectFolder: (android.net.Uri) -> Unit,
    onRescanFolders: () -> Unit,
    onRemoveFolder: (ConnectedFolderEntity) -> Unit,
    onImportPickedUris: (List<android.net.Uri>, String) -> Unit,
    onPlayAudioQueue: (List<LocalMediaEntity>, Int) -> Unit,
    onPlayVideo: (LocalMediaEntity) -> Unit,
    onRemoveMedia: (LocalMediaEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Músicas, 1 = Vídeos
    var searchQuery by remember { mutableStateOf("") }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onConnectFolder(uri)
    }

    val videoPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(25)
    ) { uris ->
        if (uris.isNotEmpty()) onImportPickedUris(uris, "Galeria")
    }

    val openFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onImportPickedUris(uris, "Arquivos")
    }

    val filteredAudio = remember(audioList, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) audioList else audioList.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
    }

    val filteredVideos = remember(videoList, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) videoList else videoList.filter {
            it.title.lowercase().contains(q) || it.folderName.lowercase().contains(q)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = { Icon(Icons.Rounded.MusicNote, contentDescription = null) },
                modifier = Modifier.testTag("device_tab_music")
            ) {
                Text("Músicas (${audioList.size})")
            }
            SegmentedButton(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                modifier = Modifier.testTag("device_tab_videos")
            ) {
                Text("Vídeos (${videoList.size})")
            }
        }

        Spacer(Modifier.height(10.dp))

        // Zero-permission Import Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = { folderPickerLauncher.launch(null) },
                modifier = Modifier.testTag("connect_folder_button")
            ) {
                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Conectar Pasta")
            }

            OutlinedButton(
                onClick = {
                    videoPhotoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                },
                modifier = Modifier.testTag("gallery_videos_button")
            ) {
                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Galeria")
            }

            OutlinedButton(
                onClick = { openFilesLauncher.launch(arrayOf("audio/*", "video/*")) },
                modifier = Modifier.testTag("pick_audio_video_button")
            ) {
                Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Abrir Arquivos")
            }

            if (connectedFolders.isNotEmpty()) {
                IconButton(onClick = onRescanFolders) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reescanear pastas")
                }
            }
        }

        if (connectedFolders.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                connectedFolders.forEach { folder ->
                    InputChip(
                        selected = true,
                        onClick = onRescanFolders,
                        label = { Text("${folder.displayName} (${folder.itemCount})") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Desconectar pasta",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onRemoveFolder(folder) }
                            )
                        }
                    )
                }
            }
        }

        if (isScanning) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if ((selectedTab == 0 && audioList.isNotEmpty()) || (selectedTab == 1 && videoList.isNotEmpty())) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(if (selectedTab == 0) "Buscar música ou artista…" else "Buscar vídeo do celular…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Limpar")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(8.dp))

        if (selectedTab == 0) {
            if (filteredAudio.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyArtworkState(
                        title = "Nenhuma música adicionada",
                        subtitle = "Conecte sua pasta Music ou Download para listar todas as músicas e ouvir no player com controles em segundo plano.",
                        icon = Icons.Rounded.LibraryMusic,
                        action = {
                            Button(
                                onClick = { folderPickerLauncher.launch(null) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Conectar Pasta de Músicas")
                            }
                        }
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onPlayAudioQueue(filteredAudio, 0) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Tocar Tudo")
                            }
                            FilledTonalButton(
                                onClick = {
                                    val shuffled = filteredAudio.shuffled()
                                    onPlayAudioQueue(shuffled, 0)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Aleatório")
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }

                    itemsIndexed(filteredAudio, key = { _, item -> item.uriString }) { idx, song ->
                        val active = song.uriString == currentPlayingUri
                        Surface(
                            color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlayAudioQueue(filteredAudio, idx) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MediaThumbnailBox(
                                    uriString = song.uriString,
                                    isVideo = false,
                                    deviceMediaRepo = deviceMediaRepo,
                                    modifier = Modifier.size(52.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${song.artist} • ${formatDuration(song.durationMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (active && isPlaying) {
                                    Icon(
                                        Icons.Rounded.Equalizer,
                                        contentDescription = "Tocando",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 4.dp)
                                    )
                                }
                                IconButton(onClick = { onRemoveMedia(song) }) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Remover da lista",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (filteredVideos.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyArtworkState(
                        title = "Nenhum vídeo do celular",
                        subtitle = "Importe vídeos diretamente da Galeria ou conecte uma pasta do aparelho para reproduzir no player 9DM.",
                        icon = Icons.Rounded.VideoLibrary,
                        action = {
                            Button(
                                onClick = {
                                    videoPhotoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Importar da Galeria")
                            }
                        }
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(filteredVideos, key = { _, item -> item.uriString }) { _, video ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlayVideo(video) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MediaThumbnailBox(
                                    uriString = video.uriString,
                                    isVideo = true,
                                    deviceMediaRepo = deviceMediaRepo,
                                    modifier = Modifier.size(width = 96.dp, height = 60.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = video.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    val sizeStr = if (video.sizeBytes > 0L) " • ${formatBytes(video.sizeBytes)}" else ""
                                    Text(
                                        text = "${formatDuration(video.durationMs)}$sizeStr • ${video.folderName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onPlayVideo(video) }) {
                                    Icon(
                                        Icons.Rounded.PlayArrow,
                                        contentDescription = "Assistir vídeo",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

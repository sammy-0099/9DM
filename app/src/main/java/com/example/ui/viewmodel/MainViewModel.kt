package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NineDmApplication
import com.example.data.db.ConnectedFolderEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.LocalMediaEntity
import com.example.data.prefs.AppSettings
import com.example.data.prefs.ThemeMode
import com.example.download.ExportState
import com.example.download.HlsQualityVariant
import com.example.download.StreamInspectionResult
import com.example.download.StreamInspector
import com.example.player.PlaybackUiState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

sealed class LinkInspectionUiState {
    data object Idle : LinkInspectionUiState()
    data object Loading : LinkInspectionUiState()
    data class Ready(val result: StreamInspectionResult) : LinkInspectionUiState()
    data class Error(val message: String) : LinkInspectionUiState()
}

data class StorageStats(
    val directBytes: Long = 0L,
    val hlsCacheBytes: Long = 0L
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as NineDmApplication).container
    private val downloadRepo = container.downloadRepository
    val deviceMediaRepo = container.deviceMediaRepository
    private val settingsRepo = container.settingsRepository
    val playerManager = container.playerControllerManager

    val allDownloads: StateFlow<List<DownloadEntity>> = downloadRepo.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val completedDownloads: StateFlow<List<DownloadEntity>> = downloadRepo.completedDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val deviceAudio: StateFlow<List<LocalMediaEntity>> = deviceMediaRepo.deviceAudio
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val deviceVideos: StateFlow<List<LocalMediaEntity>> = deviceMediaRepo.deviceVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connectedFolders: StateFlow<List<ConnectedFolderEntity>> = deviceMediaRepo.connectedFolders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val playbackState: StateFlow<PlaybackUiState> = playerManager.uiState

    private val _inspectionState = MutableStateFlow<LinkInspectionUiState>(LinkInspectionUiState.Idle)
    val inspectionState: StateFlow<LinkInspectionUiState> = _inspectionState.asStateFlow()

    private val _hlsExportProgress = MutableStateFlow<Int?>(null)
    val hlsExportProgress: StateFlow<Int?> = _hlsExportProgress.asStateFlow()

    private val _storageStats = MutableStateFlow(StorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _isScanningMedia = MutableStateFlow(false)
    val isScanningMedia: StateFlow<Boolean> = _isScanningMedia.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            settings.collect { s ->
                downloadRepo.applySettings(s.wifiOnly, s.maxParallelDownloads)
            }
        }
        refreshStorageStats()
    }

    fun inspectUrl(
        url: String,
        userAgent: String = StreamInspector.DEFAULT_USER_AGENT,
        referer: String = ""
    ) {
        viewModelScope.launch {
            _inspectionState.value = LinkInspectionUiState.Loading
            val res = downloadRepo.inspectUrl(url, userAgent, referer)
            _inspectionState.value = res.fold(
                onSuccess = { LinkInspectionUiState.Ready(it) },
                onFailure = { LinkInspectionUiState.Error(it.localizedMessage ?: "Não foi possível analisar a URL") }
            )
        }
    }

    fun resetInspection() {
        _inspectionState.value = LinkInspectionUiState.Idle
    }

    fun startDownload(
        inspection: StreamInspectionResult,
        customTitle: String,
        selectedVariant: HlsQualityVariant?
    ) {
        viewModelScope.launch {
            runCatching {
                downloadRepo.enqueueDownload(inspection, customTitle, selectedVariant)
            }.onSuccess {
                _inspectionState.value = LinkInspectionUiState.Idle
                _messages.tryEmit("Download adicionado à fila: ${customTitle.ifBlank { inspection.suggestedTitle }}")
                refreshStorageStats()
            }.onFailure {
                _messages.tryEmit("Erro ao iniciar download: ${it.localizedMessage}")
            }
        }
    }

    fun pauseDownload(item: DownloadEntity) {
        viewModelScope.launch { downloadRepo.pauseDownload(item) }
    }

    fun resumeDownload(item: DownloadEntity) {
        viewModelScope.launch { downloadRepo.resumeDownload(item) }
    }

    fun retryDownload(item: DownloadEntity) {
        viewModelScope.launch { downloadRepo.retryDownload(item) }
    }

    fun deleteDownload(item: DownloadEntity) {
        viewModelScope.launch {
            downloadRepo.deleteDownload(item)
            refreshStorageStats()
            _messages.tryEmit("Arquivo removido")
        }
    }

    fun deleteMultiple(items: List<DownloadEntity>) {
        viewModelScope.launch {
            downloadRepo.deleteMultiple(items)
            refreshStorageStats()
            _messages.tryEmit("${items.size} itens removidos")
        }
    }

    fun renameDownload(item: DownloadEntity, newTitle: String) {
        viewModelScope.launch {
            downloadRepo.renameDownload(item, newTitle)
            _messages.tryEmit("Renomeado para $newTitle")
        }
    }

    fun shareDownload(item: DownloadEntity) {
        val path = item.localFilePath
        if (path == null || !File(path).exists()) {
            _messages.tryEmit("Para compartilhar um stream HLS, exporte para MP4 primeiro")
            return
        }
        downloadRepo.mediaExporter.shareFile(File(path), item.mimeType)
    }

    fun exportToPublicDownloads(item: DownloadEntity) {
        viewModelScope.launch {
            if (item.format == com.example.data.db.DownloadFormat.HLS_M3U8) {
                exportHlsToMp4(item)
            } else {
                val res = downloadRepo.mediaExporter.exportDirectFileToPublicDownloads(item)
                res.onSuccess { msg -> _messages.tryEmit(msg) }
                    .onFailure { err -> _messages.tryEmit("Erro ao exportar: ${err.localizedMessage}") }
            }
        }
    }

    fun exportHlsToMp4(item: DownloadEntity) {
        viewModelScope.launch {
            _hlsExportProgress.value = 0
            val outDir = container.directDownloadManager.downloadsDir
            downloadRepo.mediaExporter.exportHlsToMp4(item, outDir).collect { state ->
                when (state) {
                    is ExportState.InProgress -> _hlsExportProgress.value = state.progressPercent
                    is ExportState.Success -> {
                        _hlsExportProgress.value = null
                        state.outputFile?.let { file ->
                            downloadRepo.registerExportedMp4(file, item.title)
                        }
                        refreshStorageStats()
                        _messages.tryEmit(state.message)
                    }
                    is ExportState.Error -> {
                        _hlsExportProgress.value = null
                        _messages.tryEmit(state.message)
                    }
                }
            }
        }
    }

    fun connectDeviceFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanningMedia.value = true
            val res = deviceMediaRepo.connectAndScanFolder(treeUri)
            _isScanningMedia.value = false
            res.onSuccess { count ->
                _messages.tryEmit("$count arquivos de mídia indexados")
            }.onFailure { err ->
                _messages.tryEmit("Erro ao ler pasta: ${err.localizedMessage}")
            }
        }
    }

    fun rescanFolders() {
        viewModelScope.launch {
            _isScanningMedia.value = true
            val total = deviceMediaRepo.rescanAllFolders()
            _isScanningMedia.value = false
            _messages.tryEmit("Biblioteca atualizada: $total itens")
        }
    }

    fun removeFolder(folder: ConnectedFolderEntity) {
        viewModelScope.launch {
            deviceMediaRepo.removeConnectedFolder(folder)
            _messages.tryEmit("Pasta desconectada")
        }
    }

    fun importPickedMedia(uris: List<Uri>, sourceLabel: String) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanningMedia.value = true
            val added = deviceMediaRepo.importPickedUris(uris, sourceLabel)
            _isScanningMedia.value = false
            _messages.tryEmit("$added arquivo(s) importado(s)")
        }
    }

    fun removeDeviceMedia(item: LocalMediaEntity) {
        viewModelScope.launch {
            deviceMediaRepo.removeMediaItem(item.uriString)
        }
    }

    fun playDownload(item: DownloadEntity) {
        playerManager.playDownload(item)
    }

    fun playAudioQueue(items: List<LocalMediaEntity>, startIndex: Int) {
        playerManager.playLocalMediaQueue(items, startIndex)
    }

    fun playVideoItem(item: LocalMediaEntity) {
        playerManager.playLocalMediaQueue(listOf(item), 0)
    }

    fun playExternalUri(uri: Uri, title: String, isVideo: Boolean) {
        playerManager.playExternalUri(uri, title, isVideo)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setWifiOnly(enabled) }
    }

    fun setMaxParallel(count: Int) {
        viewModelScope.launch { settingsRepo.setMaxParallelDownloads(count) }
    }

    fun setFilesGridView(grid: Boolean) {
        viewModelScope.launch { settingsRepo.setFilesGridView(grid) }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            val (direct, hls) = downloadRepo.getStorageBreakdown()
            _storageStats.value = StorageStats(direct, hls)
        }
    }
}

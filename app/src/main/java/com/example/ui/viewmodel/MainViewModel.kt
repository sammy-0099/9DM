package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NineDmApplication
import com.example.data.db.ConnectedFolderEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadFormat
import com.example.data.db.LocalMediaEntity
import com.example.data.prefs.AccentPreset
import com.example.data.prefs.AppSettings
import com.example.data.prefs.ThemeMode
import com.example.download.ExportState
import com.example.download.HlsQualityVariant
import com.example.download.StreamInspectionResult
import com.example.download.StreamInspector
import com.example.download.ZipArchiveHelper
import com.example.media.ExplorerBreadcrumb
import com.example.media.PhoneExplorerEntry
import com.example.player.EqPreset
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

data class PhoneExplorerUiState(
    val roots: List<ExplorerBreadcrumb> = emptyList(),
    val breadcrumbs: List<ExplorerBreadcrumb> = emptyList(),
    val entries: List<PhoneExplorerEntry> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as NineDmApplication).container
    private val downloadRepo = container.downloadRepository
    val deviceMediaRepo = container.deviceMediaRepository
    private val explorerRepo = container.phoneFileExplorerRepository
    private val settingsRepo = container.settingsRepository
    val playerManager = container.playerControllerManager
    val adMobManager = container.adMobManager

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

    private val _explorerState = MutableStateFlow(PhoneExplorerUiState())
    val explorerState: StateFlow<PhoneExplorerUiState> = _explorerState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            settings.collect { s ->
                downloadRepo.applySettings(s.wifiOnly, s.maxParallelDownloads)
            }
        }
        refreshStorageStats()
        refreshExplorerRoots()
    }

    fun inspectUrl(
        url: String,
        userAgent: String = StreamInspector.DEFAULT_USER_AGENT,
        referer: String = "",
        cookies: String = ""
    ) {
        viewModelScope.launch {
            _inspectionState.value = LinkInspectionUiState.Loading
            val res = downloadRepo.inspectUrl(url, userAgent, referer, cookies)
            _inspectionState.value = res.fold(
                onSuccess = { LinkInspectionUiState.Ready(it) },
                onFailure = { LinkInspectionUiState.Error(it.localizedMessage ?: "Erro ao analisar URL") }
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
                _messages.tryEmit("Na fila: ${customTitle.ifBlank { inspection.suggestedTitle }}")
                refreshStorageStats()
            }.onFailure {
                _messages.tryEmit("Erro: ${it.localizedMessage}")
            }
        }
    }

    fun enqueueBatchUrls(rawMultiline: String) {
        val urls = rawMultiline.lines()
            .map { it.trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinct()
        if (urls.isEmpty()) {
            _messages.tryEmit("Nenhum link válido encontrado")
            return
        }
        viewModelScope.launch {
            var count = 0
            for (url in urls) {
                downloadRepo.inspectUrl(url).onSuccess { info ->
                    downloadRepo.enqueueDownload(info, info.suggestedTitle, info.hlsVariants.firstOrNull())
                    count++
                }
            }
            _messages.tryEmit("$count download(s) adicionado(s)")
            refreshStorageStats()
        }
    }

    fun pauseDownload(item: DownloadEntity) {
        viewModelScope.launch { downloadRepo.pauseDownload(item) }
    }

    fun resumeDownload(item: DownloadEntity) {
        viewModelScope.launch { downloadRepo.resumeDownload(item) }
    }

    fun pauseAllActive() {
        viewModelScope.launch { downloadRepo.pauseAllActive(allDownloads.value) }
    }

    fun resumeAllPaused() {
        viewModelScope.launch { downloadRepo.resumeAllPaused(allDownloads.value) }
    }

    fun retryDownload(item: DownloadEntity) {
        viewModelScope.launch { downloadRepo.retryDownload(item) }
    }

    fun deleteDownload(item: DownloadEntity) {
        viewModelScope.launch {
            downloadRepo.deleteDownload(item)
            refreshStorageStats()
            _messages.tryEmit("Removido")
        }
    }

    fun deleteMultiple(items: List<DownloadEntity>) {
        viewModelScope.launch {
            downloadRepo.deleteMultiple(items)
            refreshStorageStats()
            _messages.tryEmit("${items.size} removidos")
        }
    }

    fun renameDownload(item: DownloadEntity, newTitle: String) {
        viewModelScope.launch {
            downloadRepo.renameDownload(item, newTitle)
            _messages.tryEmit("Renomeado")
        }
    }

    fun compressDownloadsToZip(items: List<DownloadEntity>, archiveName: String) {
        viewModelScope.launch {
            val files = items.mapNotNull { it.localFilePath?.let(::File) }.filter { it.exists() }
            if (files.isEmpty()) {
                _messages.tryEmit("Somente arquivos MP4/Áudio locais podem ser compactados em ZIP")
                return@launch
            }
            ZipArchiveHelper.compressFilesToZip(
                files = files,
                outputDir = container.directDownloadManager.downloadsDir,
                archiveName = archiveName
            ).onSuccess { zipFile ->
                downloadRepo.registerExportedMp4(zipFile, zipFile.name)
                refreshStorageStats()
                _messages.tryEmit("ZIP criado: ${zipFile.name}")
            }.onFailure { err ->
                _messages.tryEmit("Erro ao compactar: ${err.localizedMessage}")
            }
        }
    }

    fun shareDownload(item: DownloadEntity) {
        val path = item.localFilePath
        if (path == null || !File(path).exists()) {
            _messages.tryEmit("Exporte o stream HLS para MP4 antes de compartilhar")
            return
        }
        downloadRepo.mediaExporter.shareFile(File(path), item.mimeType)
    }

    fun exportToPublicDownloads(item: DownloadEntity) {
        viewModelScope.launch {
            if (item.format == DownloadFormat.HLS_M3U8) {
                exportHlsToMp4(item)
            } else {
                downloadRepo.mediaExporter.exportDirectFileToPublicDownloads(item)
                    .onSuccess { msg -> _messages.tryEmit(msg) }
                    .onFailure { err -> _messages.tryEmit("Erro: ${err.localizedMessage}") }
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

    // Phone File Explorer
    fun refreshExplorerRoots() {
        val roots = explorerRepo.listPersistedRoots()
        val current = _explorerState.value
        _explorerState.value = current.copy(roots = roots)
        if (current.breadcrumbs.isEmpty() && roots.isNotEmpty()) {
            openExplorerRoot(roots.first())
        }
    }

    fun connectExplorerRoot(treeUri: Uri) {
        viewModelScope.launch {
            explorerRepo.connectRoot(treeUri).onSuccess { crumb ->
                val roots = explorerRepo.listPersistedRoots()
                _explorerState.value = _explorerState.value.copy(roots = roots)
                openExplorerRoot(crumb)
            }.onFailure { err ->
                _messages.tryEmit("Erro ao conectar pasta: ${err.localizedMessage}")
            }
        }
    }

    fun disconnectExplorerRoot(crumb: ExplorerBreadcrumb) {
        viewModelScope.launch {
            explorerRepo.disconnectRoot(crumb.uriString)
            val roots = explorerRepo.listPersistedRoots()
            _explorerState.value = PhoneExplorerUiState(roots = roots)
            if (roots.isNotEmpty()) openExplorerRoot(roots.first())
        }
    }

    fun openExplorerRoot(root: ExplorerBreadcrumb) {
        loadExplorerDirectory(listOf(root))
    }

    fun openExplorerFolder(entry: PhoneExplorerEntry) {
        if (!entry.isDirectory) return
        val next = _explorerState.value.breadcrumbs + ExplorerBreadcrumb(entry.uriString, entry.name)
        loadExplorerDirectory(next)
    }

    fun navigateExplorerBreadcrumb(index: Int) {
        val crumbs = _explorerState.value.breadcrumbs
        if (index in crumbs.indices) {
            loadExplorerDirectory(crumbs.take(index + 1))
        }
    }

    fun navigateExplorerUp(): Boolean {
        val crumbs = _explorerState.value.breadcrumbs
        return if (crumbs.size > 1) {
            loadExplorerDirectory(crumbs.dropLast(1))
            true
        } else {
            false
        }
    }

    fun reloadExplorerCurrent() {
        val crumbs = _explorerState.value.breadcrumbs
        if (crumbs.isNotEmpty()) loadExplorerDirectory(crumbs)
    }

    private fun loadExplorerDirectory(breadcrumbs: List<ExplorerBreadcrumb>) {
        val target = breadcrumbs.lastOrNull() ?: return
        viewModelScope.launch {
            _explorerState.value = _explorerState.value.copy(
                breadcrumbs = breadcrumbs,
                isLoading = true,
                error = null
            )
            explorerRepo.listDirectory(target.uriString).onSuccess { list ->
                _explorerState.value = _explorerState.value.copy(
                    entries = list,
                    isLoading = false
                )
            }.onFailure { err ->
                _explorerState.value = _explorerState.value.copy(
                    isLoading = false,
                    error = err.localizedMessage ?: "Erro ao listar pasta"
                )
            }
        }
    }

    fun createExplorerFolder(name: String) {
        val current = _explorerState.value.breadcrumbs.lastOrNull() ?: return
        viewModelScope.launch {
            explorerRepo.createFolder(current.uriString, name)
                .onSuccess {
                    _messages.tryEmit("Pasta criada")
                    reloadExplorerCurrent()
                }
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Erro ao criar pasta") }
        }
    }

    fun renameExplorerEntry(entry: PhoneExplorerEntry, newName: String) {
        viewModelScope.launch {
            explorerRepo.renameEntry(entry.uriString, newName)
                .onSuccess {
                    _messages.tryEmit("Renomeado")
                    reloadExplorerCurrent()
                }
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Erro ao renomear") }
        }
    }

    fun deleteExplorerEntries(entries: List<PhoneExplorerEntry>) {
        viewModelScope.launch {
            var deleted = 0
            entries.forEach { entry ->
                explorerRepo.deleteEntry(entry.uriString).onSuccess { deleted++ }
            }
            _messages.tryEmit("$deleted item(ns) excluído(s)")
            reloadExplorerCurrent()
        }
    }

    fun compressExplorerEntriesToZip(entries: List<PhoneExplorerEntry>, archiveName: String) {
        val filesOnly = entries.filter { !it.isDirectory }
        if (filesOnly.isEmpty()) {
            _messages.tryEmit("Selecione arquivos (não pastas) para compactar")
            return
        }
        viewModelScope.launch {
            val pairs = filesOnly.map { it.name to Uri.parse(it.uriString) }
            ZipArchiveHelper.compressUrisToZip(
                context = getApplication(),
                items = pairs,
                outputDir = container.directDownloadManager.downloadsDir,
                archiveName = archiveName
            ).onSuccess { zipFile ->
                downloadRepo.registerExportedMp4(zipFile, zipFile.name)
                refreshStorageStats()
                _messages.tryEmit("ZIP salvo em Arquivos 9DM: ${zipFile.name}")
            }.onFailure { err ->
                _messages.tryEmit("Erro ao compactar: ${err.localizedMessage}")
            }
        }
    }

    fun openExplorerEntry(
        entry: PhoneExplorerEntry,
        onPlayInApp: (isVideo: Boolean) -> Unit,
        onOpenImage: (uriString: String, title: String) -> Unit
    ) {
        val mime = entry.mimeType.lowercase()
        val ext = entry.name.substringAfterLast(".", "").lowercase()
        val isVideo = mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts")
        val isAudio = mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "flac", "ogg", "wav", "opus")
        val isImage = mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        when {
            isVideo -> {
                playExternalUri(Uri.parse(entry.uriString), entry.name, isVideo = true)
                onPlayInApp(true)
            }
            isAudio -> {
                playExternalUri(Uri.parse(entry.uriString), entry.name, isVideo = false)
                onPlayInApp(false)
            }
            isImage -> {
                onOpenImage(entry.uriString, entry.name)
            }
            else -> explorerRepo.openExternally(entry)
        }
    }

    fun shareExplorerEntry(entry: PhoneExplorerEntry) {
        explorerRepo.shareEntry(entry)
    }

    // Device Media (Music & Video)
    fun connectDeviceFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanningMedia.value = true
            val res = deviceMediaRepo.connectAndScanFolder(treeUri)
            _isScanningMedia.value = false
            res.onSuccess { count -> _messages.tryEmit("$count mídias indexadas") }
                .onFailure { err -> _messages.tryEmit("Erro: ${err.localizedMessage}") }
        }
    }

    fun rescanFolders() {
        viewModelScope.launch {
            _isScanningMedia.value = true
            val total = deviceMediaRepo.rescanAllFolders()
            _isScanningMedia.value = false
            _messages.tryEmit("Atualizado: $total itens")
        }
    }

    fun removeFolder(folder: ConnectedFolderEntity) {
        viewModelScope.launch { deviceMediaRepo.removeConnectedFolder(folder) }
    }

    fun importPickedMedia(uris: List<Uri>, sourceLabel: String) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanningMedia.value = true
            val added = deviceMediaRepo.importPickedUris(uris, sourceLabel)
            _isScanningMedia.value = false
            _messages.tryEmit("$added adicionado(s)")
        }
    }

    fun removeDeviceMedia(item: LocalMediaEntity) {
        viewModelScope.launch { deviceMediaRepo.removeMediaItem(item.uriString) }
    }

    fun playDownload(item: DownloadEntity) = playerManager.playDownload(item)
    fun playAudioQueue(items: List<LocalMediaEntity>, startIndex: Int) = playerManager.playLocalMediaQueue(items, startIndex)
    fun playVideoItem(item: LocalMediaEntity) = playerManager.playLocalMediaQueue(listOf(item), 0)
    fun playExternalUri(uri: Uri, title: String, isVideo: Boolean) = playerManager.playExternalUri(uri, title, isVideo)

    fun setEqPreset(preset: EqPreset) = playerManager.setEqPreset(preset)
    fun setSleepTimer(minutes: Int?) = playerManager.setSleepTimer(minutes)

    fun setThemeMode(mode: ThemeMode) { viewModelScope.launch { settingsRepo.setThemeMode(mode) } }
    fun setAccentPreset(preset: AccentPreset) { viewModelScope.launch { settingsRepo.setAccentPreset(preset) } }
    fun setCompactUi(compact: Boolean) { viewModelScope.launch { settingsRepo.setCompactUi(compact) } }
    fun setWifiOnly(enabled: Boolean) { viewModelScope.launch { settingsRepo.setWifiOnly(enabled) } }
    fun setMaxParallel(count: Int) { viewModelScope.launch { settingsRepo.setMaxParallelDownloads(count) } }
    fun setFilesGridView(grid: Boolean) { viewModelScope.launch { settingsRepo.setFilesGridView(grid) } }

    fun refreshStorageStats() {
        viewModelScope.launch {
            val (direct, hls) = downloadRepo.getStorageBreakdown()
            _storageStats.value = StorageStats(direct, hls)
        }
    }
}

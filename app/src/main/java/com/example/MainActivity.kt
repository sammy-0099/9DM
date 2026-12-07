package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.db.DownloadFormat
import com.example.data.db.DownloadStatus
import com.example.data.db.MediaType
import com.example.data.prefs.ThemeMode
import com.example.ui.components.MiniAudioPlayer
import com.example.ui.components.NewDownloadSheet
import com.example.ui.components.formatSpeed
import com.example.ui.screens.AudioPlayerScreen
import com.example.ui.screens.DeviceMediaScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.NineDmTheme
import com.example.ui.viewmodel.MainViewModel

private object Routes {
    const val DOWNLOADS = "downloads"
    const val FILES = "files"
    const val DEVICE_MEDIA = "device_media"
    const val SETTINGS = "settings"
    const val AUDIO_PLAYER = "audio_player"
    const val VIDEO_PLAYER = "video_player"
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {

    private var pendingExternalMedia: Triple<Uri, String, Boolean>? by mutableStateOf(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val viewModel: MainViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            NineDmTheme(
                darkTheme = settings.themeMode == ThemeMode.DARK,
                accentPreset = settings.accentPreset
            ) {
                NineDmAppRoot(
                    viewModel = viewModel,
                    pendingExternalMedia = pendingExternalMedia,
                    onConsumeExternalMedia = { pendingExternalMedia = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            val mime = intent.type ?: contentResolver.getType(uri).orEmpty()
            val isVideo = !mime.startsWith("audio/")
            var title = uri.lastPathSegment ?: "Mídia"
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) title = c.getString(idx) ?: title
                    }
                }
            }
            pendingExternalMedia = Triple(uri, title, isVideo)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NineDmAppRoot(
    viewModel: MainViewModel,
    pendingExternalMedia: Triple<Uri, String, Boolean>?,
    onConsumeExternalMedia: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val downloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val completedFiles by viewModel.completedDownloads.collectAsStateWithLifecycle()
    val deviceAudio by viewModel.deviceAudio.collectAsStateWithLifecycle()
    val deviceVideos by viewModel.deviceVideos.collectAsStateWithLifecycle()
    val connectedFolders by viewModel.connectedFolders.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val inspectionState by viewModel.inspectionState.collectAsStateWithLifecycle()
    val hlsExportProgress by viewModel.hlsExportProgress.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val isScanningMedia by viewModel.isScanningMedia.collectAsStateWithLifecycle()
    val explorerState by viewModel.explorerState.collectAsStateWithLifecycle()

    var showNewDownloadSheet by remember { mutableStateOf(false) }
    var prefillUrl by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(pendingExternalMedia) {
        pendingExternalMedia?.let { (uri, title, isVideo) ->
            viewModel.playExternalUri(uri, title, isVideo)
            navController.navigate(if (isVideo) Routes.VIDEO_PLAYER else Routes.AUDIO_PLAYER)
            onConsumeExternalMedia()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route
    val isFullPlayerRoute = currentRoute == Routes.AUDIO_PLAYER || currentRoute == Routes.VIDEO_PLAYER

    val activeDownloads = remember(downloads) {
        downloads.filter { it.status == DownloadStatus.DOWNLOADING }
    }
    val totalSpeed = activeDownloads.sumOf { it.speedBytesPerSec }

    val tabs = remember {
        listOf(
            BottomNavTab(Routes.DOWNLOADS, "Downloads", Icons.Rounded.Download, Icons.Outlined.Download, "nav_downloads"),
            BottomNavTab(Routes.FILES, "Arquivos", Icons.Rounded.Folder, Icons.Outlined.Folder, "nav_files"),
            BottomNavTab(Routes.DEVICE_MEDIA, "Player", Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_device_media"),
            BottomNavTab(Routes.SETTINGS, "Ajustes", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (!isFullPlayerRoute) {
                CenterAlignedTopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "9DM",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            val screenTitle = when (currentRoute) {
                                Routes.FILES -> "Arquivos"
                                Routes.DEVICE_MEDIA -> "Músicas & Vídeos"
                                Routes.SETTINGS -> "Ajustes"
                                else -> "Downloads"
                            }
                            Text(screenTitle, style = MaterialTheme.typography.titleLarge)

                            if (activeDownloads.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = formatSpeed(totalSpeed).ifBlank { "${activeDownloads.size}x" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        },
        floatingActionButton = {
            if (currentRoute == Routes.DOWNLOADS || currentRoute == Routes.FILES) {
                FloatingActionButton(
                    onClick = {
                        prefillUrl = ""
                        viewModel.resetInspection()
                        showNewDownloadSheet = true
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("fab_new_download")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Novo Download")
                }
            }
        },
        bottomBar = {
            if (!isFullPlayerRoute) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (playbackState.currentItem != null && playbackState.currentItem?.mediaType == MediaType.AUDIO) {
                        MiniAudioPlayer(
                            playbackState = playbackState,
                            deviceMediaRepo = viewModel.deviceMediaRepo,
                            onOpenFullPlayer = { navController.navigate(Routes.AUDIO_PLAYER) },
                            onTogglePlayPause = { viewModel.playerManager.togglePlayPause() },
                            onNext = { viewModel.playerManager.skipNext() },
                            onDismiss = { viewModel.playerManager.dismissMiniPlayer() }
                        )
                    }
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        tabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.DOWNLOADS,
                modifier = Modifier.fillMaxSize()
            ) {
                composable(Routes.DOWNLOADS) {
                    DownloadsScreen(
                        downloads = downloads,
                        compactUi = settings.compactUi,
                        onOpenNewDownload = { url ->
                            prefillUrl = url
                            viewModel.resetInspection()
                            showNewDownloadSheet = true
                        },
                        onPause = viewModel::pauseDownload,
                        onResume = viewModel::resumeDownload,
                        onPauseAll = viewModel::pauseAllActive,
                        onResumeAll = viewModel::resumeAllPaused,
                        onRetry = viewModel::retryDownload,
                        onCancelOrDelete = viewModel::deleteDownload,
                        onPlay = { item ->
                            viewModel.playDownload(item)
                            if (item.format == DownloadFormat.AUDIO) {
                                navController.navigate(Routes.AUDIO_PLAYER)
                            } else {
                                navController.navigate(Routes.VIDEO_PLAYER)
                            }
                        }
                    )
                }

                composable(Routes.FILES) {
                    FilesScreen(
                        files = completedFiles,
                        isGridView = settings.filesGridView,
                        compactUi = settings.compactUi,
                        hlsExportProgress = hlsExportProgress,
                        deviceMediaRepo = viewModel.deviceMediaRepo,
                        explorerState = explorerState,
                        onToggleGridView = viewModel::setFilesGridView,
                        onPlay = { item ->
                            viewModel.playDownload(item)
                            if (item.format == DownloadFormat.AUDIO) {
                                navController.navigate(Routes.AUDIO_PLAYER)
                            } else {
                                navController.navigate(Routes.VIDEO_PLAYER)
                            }
                        },
                        onRename = viewModel::renameDownload,
                        onShare = viewModel::shareDownload,
                        onExportToDownloads = viewModel::exportToPublicDownloads,
                        onCompressDownloadsZip = viewModel::compressDownloadsToZip,
                        onDelete = viewModel::deleteDownload,
                        onDeleteMultiple = viewModel::deleteMultiple,
                        onConnectExplorerRoot = viewModel::connectExplorerRoot,
                        onDisconnectExplorerRoot = viewModel::disconnectExplorerRoot,
                        onOpenExplorerRoot = viewModel::openExplorerRoot,
                        onOpenExplorerFolder = viewModel::openExplorerFolder,
                        onClickExplorerBreadcrumb = viewModel::navigateExplorerBreadcrumb,
                        onNavigateExplorerUp = viewModel::navigateExplorerUp,
                        onReloadExplorer = viewModel::reloadExplorerCurrent,
                        onCreateExplorerFolder = viewModel::createExplorerFolder,
                        onRenameExplorerEntry = viewModel::renameExplorerEntry,
                        onDeleteExplorerEntries = viewModel::deleteExplorerEntries,
                        onCompressExplorerZip = viewModel::compressExplorerEntriesToZip,
                        onOpenExplorerEntry = { entry ->
                            viewModel.openExplorerEntry(entry) { isVideo ->
                                navController.navigate(if (isVideo) Routes.VIDEO_PLAYER else Routes.AUDIO_PLAYER)
                            }
                        },
                        onShareExplorerEntry = viewModel::shareExplorerEntry
                    )
                }

                composable(Routes.DEVICE_MEDIA) {
                    DeviceMediaScreen(
                        audioList = deviceAudio,
                        videoList = deviceVideos,
                        connectedFolders = connectedFolders,
                        currentPlayingUri = playbackState.currentItem?.uriString,
                        isPlaying = playbackState.isPlaying,
                        isScanning = isScanningMedia,
                        compactUi = settings.compactUi,
                        deviceMediaRepo = viewModel.deviceMediaRepo,
                        onConnectFolder = viewModel::connectDeviceFolder,
                        onRescanFolders = viewModel::rescanFolders,
                        onRemoveFolder = viewModel::removeFolder,
                        onImportPickedUris = viewModel::importPickedMedia,
                        onPlayAudioQueue = { list, index -> viewModel.playAudioQueue(list, index) },
                        onPlayVideo = { video ->
                            viewModel.playVideoItem(video)
                            navController.navigate(Routes.VIDEO_PLAYER)
                        },
                        onRemoveMedia = viewModel::removeDeviceMedia
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        settings = settings,
                        storageStats = storageStats,
                        onSetThemeMode = viewModel::setThemeMode,
                        onSetAccentPreset = viewModel::setAccentPreset,
                        onSetCompactUi = viewModel::setCompactUi,
                        onSetWifiOnly = viewModel::setWifiOnly,
                        onSetMaxParallel = viewModel::setMaxParallel,
                        onRefreshStorage = viewModel::refreshStorageStats
                    )
                }

                composable(Routes.AUDIO_PLAYER) {
                    AudioPlayerScreen(
                        playbackState = playbackState,
                        deviceMediaRepo = viewModel.deviceMediaRepo,
                        onBack = { navController.popBackStack() },
                        onTogglePlayPause = { viewModel.playerManager.togglePlayPause() },
                        onSeekTo = { viewModel.playerManager.seekTo(it) },
                        onNext = { viewModel.playerManager.skipNext() },
                        onPrevious = { viewModel.playerManager.skipPrevious() },
                        onToggleShuffle = { viewModel.playerManager.toggleShuffle() },
                        onCycleRepeat = { viewModel.playerManager.cycleRepeatMode() },
                        onSetSpeed = { viewModel.playerManager.setSpeed(it) },
                        onSetEqPreset = viewModel::setEqPreset,
                        onSetSleepTimer = viewModel::setSleepTimer,
                        onPlayQueueItem = { q, idx -> viewModel.playerManager.playQueue(q, idx) }
                    )
                }

                composable(Routes.VIDEO_PLAYER) {
                    VideoPlayerScreen(
                        player = viewModel.playerManager.getPlayer(),
                        playbackState = playbackState,
                        onBack = {
                            viewModel.playerManager.pauseIfPlaying()
                            navController.popBackStack()
                        },
                        onTogglePlayPause = { viewModel.playerManager.togglePlayPause() },
                        onSeekTo = { viewModel.playerManager.seekTo(it) },
                        onSeekBy = { viewModel.playerManager.seekBy(it) },
                        onSetSpeed = { viewModel.playerManager.setSpeed(it) }
                    )
                }
            }
        }
    }

    if (showNewDownloadSheet) {
        NewDownloadSheet(
            initialUrl = prefillUrl,
            inspectionState = inspectionState,
            onInspectUrl = viewModel::inspectUrl,
            onStartDownload = viewModel::startDownload,
            onBatchDownload = viewModel::enqueueBatchUrls,
            onDismiss = { showNewDownloadSheet = false }
        )
    }
}

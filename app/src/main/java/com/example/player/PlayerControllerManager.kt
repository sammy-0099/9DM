package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadFormat
import com.example.data.db.LocalMediaEntity
import com.example.data.db.MediaType
import com.example.download.Media3DownloadHub
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlayableMedia(
    val id: String,
    val title: String,
    val subtitle: String,
    val uriString: String,
    val mediaType: MediaType,
    val isHls: Boolean = false,
    val media3RequestId: String? = null,
    val durationMs: Long = 0L
)

data class PlaybackUiState(
    val currentItem: PlayableMedia? = null,
    val queue: List<PlayableMedia> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val eqPreset: EqPreset = EqPreset.NORMAL,
    val sleepTimerSecondsRemaining: Int? = null,
    val errorMessage: String? = null
)

@OptIn(UnstableApi::class)
class PlayerControllerManager(
    private val context: Context,
    private val media3DownloadHub: Media3DownloadHub
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private var pendingPlayAction: ((MediaController) -> Unit)? = null

    init {
        connectController()
        startPositionTicker()
    }

    fun getPlayer(): Player? = mediaController

    private fun connectController() {
        val token = SessionToken(context, ComponentName(context, NineDmPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val controller = future.get()
                mediaController = controller
                attachListener(controller)
                pendingPlayAction?.invoke(controller)
                pendingPlayAction = null
            }
        }, MoreExecutors.directExecutor())
    }

    private fun attachListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                val dur = controller.duration.takeIf { it > 0L } ?: _uiState.value.currentItem?.durationMs ?: 0L
                _uiState.update {
                    it.copy(
                        isBuffering = buffering,
                        durationMs = dur
                    )
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = controller.currentMediaItemIndex
                val q = _uiState.value.queue
                val nextItem = q.getOrNull(idx)
                val dur = controller.duration.takeIf { it > 0L } ?: nextItem?.durationMs ?: 0L
                _uiState.update {
                    it.copy(
                        currentIndex = idx,
                        currentItem = nextItem ?: it.currentItem,
                        durationMs = dur,
                        currentPositionMs = 0L,
                        errorMessage = null
                    )
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _uiState.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _uiState.update { it.copy(repeatMode = repeatMode) }
            }

            override fun onPlayerError(error: PlaybackException) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "Erro ao reproduzir: ${error.localizedMessage ?: "formato não suportado"}"
                    )
                }
            }
        })
    }

    fun playDownload(item: DownloadEntity) {
        val playable = item.toPlayableMedia()
        playQueue(listOf(playable), 0)
    }

    fun playLocalMediaQueue(items: List<LocalMediaEntity>, startIndex: Int) {
        val queue = items.map { it.toPlayableMedia() }
        playQueue(queue, startIndex)
    }

    fun playExternalUri(uri: Uri, title: String, isVideo: Boolean) {
        val playable = PlayableMedia(
            id = uri.toString(),
            title = title,
            subtitle = "Arquivo externo",
            uriString = uri.toString(),
            mediaType = if (isVideo) MediaType.VIDEO else MediaType.AUDIO,
            isHls = uri.toString().contains(".m3u8", ignoreCase = true)
        )
        playQueue(listOf(playable), 0)
    }

    fun playQueue(queue: List<PlayableMedia>, startIndex: Int) {
        if (queue.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, queue.lastIndex)
        val targetItem = queue[safeIdx]

        _uiState.update {
            it.copy(
                queue = queue,
                currentIndex = safeIdx,
                currentItem = targetItem,
                durationMs = targetItem.durationMs,
                currentPositionMs = 0L,
                errorMessage = null
            )
        }

        val mediaItems = queue.map { buildMediaItem(it) }
        val action: (MediaController) -> Unit = { controller ->
            controller.setMediaItems(mediaItems, safeIdx, 0L)
            controller.prepare()
            controller.play()
        }

        val controller = mediaController
        if (controller != null) {
            action(controller)
        } else {
            pendingPlayAction = action
            connectController()
        }
    }

    fun togglePlayPause() {
        val c = mediaController ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun pauseIfPlaying() {
        val c = mediaController ?: return
        if (c.isPlaying) c.pause()
    }

    fun seekTo(positionMs: Long) {
        val c = mediaController ?: return
        c.seekTo(positionMs.coerceAtLeast(0L))
        _uiState.update { it.copy(currentPositionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun seekBy(deltaMs: Long) {
        val c = mediaController ?: return
        val dur = c.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (c.currentPosition + deltaMs).coerceIn(0L, dur)
        c.seekTo(target)
        _uiState.update { it.copy(currentPositionMs = target) }
    }

    fun skipNext() {
        val c = mediaController ?: return
        if (c.hasNextMediaItem()) {
            c.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        val c = mediaController ?: return
        if (c.currentPosition > 3500L || !c.hasPreviousMediaItem()) {
            c.seekTo(0L)
        } else {
            c.seekToPreviousMediaItem()
        }
    }

    fun setSpeed(speed: Float) {
        val c = mediaController ?: return
        c.setPlaybackSpeed(speed)
        _uiState.update { it.copy(playbackSpeed = speed) }
    }

    fun toggleShuffle() {
        val c = mediaController ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val c = mediaController ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private var sleepTimerJob: kotlinx.coroutines.Job? = null

    fun setEqPreset(preset: EqPreset) {
        NineDmPlaybackService.applyEqPreset(preset)
        _uiState.update { it.copy(eqPreset = preset) }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _uiState.update { it.copy(sleepTimerSecondsRemaining = null) }
            return
        }
        val totalSec = minutes * 60
        _uiState.update { it.copy(sleepTimerSecondsRemaining = totalSec) }
        sleepTimerJob = scope.launch {
            var remaining = totalSec
            while (remaining > 0 && isActive) {
                delay(1000L)
                remaining--
                _uiState.update { it.copy(sleepTimerSecondsRemaining = remaining) }
            }
            if (remaining <= 0) {
                mediaController?.pause()
                _uiState.update { it.copy(sleepTimerSecondsRemaining = null) }
            }
        }
    }

    fun dismissMiniPlayer() {
        sleepTimerJob?.cancel()
        mediaController?.stop()
        mediaController?.clearMediaItems()
        _uiState.update { PlaybackUiState() }
    }

    private fun buildMediaItem(item: PlayableMedia): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.subtitle)
            .build()

        if (item.isHls) {
            val baseItem = media3DownloadHub.buildMediaItemForHls(item.uriString, item.media3RequestId)
            return baseItem.buildUpon()
                .setMediaMetadata(metadata)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
        }

        val uri = if (item.uriString.startsWith("/")) {
            Uri.fromFile(File(item.uriString))
        } else {
            Uri.parse(item.uriString)
        }

        return MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun startPositionTicker() {
        scope.launch {
            while (isActive) {
                val c = mediaController
                if (c != null && _uiState.value.currentItem != null) {
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val dur = c.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
                    _uiState.update {
                        it.copy(
                            currentPositionMs = pos,
                            durationMs = dur,
                            isPlaying = c.isPlaying
                        )
                    }
                }
                delay(350L)
            }
        }
    }

    fun release() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
    }
}

fun DownloadEntity.toPlayableMedia(): PlayableMedia {
    val localExists = !localFilePath.isNullOrBlank() && File(localFilePath).exists()
    val uriStr = if (localExists) localFilePath!! else url
    val mType = if (format == DownloadFormat.AUDIO) MediaType.AUDIO else MediaType.VIDEO
    return PlayableMedia(
        id = id,
        title = title,
        subtitle = when {
            format == DownloadFormat.HLS_M3U8 && localExists -> "HLS Baixado ($qualityLabel)"
            format == DownloadFormat.HLS_M3U8 -> "Stream HLS • $qualityLabel"
            format == DownloadFormat.AUDIO -> "Áudio baixado"
            else -> "Vídeo MP4"
        },
        uriString = uriStr,
        mediaType = mType,
        isHls = format == DownloadFormat.HLS_M3U8 && !localExists,
        media3RequestId = media3RequestId,
        durationMs = durationMs
    )
}

fun LocalMediaEntity.toPlayableMedia(): PlayableMedia {
    return PlayableMedia(
        id = uriString,
        title = title,
        subtitle = if (mediaType == MediaType.AUDIO) artist else folderName,
        uriString = uriString,
        mediaType = mediaType,
        isHls = false,
        durationMs = durationMs
    )
}

package com.example.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.player.PlaybackUiState
import com.example.ui.components.NineDmIcons
import com.example.ui.components.formatDuration
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    player: Player?,
    playbackState: PlaybackUiState,
    onBack: (keepPlayingInBackground: Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSetSpeed: (Float) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var isFullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsLocked by remember { mutableStateOf(false) }
    var backgroundPlayEnabled by remember { mutableStateOf(true) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    var containerWidthPx by remember { mutableIntStateOf(1) }
    var containerHeightPx by remember { mutableIntStateOf(1) }
    var hudMessage by remember { mutableStateOf<String?>(null) }

    // Apply true immersive fullscreen (hide status & navigation bars) when fullscreen OR controls hidden
    LaunchedEffect(isFullscreen, controlsVisible) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFullscreen || !controlsVisible) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val handleExit = {
        activity?.let { act ->
            val controller = WindowCompat.getInsetsController(act.window, view)
            controller.show(WindowInsetsCompat.Type.systemBars())
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onBack(backgroundPlayEnabled)
    }

    BackHandler(onBack = handleExit)

    DisposableEffect(Unit) {
        onDispose {
            activity?.let { act ->
                val controller = WindowCompat.getInsetsController(act.window, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    LaunchedEffect(controlsVisible, playbackState.isPlaying, controlsLocked) {
        if (controlsVisible && playbackState.isPlaying && !controlsLocked) {
            delay(3200L)
            controlsVisible = false
        }
    }

    LaunchedEffect(hudMessage) {
        if (hudMessage != null) {
            delay(1100L)
            hudMessage = null
        }
    }

    val duration = playbackState.durationMs.coerceAtLeast(1L)
    val sliderFraction = if (isDragging) {
        dragFraction
    } else {
        (playbackState.currentPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged {
                containerWidthPx = it.width.coerceAtLeast(1)
                containerHeightPx = it.height.coerceAtLeast(1)
            }
            .pointerInput(controlsLocked) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        if (!controlsLocked) {
                            if (offset.x < containerWidthPx * 0.4f) {
                                onSeekBy(-10_000L)
                                hudMessage = "-10s"
                            } else if (offset.x > containerWidthPx * 0.6f) {
                                onSeekBy(10_000L)
                                hudMessage = "+10s"
                            } else {
                                onTogglePlayPause()
                            }
                        }
                    }
                )
            }
            .pointerInput(controlsLocked) {
                if (!controlsLocked) {
                    var startX = 0f
                    var accumulatedDeltaY = 0f
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            startX = offset.x
                            accumulatedDeltaY = 0f
                        },
                        onVerticalDrag = { _, dragAmount ->
                            accumulatedDeltaY += dragAmount
                            val stepThreshold = (containerHeightPx * 0.04f).coerceAtLeast(18f)
                            if (kotlin.math.abs(accumulatedDeltaY) >= stepThreshold) {
                                val up = accumulatedDeltaY < 0f
                                accumulatedDeltaY = 0f
                                if (startX < containerWidthPx / 2f) {
                                    // Left side: Brightness
                                    activity?.window?.let { w ->
                                        val lp = w.attributes
                                        val current = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                        val next = (current + if (up) 0.08f else -0.08f).coerceIn(0.05f, 1f)
                                        lp.screenBrightness = next
                                        w.attributes = lp
                                        hudMessage = "Brilho: ${(next * 100).toInt()}%"
                                    }
                                } else {
                                    // Right side: Volume
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val nextVol = (curVol + if (up) 1 else -1).coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                    hudMessage = "Volume: ${(nextVol * 100) / maxVol}%"
                                }
                            }
                        }
                    )
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    this.player = player
                    this.resizeMode = resizeMode
                }
            },
            update = { view ->
                if (view.player !== player) {
                    view.player = player
                }
                if (view.resizeMode != resizeMode) {
                    view.resizeMode = resizeMode
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (playbackState.isBuffering) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        hudMessage?.let { msg ->
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        if (!playbackState.errorMessage.isNullOrBlank()) {
            Surface(
                color = Color.Black.copy(alpha = 0.8f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Text(
                    text = playbackState.errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            if (controlsLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(16.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = CircleShape,
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        IconButton(onClick = { controlsLocked = false }) {
                            Icon(Icons.Rounded.Lock, contentDescription = "Desbloquear controles", tint = Color.White)
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.72f),
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.80f)
                                )
                            )
                        )
                        .windowInsetsPadding(WindowInsets.displayCutout)
                ) {
                    // Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = handleExit) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Voltar",
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = playbackState.currentItem?.title ?: "Vídeo",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = playbackState.currentItem?.subtitle ?: "",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.75f),
                                maxLines = 1
                            )
                        }

                        // Background play toggle
                        Surface(
                            color = if (backgroundPlayEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    backgroundPlayEnabled = !backgroundPlayEnabled
                                    hudMessage = if (backgroundPlayEnabled) "2º Plano: Ativo" else "2º Plano: Pausado"
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    NineDmIcons.MusicNote,
                                    contentDescription = "Reprodução em segundo plano",
                                    tint = if (backgroundPlayEnabled) MaterialTheme.colorScheme.primary else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                            IconButton(
                                onClick = {
                                    runCatching {
                                        val params = PictureInPictureParams.Builder()
                                            .setAspectRatio(Rational(16, 9))
                                            .build()
                                        activity.enterPictureInPictureMode(params)
                                    }
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(NineDmIcons.PictureInPicture, contentDescription = "Modo PiP", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }

                        Box {
                            IconButton(onClick = { showSpeedMenu = true }, modifier = Modifier.size(38.dp)) {
                                Icon(NineDmIcons.Speed, contentDescription = "Velocidade", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(
                                expanded = showSpeedMenu,
                                onDismissRequest = { showSpeedMenu = false }
                            ) {
                                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                    DropdownMenuItem(
                                        text = { Text("${spd}x") },
                                        onClick = {
                                            onSetSpeed(spd)
                                            showSpeedMenu = false
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { controlsLocked = true }, modifier = Modifier.size(38.dp)) {
                            Icon(NineDmIcons.LockOpen, contentDescription = "Bloquear tela", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }

                    // Center Transport
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.5f),
                            shape = CircleShape
                        ) {
                            IconButton(onClick = { onSeekBy(-10_000L) }, modifier = Modifier.size(54.dp)) {
                                Icon(
                                    NineDmIcons.Replay10,
                                    contentDescription = "Voltar 10 segundos",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape
                        ) {
                            IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(68.dp)) {
                                Icon(
                                    imageVector = if (playbackState.isPlaying) NineDmIcons.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playbackState.isPlaying) "Pausar" else "Reproduzir",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }

                        Surface(
                            color = Color.Black.copy(alpha = 0.5f),
                            shape = CircleShape
                        ) {
                            IconButton(onClick = { onSeekBy(10_000L) }, modifier = Modifier.size(54.dp)) {
                                Icon(
                                    NineDmIcons.Forward10,
                                    contentDescription = "Avançar 10 segundos",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    }

                    // Bottom Scrubber & Fullscreen
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Slider(
                            value = sliderFraction,
                            onValueChange = {
                                isDragging = true
                                dragFraction = it
                            },
                            onValueChangeFinished = {
                                isDragging = false
                                onSeekTo((dragFraction * duration).toLong())
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val displayedPos = if (isDragging) (dragFraction * duration).toLong() else playbackState.currentPositionMs
                            Text(
                                text = "${formatDuration(displayedPos)} / ${formatDuration(playbackState.durationMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = {
                                    resizeMode = when (resizeMode) {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                    hudMessage = when (resizeMode) {
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom (Preencher)"
                                        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Esticar"
                                        else -> "Ajustar à tela"
                                    }
                                }) {
                                    Icon(
                                        NineDmIcons.AspectRatio,
                                        contentDescription = "Ajustar proporção",
                                        tint = Color.White
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                IconButton(onClick = {
                                    isFullscreen = !isFullscreen
                                    activity?.requestedOrientation = if (isFullscreen) {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    }
                                }) {
                                    Icon(
                                        imageVector = if (isFullscreen) NineDmIcons.FullscreenExit else NineDmIcons.Fullscreen,
                                        contentDescription = "Alternar tela cheia",
                                        tint = Color.White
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

package com.example.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.NineDmApplication

@OptIn(UnstableApi::class)
class NineDmPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val audioFx = AudioFxController()

    override fun onCreate() {
        super.onCreate()
        val hub = (application as NineDmApplication).container.media3DownloadHub

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(hub.cacheDataSourceFactory)
            )
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                audioFx.attachToSession(audioSessionId, currentPreset)
            }
        })

        activeFxController = audioFx
        activePlayerSessionIdProvider = { player.audioSessionId }

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        activeFxController = null
        activePlayerSessionIdProvider = null
        audioFx.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    companion object {
        @Volatile
        var currentPreset: EqPreset = EqPreset.NORMAL

        @Volatile
        private var activeFxController: AudioFxController? = null

        @Volatile
        private var activePlayerSessionIdProvider: (() -> Int)? = null

        fun applyEqPreset(preset: EqPreset) {
            currentPreset = preset
            val sessionId = activePlayerSessionIdProvider?.invoke() ?: 0
            if (sessionId > 0) {
                activeFxController?.attachToSession(sessionId, preset)
            }
        }
    }
}

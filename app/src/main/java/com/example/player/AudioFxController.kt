package com.example.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer

enum class EqPreset(val label: String) {
    NORMAL("Normal"),
    BASS_BOOST("Grave+"),
    POP("Pop"),
    ROCK("Rock"),
    ELECTRONIC("Eletrônica"),
    VOICE("Voz")
}

class AudioFxController {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var currentSessionId: Int = 0

    fun attachToSession(audioSessionId: Int, preset: EqPreset) {
        if (audioSessionId <= 0) return
        if (currentSessionId != audioSessionId) {
            release()
            currentSessionId = audioSessionId
            runCatching {
                equalizer = Equalizer(0, audioSessionId).apply { enabled = true }
                bassBoost = BassBoost(0, audioSessionId).apply { enabled = true }
            }
        }
        applyPreset(preset)
    }

    fun applyPreset(preset: EqPreset) {
        val eq = equalizer ?: return
        runCatching {
            val bands = eq.numberOfBands.toInt()
            val minLevel = eq.bandLevelRange[0]
            val maxLevel = eq.bandLevelRange[1]
            val mid = ((minLevel + maxLevel) / 2).toShort()
            val span = (maxLevel - minLevel) / 2

            for (i in 0 until bands) {
                val ratio = i.toFloat() / (bands - 1).coerceAtLeast(1)
                val offset = when (preset) {
                    EqPreset.NORMAL -> 0f
                    EqPreset.BASS_BOOST -> if (ratio < 0.35f) 0.75f else if (ratio > 0.7f) 0.2f else 0f
                    EqPreset.POP -> if (ratio in 0.25f..0.7f) 0.45f else -0.15f
                    EqPreset.ROCK -> if (ratio < 0.25f || ratio > 0.75f) 0.55f else -0.2f
                    EqPreset.ELECTRONIC -> if (ratio < 0.3f) 0.7f else if (ratio > 0.7f) 0.6f else -0.1f
                    EqPreset.VOICE -> if (ratio in 0.3f..0.75f) 0.65f else -0.35f
                }
                val target = (mid + (span * offset).toInt()).coerceIn(minLevel.toInt(), maxLevel.toInt()).toShort()
                eq.setBandLevel(i.toShort(), target)
            }

            bassBoost?.let { bb ->
                if (bb.strengthSupported) {
                    val strength: Short = when (preset) {
                        EqPreset.BASS_BOOST -> 750
                        EqPreset.ELECTRONIC -> 550
                        EqPreset.ROCK -> 400
                        else -> 0
                    }
                    bb.setStrength(strength)
                }
            }
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        currentSessionId = 0
    }
}

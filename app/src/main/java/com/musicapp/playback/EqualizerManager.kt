package com.musicapp.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class EqState(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val bandCount: Int = 0,
    val bandFreqs: List<Int> = emptyList(),
    val bandLevels: List<Int> = emptyList(),
    val levelRange: Pair<Int, Int> = -1500 to 1500,
    val presets: List<String> = emptyList(),
    val currentPreset: Int = -1,
    val bassAvailable: Boolean = false,
    val bassStrength: Int = 0,
)

class EqualizerManager {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var attachedSessionId = 0
    private val _state = MutableStateFlow(EqState())
    val state: StateFlow<EqState> = _state.asStateFlow()

    fun attach(audioSessionId: Int) {
        if (audioSessionId == attachedSessionId && equalizer != null) return
        release()
        if (audioSessionId == 0) return
        runCatching {
            val eq = Equalizer(0, audioSessionId)
            val bb = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
            equalizer = eq
            bassBoost = bb
            attachedSessionId = audioSessionId
            refreshState(-1)
        }.onFailure {
            android.util.Log.e("EqMgr", "attach failed session=$audioSessionId", it)
        }
    }

    private fun refreshState(preset: Int) {
        val eq = equalizer
        if (eq == null) {
            _state.value = EqState()
            return
        }
        runCatching {
            _state.value = EqState(
                available = true,
                enabled = eq.enabled,
                bandCount = eq.numberOfBands.toInt(),
                bandFreqs = (0 until eq.numberOfBands).map { eq.getCenterFreq(it.toShort()) },
                bandLevels = (0 until eq.numberOfBands).map { eq.getBandLevel(it.toShort()).toInt() },
                levelRange = eq.bandLevelRange[0].toInt() to eq.bandLevelRange[1].toInt(),
                presets = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) },
                currentPreset = preset,
                bassAvailable = bassBoost?.strengthSupported == true,
                bassStrength = bassBoost?.roundedStrength?.toInt() ?: 0,
            )
        }
    }

    fun setEnabled(enabled: Boolean) {
        runCatching {
            equalizer?.enabled = enabled
            bassBoost?.let { it.enabled = enabled && it.roundedStrength > 0 }
            _state.update { it.copy(enabled = enabled) }
        }
    }

    fun setBandLevel(band: Int, level: Int) {
        runCatching {
            equalizer?.setBandLevel(band.toShort(), level.toShort())
            refreshState(-1)
        }
    }

    fun usePreset(index: Int) {
        runCatching {
            equalizer?.usePreset(index.toShort())
            refreshState(index)
        }
    }

    fun setBassStrength(strength: Int) {
        runCatching {
            bassBoost?.let {
                it.setStrength(strength.toShort())
                it.enabled = _state.value.enabled && strength > 0
            }
            refreshState(_state.value.currentPreset)
        }
    }

    fun restore(enabled: Boolean, preset: Int, bands: List<Int>, bass: Int) {
        val eq = equalizer ?: return
        runCatching {
            if (preset >= 0 && preset < eq.numberOfPresets) {
                eq.usePreset(preset.toShort())
            } else {
                bands.forEachIndexed { i, level ->
                    if (i < eq.numberOfBands) eq.setBandLevel(i.toShort(), level.toShort())
                }
            }
            eq.enabled = enabled
            bassBoost?.let {
                if (it.strengthSupported) {
                    it.setStrength(bass.toShort())
                    it.enabled = enabled && bass > 0
                }
            }
            refreshState(preset)
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        attachedSessionId = 0
        _state.value = EqState()
    }
}
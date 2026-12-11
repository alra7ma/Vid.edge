package com.example.player

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import kotlin.math.roundToInt

enum class EqualizerPreset(val labelAr: String, val bandOffsetsMb: List<Int>) {
  FLAT("قياسي متوازن", listOf(0, 0, 0, 0, 0)),
  CINEMA("سينمائي غامر", listOf(400, 150, -100, 200, 450)),
  NIGHT_DIALOGUE("حوار ليلي واضح", listOf(-300, 100, 450, 500, -150)),
  DEEP_BASS("جهير عميق", listOf(550, 350, 0, -100, 100)),
  VOCAL_CLARITY("وضوح الصوت والبودكاست", listOf(-250, 50, 450, 400, 150)),
}

data class EqualizerState(
  val isAttached: Boolean = false,
  val nightDialogueBoost: Boolean = false,
  val loudnessGainMb: Int = 0, // 0..1500 mB
  val activePreset: EqualizerPreset = EqualizerPreset.FLAT,
  val bandFrequenciesHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
  val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
  val minBandLevelMb: Int = -1500,
  val maxBandLevelMb: Int = 1500,
)

/**
 * Wraps Android LoudnessEnhancer and 5-band Equalizer bound to ExoPlayer's audioSessionId.
 */
class AudioEnhancerController {

  private var loudnessEnhancer: LoudnessEnhancer? = null
  private var equalizer: Equalizer? = null
  private var currentSessionId: Int = 0

  fun attachToSession(audioSessionId: Int, currentState: EqualizerState): EqualizerState {
    if (audioSessionId <= 0) return currentState
    if (audioSessionId == currentSessionId && equalizer != null) return currentState

    release()
    currentSessionId = audioSessionId

    return runCatching {
      val le = LoudnessEnhancer(audioSessionId).apply { enabled = currentState.nightDialogueBoost || currentState.loudnessGainMb > 0 }
      val eq = Equalizer(0, audioSessionId).apply { enabled = true }

      loudnessEnhancer = le
      equalizer = eq

      val bandsCount = eq.numberOfBands.toInt().coerceAtMost(5)
      val freqs = (0 until bandsCount).map { band -> eq.getCenterFreq(band.toShort()) / 1000 }
      val range = eq.bandLevelRange
      val minLevel = range[0].toInt()
      val maxLevel = range[1].toInt()

      val updated =
        currentState.copy(
          isAttached = true,
          bandFrequenciesHz = if (freqs.isNotEmpty()) freqs else currentState.bandFrequenciesHz,
          minBandLevelMb = minLevel,
          maxBandLevelMb = maxLevel,
        )
      applyState(updated)
      updated
    }.getOrElse {
      currentState.copy(isAttached = false)
    }
  }

  fun applyState(state: EqualizerState) {
    runCatching {
      loudnessEnhancer?.let { le ->
        val effectiveGain =
          if (state.nightDialogueBoost) {
            maxOf(state.loudnessGainMb, 900)
          } else {
            state.loudnessGainMb
          }
        le.setTargetGain(effectiveGain.coerceIn(0, 2000))
        le.enabled = state.nightDialogueBoost || state.loudnessGainMb > 0
      }

      equalizer?.let { eq ->
        val bandsCount = eq.numberOfBands.toInt().coerceAtMost(state.bandLevelsMb.size)
        for (i in 0 until bandsCount) {
          val level =
            state.bandLevelsMb[i]
              .coerceIn(state.minBandLevelMb, state.maxBandLevelMb)
              .toShort()
          eq.setBandLevel(i.toShort(), level)
        }
      }
    }
  }

  fun applyPreset(preset: EqualizerPreset, currentState: EqualizerState): EqualizerState {
    val adjustedBands =
      preset.bandOffsetsMb.map { offset ->
        offset.coerceIn(currentState.minBandLevelMb, currentState.maxBandLevelMb)
      }
    val next =
      currentState.copy(
        activePreset = preset,
        bandLevelsMb = adjustedBands,
        nightDialogueBoost = preset == EqualizerPreset.NIGHT_DIALOGUE || currentState.nightDialogueBoost,
      )
    applyState(next)
    return next
  }

  fun release() {
    runCatching { loudnessEnhancer?.release() }
    runCatching { equalizer?.release() }
    loudnessEnhancer = null
    equalizer = null
    currentSessionId = 0
  }

  companion object {
    fun formatDbFromMb(millibels: Int): String {
      val db = (millibels / 100f).roundToInt()
      return if (db > 0) "+${db}dB" else "${db}dB"
    }
  }
}

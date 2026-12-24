package com.example.editor.audio

import android.content.Context
import android.graphics.Bitmap
import com.example.editor.EditorSubtitleCue
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure Kotlin Procedural Audio Generators (Soundscapes, Royalty-Free Lo-Fi, Built-in SFX,
 * Seamless Loop Extender, Audio Bumper Mixer, WAV/ID3/FLAC binary writers)
 * plus Android Audiogram Pro MP4 Video Exporter.
 */
object AudioCreativeGenerators {

  // ---------------------------------------------------------------------------
  // 1. SEAMLESS AUDIO LOOP EXTENDER
  // ---------------------------------------------------------------------------

  fun extendAudioLoopSeamlessly(
    source: StereoPcmBuffer,
    targetDurationMs: Long,
    crossfadeMs: Int = 500,
  ): StereoPcmBuffer {
    if (source.frameCount < 256) return source.copy()
    val sr = source.sampleRate
    val targetFrames = ((targetDurationMs.coerceAtLeast(1000L) / 1000.0) * sr).roundToInt()
    if (source.frameCount >= targetFrames) {
      val trimmed = StereoPcmBuffer(source.left.copyOf(targetFrames), source.right.copyOf(targetFrames), sr)
      return AudioDspEngine.applyFadeInOut(trimmed, fadeInMs = 20, fadeOutMs = 250)
    }

    val xfade = ((crossfadeMs.coerceIn(50, 2000) / 1000.0) * sr).toInt().coerceAtMost(source.frameCount / 3)
    val step = (source.frameCount - xfade).coerceAtLeast(1)
    val outL = FloatArray(targetFrames)
    val outR = FloatArray(targetFrames)

    var cursor = 0
    var loopIndex = 0
    while (cursor < targetFrames) {
      val copyLen = min(source.frameCount, targetFrames - cursor)
      for (i in 0 until copyLen) {
        val dst = cursor + i
        if (loopIndex > 0 && i < xfade) {
          val t = (i + 0.5f) / xfade.coerceAtLeast(1)
          val gIn = sin(t * PI * 0.5).toFloat()
          val gOut = cos(t * PI * 0.5).toFloat()
          outL[dst] = outL[dst] * gOut + source.left[i] * gIn
          outR[dst] = outR[dst] * gOut + source.right[i] * gIn
        } else {
          outL[dst] = source.left[i]
          outR[dst] = source.right[i]
        }
      }
      cursor += step
      loopIndex++
    }
    return AudioDspEngine.applyFadeInOut(StereoPcmBuffer(outL, outR, sr), fadeInMs = 25, fadeOutMs = 350)
  }

  // ---------------------------------------------------------------------------
  // 2. PROCEDURAL SOUNDSCAPE & ROYALTY-FREE LO-FI MUSIC GENERATOR
  // ---------------------------------------------------------------------------

  fun generateSoundscape(
    preset: SoundscapePreset,
    durationSeconds: Int = 12,
    bpm: Int = 82,
    sampleRate: Int = 44100,
    seed: Int = 707,
  ): StereoPcmBuffer {
    val dur = durationSeconds.coerceIn(2, 120)
    val n = dur * sampleRate
    val outL = FloatArray(n)
    val outR = FloatArray(n)
    val rng = Random(seed)

    when (preset) {
      SoundscapePreset.WHITE_NOISE -> {
        var lpL = 0f
        var lpR = 0f
        for (i in 0 until n) {
          val wL = (rng.nextFloat() * 2f - 1f) * 0.34f
          val wR = (rng.nextFloat() * 2f - 1f) * 0.34f
          // Gentle analog shelf softening above 10kHz
          lpL = lpL * 0.35f + wL * 0.65f
          lpR = lpR * 0.35f + wR * 0.65f
          outL[i] = lpL
          outR[i] = lpR
        }
      }

      SoundscapePreset.BROWN_NOISE -> {
        var bL = 0f
        var bR = 0f
        for (i in 0 until n) {
          bL = (bL * 0.992f + (rng.nextFloat() * 2f - 1f) * 0.045f).coerceIn(-0.9f, 0.9f)
          bR = (bR * 0.992f + (rng.nextFloat() * 2f - 1f) * 0.045f).coerceIn(-0.9f, 0.9f)
          outL[i] = bL * 0.65f
          outR[i] = bR * 0.65f
        }
      }

      SoundscapePreset.RAIN -> {
        var pinkL = 0f
        var pinkR = 0f
        var dropEnvL = 0f
        var dropEnvR = 0f
        var dropPhaseL = 0f
        var dropPhaseR = 0f
        var dropFreqL = 1600f
        var dropFreqR = 1900f
        for (i in 0 until n) {
          val wL = rng.nextFloat() * 2f - 1f
          val wR = rng.nextFloat() * 2f - 1f
          pinkL = pinkL * 0.92f + wL * 0.08f
          pinkR = pinkR * 0.92f + wR * 0.08f

          if (rng.nextFloat() < 0.00055f) {
            dropEnvL = 0.28f * (0.4f + rng.nextFloat() * 0.6f)
            dropFreqL = 1100f + rng.nextFloat() * 1800f
          }
          if (rng.nextFloat() < 0.00055f) {
            dropEnvR = 0.28f * (0.4f + rng.nextFloat() * 0.6f)
            dropFreqR = 1100f + rng.nextFloat() * 1800f
          }
          dropPhaseL += (2f * PI.toFloat() * dropFreqL) / sampleRate
          dropPhaseR += (2f * PI.toFloat() * dropFreqR) / sampleRate
          val dL = sin(dropPhaseL) * dropEnvL
          val dR = sin(dropPhaseR) * dropEnvR
          dropEnvL *= 0.9965f
          dropEnvR *= 0.9965f

          outL[i] = (pinkL * 0.72f + wL * 0.09f + dL).coerceIn(-0.95f, 0.95f)
          outR[i] = (pinkR * 0.72f + wR * 0.09f + dR).coerceIn(-0.95f, 0.95f)
        }
      }

      SoundscapePreset.METRONOME -> {
        val safeBpm = bpm.coerceIn(40, 220)
        val beatSamples = ((60.0 / safeBpm) * sampleRate).roundToInt().coerceAtLeast(sampleRate / 6)
        val clickLen = (0.045f * sampleRate).roundToInt()
        var beatIdx = 0
        var pos = 0
        while (pos < n) {
          val isDownbeat = (beatIdx % 4 == 0)
          val freq = if (isDownbeat) 1320f else 880f
          val amp = if (isDownbeat) 0.85f else 0.58f
          for (k in 0 until min(clickLen, n - pos)) {
            val t = k.toFloat() / sampleRate
            val env = exp(-t * 95f)
            val s = sin(2f * PI.toFloat() * freq * t) * env * amp
            outL[pos + k] = s
            outR[pos + k] = s
          }
          pos += beatSamples
          beatIdx++
        }
      }

      SoundscapePreset.LOFI_CHORDS -> {
        val safeBpm = bpm.coerceIn(60, 110)
        val barSamples = ((60.0 / safeBpm) * 4.0 * sampleRate).roundToInt()
        val beatSamples = (barSamples / 4).coerceAtLeast(1)
        // Royalty-free Dm9 -> G13 -> Cmaj9 -> Am7 chord progression (Hz)
        val chords =
          listOf(
            floatArrayOf(146.83f, 261.63f, 329.63f, 440.00f),
            floatArrayOf(196.00f, 246.94f, 329.63f, 440.00f),
            floatArrayOf(130.81f, 246.94f, 293.66f, 392.00f),
            floatArrayOf(110.00f, 196.00f, 261.63f, 329.63f),
          )
        val bassRoots = floatArrayOf(73.42f, 98.00f, 65.41f, 55.00f)

        var dust = 0f
        for (i in 0 until n) {
          val barIdx = (i / barSamples) % chords.size
          val barPos = i % barSamples
          val chord = chords[barIdx]
          val tSec = i.toDouble() / sampleRate
          val barFrac = barPos.toFloat() / barSamples.toFloat()
          val padEnv = min(1f, barFrac * 8f) * (1f - 0.25f * barFrac)

          var padL = 0f
          var padR = 0f
          for ((cIdx, f) in chord.withIndex()) {
            val wobble = 1.0 + 0.0018 * sin(2.0 * PI * 0.45 * tSec + cIdx)
            val tone =
              sin(2.0 * PI * f * wobble * tSec).toFloat() * 0.72f +
                sin(2.0 * PI * f * 2.0 * wobble * tSec).toFloat() * 0.16f
            val pan = if (cIdx % 2 == 0) 0.62f else 0.38f
            padL += tone * pan
            padR += tone * (1f - pan)
          }
          val bass = sin(2.0 * PI * bassRoots[barIdx] * tSec).toFloat() * 0.24f * padEnv

          // Soft boom-bap drum pattern (8th notes grid)
          val eighth = beatSamples / 2
          val stepIdx = (barPos / eighth.coerceAtLeast(1)) % 8
          val stepPos = barPos % eighth.coerceAtLeast(1)
          val stepSec = stepPos.toFloat() / sampleRate
          var drum = 0f
          if (stepIdx == 0 || stepIdx == 3 || stepIdx == 5) {
            val kickFreq = 54f + 85f * exp(-stepSec * 32f)
            drum += sin(2f * PI.toFloat() * kickFreq * stepSec) * exp(-stepSec * 14f) * 0.42f
          }
          if (stepIdx == 2 || stepIdx == 6) {
            val snareNoise = (rng.nextFloat() * 2f - 1f) * exp(-stepSec * 24f) * 0.22f
            drum += snareNoise
          }
          // Subtle closed hi-hat on every eighth
          drum += (rng.nextFloat() * 2f - 1f) * exp(-stepSec * 65f) * 0.06f

          // Subtle warm vinyl hiss + occasional crackle
          val hiss = (rng.nextFloat() * 2f - 1f) * 0.008f
          dust = if (rng.nextFloat() < 0.0004f) 0.06f else dust * 0.94f

          val mixL = padL * 0.17f * padEnv + bass + drum + hiss + dust
          val mixR = padR * 0.17f * padEnv + bass + drum + hiss - dust * 0.5f
          outL[i] = mixL.coerceIn(-0.95f, 0.95f)
          outR[i] = mixR.coerceIn(-0.95f, 0.95f)
        }
      }
    }
    return AudioDspEngine.applyFadeInOut(StereoPcmBuffer(outL, outR, sampleRate), fadeInMs = 60, fadeOutMs = 180)
  }

  // ---------------------------------------------------------------------------
  // 3. BUILT-IN PROCEDURAL SFX LIBRARY
  // ---------------------------------------------------------------------------

  fun generateBuiltInSfx(type: BuiltInSfxType, sampleRate: Int = 44100): StereoPcmBuffer {
    val n = ((type.durationMs / 1000.0) * sampleRate).roundToInt().coerceAtLeast(512)
    val l = FloatArray(n)
    val r = FloatArray(n)
    val rng = Random(type.ordinal * 911 + 17)

    when (type) {
      BuiltInSfxType.WHOOSH -> {
        var lp = 0f
        for (i in 0 until n) {
          val frac = i.toFloat() / n
          val env = sin(PI * frac).toFloat().pow(1.4f)
          val cutoff = 0.06f + 0.42f * sin(PI * frac).toFloat()
          val noise = rng.nextFloat() * 2f - 1f
          lp += cutoff * (noise - lp)
          val pan = 0.35f + 0.3f * frac
          l[i] = (lp * env * (1f - pan) * 1.4f).coerceIn(-0.95f, 0.95f)
          r[i] = (lp * env * pan * 1.4f).coerceIn(-0.95f, 0.95f)
        }
      }

      BuiltInSfxType.SWOOSH -> {
        var lp = 0f
        for (i in 0 until n) {
          val frac = i.toFloat() / n
          val env = (1f - frac) * sin(PI * frac).toFloat() * 1.8f
          val noise = rng.nextFloat() * 2f - 1f
          lp += 0.35f * (noise - lp)
          val tone = sin(2f * PI.toFloat() * (420f - 260f * frac) * (i.toFloat() / sampleRate)) * 0.25f
          l[i] = ((lp * 0.9f + tone) * env).coerceIn(-0.95f, 0.95f)
          r[i] = ((lp * 0.9f + tone) * env * 0.92f).coerceIn(-0.95f, 0.95f)
        }
      }

      BuiltInSfxType.POP -> {
        for (i in 0 until n) {
          val t = i.toFloat() / sampleRate
          val frac = i.toFloat() / n
          val f = 220f + 460f * frac
          val s = sin(2f * PI.toFloat() * f * t) * exp(-t * 28f) * 0.85f
          l[i] = s
          r[i] = s
        }
      }

      BuiltInSfxType.DING -> {
        for (i in 0 until n) {
          val t = i.toFloat() / sampleRate
          val s =
            (sin(2f * PI.toFloat() * 1046.5f * t) * 0.65f +
              sin(2f * PI.toFloat() * 2093.0f * t) * 0.22f +
              sin(2f * PI.toFloat() * 3139.5f * t) * 0.08f) * exp(-t * 4.6f)
          l[i] = s.coerceIn(-0.95f, 0.95f)
          r[i] = (s * 0.96f).coerceIn(-0.95f, 0.95f)
        }
      }

      BuiltInSfxType.SOFT_IMPACT -> {
        for (i in 0 until n) {
          val t = i.toFloat() / sampleRate
          val subFreq = 42f + 110f * exp(-t * 14f)
          val sub = sin(2f * PI.toFloat() * subFreq * t) * exp(-t * 4.2f) * 0.85f
          val air = (rng.nextFloat() * 2f - 1f) * exp(-t * 12f) * 0.25f
          l[i] = (sub + air).coerceIn(-0.95f, 0.95f)
          r[i] = (sub - air * 0.5f).coerceIn(-0.95f, 0.95f)
        }
      }

      BuiltInSfxType.CHIME -> {
        val notes = floatArrayOf(587.33f, 880.00f, 1174.66f)
        val step = n / 4
        for (i in 0 until n) {
          var s = 0f
          for ((idx, f) in notes.withIndex()) {
            val start = idx * step
            if (i >= start) {
              val lt = (i - start).toFloat() / sampleRate
              s += sin(2f * PI.toFloat() * f * lt) * exp(-lt * 4.5f) * 0.42f
            }
          }
          l[i] = s.coerceIn(-0.95f, 0.95f)
          r[i] = s.coerceIn(-0.95f, 0.95f)
        }
      }

      BuiltInSfxType.CLICK -> {
        for (i in 0 until n) {
          val t = i.toFloat() / sampleRate
          val env = exp(-t * 110f)
          val s = (sin(2f * PI.toFloat() * 2400f * t) * 0.5f + (rng.nextFloat() * 2f - 1f) * 0.4f) * env
          l[i] = s.coerceIn(-0.95f, 0.95f)
          r[i] = s.coerceIn(-0.95f, 0.95f)
        }
      }

      BuiltInSfxType.APPLAUSE_SWELL -> {
        var bpL = 0f
        var bpR = 0f
        for (i in 0 until n) {
          val frac = i.toFloat() / n
          val env = sin(PI * frac).toFloat().pow(0.75f)
          val clapPulseL = if (rng.nextFloat() < 0.018f) 0.9f else 0.35f
          val clapPulseR = if (rng.nextFloat() < 0.018f) 0.9f else 0.35f
          val rawL = (rng.nextFloat() * 2f - 1f) * clapPulseL
          val rawR = (rng.nextFloat() * 2f - 1f) * clapPulseR
          bpL = bpL * 0.65f + rawL * 0.35f
          bpR = bpR * 0.65f + rawR * 0.35f
          l[i] = (bpL * env).coerceIn(-0.95f, 0.95f)
          r[i] = (bpR * env).coerceIn(-0.95f, 0.95f)
        }
      }
    }
    return AudioDspEngine.applyFadeInOut(StereoPcmBuffer(l, r, sampleRate), fadeInMs = 8, fadeOutMs = 25)
  }

  // ---------------------------------------------------------------------------
  // 4. AUDIO BUMPER MIXER (INTRO VOICE + SFX + MUSIC BED WITH DUCKING)
  // ---------------------------------------------------------------------------

  fun mixAudioBumper(
    voiceIntro: StereoPcmBuffer?,
    sfxSting: StereoPcmBuffer?,
    musicBed: StereoPcmBuffer?,
    targetDurationMs: Long = 10_000L,
    sampleRate: Int = 44100,
  ): StereoPcmBuffer {
    val sr = voiceIntro?.sampleRate ?: musicBed?.sampleRate ?: sfxSting?.sampleRate ?: sampleRate
    val totalFrames = ((targetDurationMs.coerceIn(2000L, 60_000L) / 1000.0) * sr).roundToInt()

    val bed =
      if (musicBed != null && musicBed.frameCount > 0) {
        extendAudioLoopSeamlessly(musicBed, targetDurationMs, crossfadeMs = 300)
      } else {
        generateSoundscape(SoundscapePreset.LOFI_CHORDS, durationSeconds = (targetDurationMs / 1000L).toInt().coerceAtLeast(3), sampleRate = sr)
      }

    // Offset voice intro slightly after initial SFX sting (~300ms)
    val voiceOffset = (0.30f * sr).toInt()
    val paddedVoiceL = FloatArray(totalFrames)
    val paddedVoiceR = FloatArray(totalFrames)
    if (voiceIntro != null) {
      val copy = min(voiceIntro.frameCount, max(0, totalFrames - voiceOffset))
      for (i in 0 until copy) {
        paddedVoiceL[voiceOffset + i] = voiceIntro.left[i]
        paddedVoiceR[voiceOffset + i] = voiceIntro.right[i]
      }
    }
    if (sfxSting != null) {
      val copy = min(sfxSting.frameCount, totalFrames)
      for (i in 0 until copy) {
        paddedVoiceL[i] = (paddedVoiceL[i] + sfxSting.left[i] * 0.72f).coerceIn(-1f, 1f)
        paddedVoiceR[i] = (paddedVoiceR[i] + sfxSting.right[i] * 0.72f).coerceIn(-1f, 1f)
      }
    }

    val voiceTrack = StereoPcmBuffer(paddedVoiceL, paddedVoiceR, sr)
    val ducked = AudioDspEngine.mixWithAutoDucking(voiceTrack, bed, duckAmount = 0.72f, musicBaseGain = 0.65f)
    val leveled = AudioDspEngine.normalizeToLufs(ducked, targetLufs = -14.0f)
    return AudioDspEngine.applyFadeInOut(leveled, fadeInMs = 80, fadeOutMs = 550)
  }

  // ---------------------------------------------------------------------------
  // 5. BINARY WRITERS & AUDIOGRAM EXPORTER (DELEGATED)
  // ---------------------------------------------------------------------------

  fun writeWavBytes(buffer: StereoPcmBuffer): ByteArray =
    AudioBinaryFormatWriter.writeWavBytes(buffer)

  fun readWavBytes(bytes: ByteArray): StereoPcmBuffer? =
    AudioBinaryFormatWriter.readWavBytes(bytes)

  fun buildId3v23Tag(metadata: AudioId3Metadata, coverArtBytes: ByteArray? = null): ByteArray =
    AudioBinaryFormatWriter.buildId3v23Tag(metadata, coverArtBytes)

  fun writeLosslessFlacFile(
    buffer: StereoPcmBuffer,
    metadata: AudioId3Metadata,
    outFile: File,
  ): Boolean =
    AudioBinaryFormatWriter.writeLosslessFlacFile(buffer, metadata, outFile)

  suspend fun exportAudiogramVideo(
    context: Context,
    audioBuffer: StereoPcmBuffer,
    style: AudiogramStyleConfig,
    coverArt: Bitmap?,
    subtitles: List<EditorSubtitleCue>,
    outFile: File,
    onProgress: (Int) -> Unit = {},
  ): Boolean =
    AudiogramVideoExporter.exportAudiogramVideo(context, audioBuffer, style, coverArt, subtitles, outFile, onProgress)
}

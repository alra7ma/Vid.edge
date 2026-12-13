package com.example.editor.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.editor.EditorSubtitleCue
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
  // 5. PURE-KOTLIN WAV, ID3v2.3 TAGS + APIC COVER ART, AND LOSSLESS FLAC WRITERS
  // ---------------------------------------------------------------------------

  fun writeWavBytes(buffer: StereoPcmBuffer): ByteArray {
    val n = buffer.frameCount
    val channels = 2
    val bitsPerSample = 16
    val dataBytes = n * channels * (bitsPerSample / 8)
    val totalLen = 44 + dataBytes
    val bb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)

    bb.put("RIFF".toByteArray(StandardCharsets.US_ASCII))
    bb.putInt(36 + dataBytes)
    bb.put("WAVE".toByteArray(StandardCharsets.US_ASCII))
    bb.put("fmt ".toByteArray(StandardCharsets.US_ASCII))
    bb.putInt(16) // PCM chunk size
    bb.putShort(1) // PCM format
    bb.putShort(channels.toShort())
    bb.putInt(buffer.sampleRate)
    bb.putInt(buffer.sampleRate * channels * 2)
    bb.putShort((channels * 2).toShort())
    bb.putShort(bitsPerSample.toShort())
    bb.put("data".toByteArray(StandardCharsets.US_ASCII))
    bb.putInt(dataBytes)

    for (i in 0 until n) {
      val sL = (buffer.left[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
      val sR = (buffer.right[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
      bb.putShort(sL)
      bb.putShort(sR)
    }
    return bb.array()
  }

  fun readWavBytes(bytes: ByteArray): StereoPcmBuffer? {
    if (bytes.size < 44) return null
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val riff = ByteArray(4).also { bb.get(it) }.toString(StandardCharsets.US_ASCII)
    bb.int // size
    val wave = ByteArray(4).also { bb.get(it) }.toString(StandardCharsets.US_ASCII)
    if (riff != "RIFF" || wave != "WAVE") return null

    var channels = 2
    var sampleRate = 44100
    var bitsPerSample = 16
    var dataOffset = -1
    var dataSize = 0

    while (bb.remaining() >= 8) {
      val idBytes = ByteArray(4).also { bb.get(it) }
      val chunkId = idBytes.toString(StandardCharsets.US_ASCII)
      val chunkSize = bb.int.coerceAtLeast(0)
      if (chunkId == "fmt " && chunkSize >= 16 && bb.remaining() >= chunkSize) {
        val pos = bb.position()
        bb.short // audioFormat
        channels = bb.short.toInt().coerceIn(1, 2)
        sampleRate = bb.int.coerceAtLeast(8000)
        bb.int // byteRate
        bb.short // blockAlign
        bitsPerSample = bb.short.toInt()
        bb.position(pos + chunkSize)
      } else if (chunkId == "data") {
        dataOffset = bb.position()
        dataSize = min(chunkSize, bb.remaining())
        break
      } else {
        val skip = min(chunkSize, bb.remaining())
        bb.position(bb.position() + skip)
      }
    }
    if (dataOffset < 0 || bitsPerSample != 16) return null
    val frames = dataSize / (2 * channels)
    val l = FloatArray(frames)
    val r = FloatArray(frames)
    bb.position(dataOffset)
    for (i in 0 until frames) {
      val s0 = bb.short / 32768f
      val s1 = if (channels == 2) bb.short / 32768f else s0
      l[i] = s0
      r[i] = s1
    }
    return StereoPcmBuffer(l, r, sampleRate)
  }

  /**
   * Builds a valid ID3v2.3 binary header with UTF-16 text frames + optional JPEG/PNG APIC cover art.
   */
  fun buildId3v23Tag(metadata: AudioId3Metadata, coverArtBytes: ByteArray? = null): ByteArray {
    val frames = ByteArrayOutputStream()

    fun writeTextFrame(frameId: String, text: String) {
      if (text.isBlank()) return
      val encoded = text.toByteArray(StandardCharsets.UTF_16LE)
      val payloadSize = 3 + encoded.size // encoding(0x01) + BOM(FF FE) + UTF-16LE
      frames.write(frameId.toByteArray(StandardCharsets.US_ASCII))
      frames.write(byteArrayOf(((payloadSize shr 24) and 0xFF).toByte(), ((payloadSize shr 16) and 0xFF).toByte(), ((payloadSize shr 8) and 0xFF).toByte(), (payloadSize and 0xFF).toByte()))
      frames.write(byteArrayOf(0, 0))
      frames.write(0x01)
      frames.write(0xFF)
      frames.write(0xFE)
      frames.write(encoded)
    }

    writeTextFrame("TIT2", metadata.title)
    writeTextFrame("TPE1", metadata.artist)
    writeTextFrame("TALB", metadata.album)
    writeTextFrame("TYER", metadata.year)
    writeTextFrame("TCON", metadata.genre)

    if (metadata.comment.isNotBlank()) {
      val enc = metadata.comment.toByteArray(StandardCharsets.UTF_16LE)
      val descBytes = byteArrayOf(0x01, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0x00, 0x00, 0xFF.toByte(), 0xFE.toByte())
      val total = descBytes.size + enc.size
      frames.write("COMM".toByteArray(StandardCharsets.US_ASCII))
      frames.write(byteArrayOf(((total shr 24) and 0xFF).toByte(), ((total shr 16) and 0xFF).toByte(), ((total shr 8) and 0xFF).toByte(), (total and 0xFF).toByte()))
      frames.write(byteArrayOf(0, 0))
      frames.write(descBytes)
      frames.write(enc)
    }

    if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
      val mime = "image/jpeg".toByteArray(StandardCharsets.ISO_8859_1)
      val total = 1 + mime.size + 1 + 1 + 1 + coverArtBytes.size
      frames.write("APIC".toByteArray(StandardCharsets.US_ASCII))
      frames.write(byteArrayOf(((total shr 24) and 0xFF).toByte(), ((total shr 16) and 0xFF).toByte(), ((total shr 8) and 0xFF).toByte(), (total and 0xFF).toByte()))
      frames.write(byteArrayOf(0, 0))
      frames.write(0x00) // ISO-8859-1
      frames.write(mime)
      frames.write(0x00) // null term mime
      frames.write(0x03) // Front Cover
      frames.write(0x00) // empty description
      frames.write(coverArtBytes)
    }

    val body = frames.toByteArray()
    val size = body.size
    val syncSafe =
      byteArrayOf(
        ((size shr 21) and 0x7F).toByte(),
        ((size shr 14) and 0x7F).toByte(),
        ((size shr 7) and 0x7F).toByte(),
        (size and 0x7F).toByte(),
      )
    val out = ByteArrayOutputStream(10 + body.size)
    out.write("ID3".toByteArray(StandardCharsets.US_ASCII))
    out.write(byteArrayOf(0x03, 0x00, 0x00)) // v2.3.0
    out.write(syncSafe)
    out.write(body)
    return out.toByteArray()
  }

  /**
   * Pure-Kotlin Lossless FLAC writer (valid `fLaC` STREAMINFO + VERBATIM PCM frames + CRC8/CRC16),
   * usable both standalone and as fallback when native ffmpeg binary is unavailable.
   */
  fun writeLosslessFlacFile(
    buffer: StereoPcmBuffer,
    metadata: AudioId3Metadata,
    outFile: File,
  ): Boolean =
    runCatching {
      val totalSamples = buffer.frameCount
      val sr = buffer.sampleRate.coerceIn(8000, 192000)
      val blockSize = 1152

      FileOutputStream(outFile).use { fos ->
        fos.write("fLaC".toByteArray(StandardCharsets.US_ASCII))

        // Metadata block 0: STREAMINFO (34 bytes, lastMetadataBlock = 1 -> 0x80)
        fos.write(byteArrayOf(0x80.toByte(), 0x00, 0x00, 34))
        val streamInfo = ByteArray(34)
        // min/max block size = 1152 (0x0480)
        streamInfo[0] = ((blockSize shr 8) and 0xFF).toByte()
        streamInfo[1] = (blockSize and 0xFF).toByte()
        streamInfo[2] = streamInfo[0]
        streamInfo[3] = streamInfo[1]
        // sampleRate (20 bits), channels-1 (3 bits = 1), bps-1 (5 bits = 15), totalSamples (36 bits)
        val chMinus1 = 1
        val bpsMinus1 = 15
        val packed =
          ((sr.toLong() and 0xFFFFFL) shl 44) or
            ((chMinus1.toLong() and 0x7L) shl 41) or
            ((bpsMinus1.toLong() and 0x1FL) shl 36) or
            (totalSamples.toLong() and 0xFFFFFFFFFL)
        for (b in 0 until 8) {
          streamInfo[10 + b] = ((packed ushr ((7 - b) * 8)) and 0xFFL).toByte()
        }
        fos.write(streamInfo)

        // Audio frames (VERBATIM lossless 16-bit stereo)
        var offset = 0
        var frameIdx = 0
        while (offset < totalSamples) {
          val curBlock = min(blockSize, totalSamples - offset)
          val frame = encodeFlacVerbatimFrame(buffer, offset, curBlock, frameIdx, sr)
          fos.write(frame)
          offset += curBlock
          frameIdx++
        }
      }
      outFile.exists() && outFile.length() > 42L
    }.getOrDefault(false)

  private fun encodeFlacVerbatimFrame(
    buffer: StereoPcmBuffer,
    offset: Int,
    blockSize: Int,
    frameNumber: Int,
    sampleRate: Int,
  ): ByteArray {
    val baos = ByteArrayOutputStream(16 + blockSize * 4)
    val bsCode = if (blockSize == 1152) 9 else 7 // 7 -> 16-bit blocksize follows
    val srCode =
      when (sampleRate) {
        44100 -> 9
        48000 -> 10
        22050 -> 6
        96000 -> 11
        else -> 13 // 16-bit sample rate in Hz follows
      }
    // Sync code 0x3FFE + fixed block size strategy (0)
    baos.write(0xFF)
    baos.write(0xF8)
    baos.write(((bsCode and 0x0F) shl 4) or (srCode and 0x0F))
    // Channel assignment = 1 (Left/Right stereo, 0001), sample size = 4 (16-bit, 100), reserved = 0
    baos.write((1 shl 4) or (4 shl 1))
    writeUtf8VarInt(baos, frameNumber.toLong())
    if (bsCode == 7) {
      val bsMinus1 = blockSize - 1
      baos.write((bsMinus1 shr 8) and 0xFF)
      baos.write(bsMinus1 and 0xFF)
    }
    if (srCode == 13) {
      baos.write((sampleRate shr 8) and 0xFF)
      baos.write(sampleRate and 0xFF)
    }
    val headerBytes = baos.toByteArray()
    val crc8 = computeFlacCrc8(headerBytes)
    baos.write(crc8)

    // Subframe 0 (Left) & Subframe 1 (Right): 0 000001 0 -> 0x02 (SUBFRAME_VERBATIM, wasted=0)
    baos.write(0x02)
    for (i in 0 until blockSize) {
      val s = (buffer.left[offset + i].coerceIn(-1f, 1f) * 32767f).roundToInt()
      baos.write((s shr 8) and 0xFF)
      baos.write(s and 0xFF)
    }
    baos.write(0x02)
    for (i in 0 until blockSize) {
      val s = (buffer.right[offset + i].coerceIn(-1f, 1f) * 32767f).roundToInt()
      baos.write((s shr 8) and 0xFF)
      baos.write(s and 0xFF)
    }

    val frameData = baos.toByteArray()
    val crc16 = computeFlacCrc16(frameData)
    baos.write((crc16 shr 8) and 0xFF)
    baos.write(crc16 and 0xFF)
    return baos.toByteArray()
  }

  private fun writeUtf8VarInt(out: ByteArrayOutputStream, value: Long) {
    if (value < 0x80) {
      out.write(value.toInt())
    } else if (value < 0x800) {
      out.write(0xC0 or ((value shr 6).toInt() and 0x1F))
      out.write(0x80 or (value.toInt() and 0x3F))
    } else if (value < 0x10000) {
      out.write(0xE0 or ((value shr 12).toInt() and 0x0F))
      out.write(0x80 or ((value shr 6).toInt() and 0x3F))
      out.write(0x80 or (value.toInt() and 0x3F))
    } else {
      out.write(0xF0 or ((value shr 18).toInt() and 0x07))
      out.write(0x80 or ((value shr 12).toInt() and 0x3F))
      out.write(0x80 or ((value shr 6).toInt() and 0x3F))
      out.write(0x80 or (value.toInt() and 0x3F))
    }
  }

  private fun computeFlacCrc8(data: ByteArray): Int {
    var crc = 0
    for (b in data) {
      crc = crc xor (b.toInt() and 0xFF)
      for (bit in 0 until 8) {
        crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
      }
    }
    return crc
  }

  private fun computeFlacCrc16(data: ByteArray): Int {
    var crc = 0
    for (b in data) {
      crc = crc xor ((b.toInt() and 0xFF) shl 8)
      for (bit in 0 until 8) {
        crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x8005) and 0xFFFF else (crc shl 1) and 0xFFFF
      }
    }
    return crc
  }

  // ---------------------------------------------------------------------------
  // 6. AUDIOGRAM PRO / WAVEFORM VIDEO GENERATOR (MP4)
  // ---------------------------------------------------------------------------

  suspend fun exportAudiogramVideo(
    context: Context,
    audioBuffer: StereoPcmBuffer,
    style: AudiogramStyleConfig,
    coverArt: Bitmap?,
    subtitles: List<EditorSubtitleCue>,
    outFile: File,
    onProgress: (Int) -> Unit = {},
  ): Boolean =
    withContext(Dispatchers.IO) {
      if (audioBuffer.frameCount == 0) return@withContext false
      val w = (style.widthPx.coerceIn(480, 1080) and 0xFFFE)
      val h = (style.heightPx.coerceIn(480, 1920) and 0xFFFE)
      val fps = 24
      val durationSec = (audioBuffer.durationMs / 1000.0).coerceIn(1.0, 180.0)
      val totalFrames = (durationSec * fps).roundToInt().coerceAtLeast(fps)

      // Encode AAC audio track to temp file or directly into same muxer after configuring tracks
      val tempAudioAac = File(context.cacheDir, "audiogram_tmp_${System.currentTimeMillis()}.m4a")
      var videoEncoder: MediaCodec? = null
      var muxer: MediaMuxer? = null

      try {
        onProgress(5)
        val aacOk =
          AndroidAudioCodecBridge.encodePcmToAacM4a(
            buffer = audioBuffer,
            bitrateKbps = 192,
            outFile = tempAudioAac,
          )

        val vFormat =
          MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 3_600_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
          }

        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        videoEncoder = enc
        enc.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = enc.createInputSurface()
        enc.start()

        val videoOnlyFile = File(context.cacheDir, "audiogram_vid_${System.currentTimeMillis()}.mp4")
        val mx = MediaMuxer(videoOnlyFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = mx
        var vTrack = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()

        fun drainVideo(eos: Boolean) {
          if (eos) enc.signalEndOfInputStream()
          while (true) {
            val outIdx = enc.dequeueOutputBuffer(info, 10_000L)
            when {
              outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos) break
              outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                if (!muxerStarted) {
                  vTrack = mx.addTrack(enc.outputFormat)
                  mx.start()
                  muxerStarted = true
                }
              }
              outIdx >= 0 -> {
                val outBuf = enc.getOutputBuffer(outIdx)
                if (outBuf != null && info.size > 0 && muxerStarted && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                  outBuf.position(info.offset)
                  outBuf.limit(info.offset + info.size)
                  mx.writeSampleData(vTrack, outBuf, info)
                }
                enc.releaseOutputBuffer(outIdx, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
              }
            }
          }
        }

        val bgPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader =
              LinearGradient(
                0f,
                0f,
                w.toFloat(),
                h.toFloat(),
                style.bgStartArgb.toInt(),
                style.bgEndArgb.toInt(),
                Shader.TileMode.CLAMP,
              )
          }
        val accentColor = style.accentColorArgb.toInt()
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val wavePaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF38BDF8.toInt()
            strokeWidth = 5f
            setStyle(Paint.Style.STROKE)
            strokeCap = Paint.Cap.ROUND
          }
        val titlePaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = w * 0.048f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
          }
        val subPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD5E1.toInt()
            textSize = w * 0.028f
            textAlign = Paint.Align.CENTER
          }
        val captionPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = w * 0.036f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(8f, 0f, 3f, android.graphics.Color.BLACK)
          }
        val cardPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33000000
          }
        val glowPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 65
            setStyle(Paint.Style.STROKE)
            strokeWidth = 8f
          }

        val sr = audioBuffer.sampleRate
        val sliceBuf = FloatArray(1024)
        val smoothed = FloatArray(32)

        for (frameIdx in 0 until totalFrames) {
          val tSec = frameIdx.toFloat() / fps
          val timeMs = (tSec * 1000f).toLong()
          val sampleCenter = ((tSec * sr).toInt()).coerceIn(0, max(0, audioBuffer.frameCount - 1))
          val startS = max(0, sampleCenter - 512)
          for (k in 0 until 1024) {
            val sIdx = startS + k
            sliceBuf[k] =
              if (sIdx < audioBuffer.frameCount) 0.5f * (audioBuffer.left[sIdx] + audioBuffer.right[sIdx]) else 0f
          }
          val bands = AudioDspEngine.compute32BandSpectrum(sliceBuf, sr, 1024)
          for (b in 0 until 32) {
            smoothed[b] = smoothed[b] * 0.45f + bands[b] * 0.55f
          }

          val canvas: Canvas = surface.lockCanvas(null)
          try {
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

            // Album Cover Art Box
            val artSize = w * 0.34f
            val artLeft = (w - artSize) / 2f
            val artTop = h * 0.14f
            val artRect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize)
            val pulse = 1f + smoothed.take(8).average().toFloat() * 0.12f
            canvas.drawRoundRect(
              RectF(
                artRect.left - 10f * pulse,
                artRect.top - 10f * pulse,
                artRect.right + 10f * pulse,
                artRect.bottom + 10f * pulse,
              ),
              36f,
              36f,
              glowPaint,
            )
            if (coverArt != null) {
              canvas.save()
              val clipPath = Path().apply { addRoundRect(artRect, 28f, 28f, Path.Direction.CW) }
              canvas.clipPath(clipPath)
              canvas.drawBitmap(coverArt, null, Rect(artRect.left.toInt(), artRect.top.toInt(), artRect.right.toInt(), artRect.bottom.toInt()), null)
              canvas.restore()
            } else {
              canvas.drawRoundRect(artRect, 28f, 28f, cardPaint)
              canvas.drawText("🎙️", w / 2f, artRect.centerY() + 24f, titlePaint)
            }

            // Title & Subtitle
            canvas.drawText(style.title.take(38), w / 2f, artRect.bottom + h * 0.08f, titlePaint)
            canvas.drawText(style.subtitle.take(48), w / 2f, artRect.bottom + h * 0.125f, subPaint)

            // 32-Band Animated Spectrum Bars
            val specAreaW = w * 0.82f
            val specLeft = (w - specAreaW) / 2f
            val specBaseY = h * 0.77f
            val maxBarH = h * 0.16f
            val barSlot = specAreaW / 32f
            val barW = barSlot * 0.68f
            for (b in 0 until 32) {
              val bh = max(10f, smoothed[b] * maxBarH)
              val bx = specLeft + b * barSlot
              barPaint.alpha = (160 + (smoothed[b] * 95f).toInt()).coerceIn(140, 255)
              canvas.drawRoundRect(RectF(bx, specBaseY - bh, bx + barW, specBaseY), 8f, 8f, barPaint)
            }

            // Live Oscilloscope Waveform Line
            val waveY = h * 0.84f
            val wavePath = Path()
            for (p in 0 until 64) {
              val idx = (p * 16).coerceAtMost(1023)
              val x = specLeft + (p / 63f) * specAreaW
              val y = waveY + sliceBuf[idx] * (h * 0.06f)
              if (p == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
            }
            canvas.drawPath(wavePath, wavePaint)

            // Optional SRT Subtitle Burn-in
            if (style.includeSubtitles && subtitles.isNotEmpty()) {
              val cue = subtitles.firstOrNull { timeMs in it.startMs..it.endMs }
              if (cue != null && cue.text.isNotBlank()) {
                val layout =
                  StaticLayout.Builder.obtain(cue.text, 0, cue.text.length, captionPaint, (w * 0.84f).toInt())
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .build()
                canvas.save()
                canvas.translate(w * 0.08f, h * 0.90f - layout.height / 2f)
                layout.draw(canvas)
                canvas.restore()
              }
            }

            // Progress Timestamp
            val curStr = String.format(Locale.US, "%02d:%02d", (timeMs / 1000) / 60, (timeMs / 1000) % 60)
            val totStr = String.format(Locale.US, "%02d:%02d", (audioBuffer.durationMs / 1000) / 60, (audioBuffer.durationMs / 1000) % 60)
            canvas.drawText("$curStr / $totStr", w / 2f, h * 0.96f, subPaint)
          } finally {
            surface.unlockCanvasAndPost(canvas)
          }
          drainVideo(false)
          if (frameIdx % 4 == 0) {
            onProgress(10 + ((frameIdx + 1) * 75) / totalFrames)
          }
        }
        drainVideo(true)
        runCatching {
          mx.stop()
          mx.release()
          muxer = null
        }
        runCatching {
          enc.stop()
          enc.release()
          videoEncoder = null
        }

        // Mux videoOnlyFile + tempAudioAac -> outFile
        if (aacOk && tempAudioAac.exists()) {
          muxVideoAndAudioTracks(videoOnlyFile, tempAudioAac, outFile)
          videoOnlyFile.delete()
        } else {
          videoOnlyFile.copyTo(outFile, overwrite = true)
          videoOnlyFile.delete()
        }
        onProgress(100)
        outFile.exists() && outFile.length() > 0L
      } catch (_: Exception) {
        false
      } finally {
        tempAudioAac.delete()
        runCatching {
          videoEncoder?.stop()
          videoEncoder?.release()
        }
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
      }
    }

  private fun muxVideoAndAudioTracks(videoFile: File, audioFile: File, outFile: File) {
    val vExt = android.media.MediaExtractor()
    val aExt = android.media.MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
      vExt.setDataSource(videoFile.absolutePath)
      aExt.setDataSource(audioFile.absolutePath)
      var vIdx = -1
      var aIdx = -1
      var vFmt: MediaFormat? = null
      var aFmt: MediaFormat? = null
      for (i in 0 until vExt.trackCount) {
        val f = vExt.getTrackFormat(i)
        if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
          vIdx = i
          vFmt = f
          break
        }
      }
      for (i in 0 until aExt.trackCount) {
        val f = aExt.getTrackFormat(i)
        if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
          aIdx = i
          aFmt = f
          break
        }
      }
      if (vFmt == null) return
      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val mv = muxer.addTrack(vFmt)
      val ma = if (aFmt != null) muxer.addTrack(aFmt) else -1
      muxer.start()

      val buf = ByteBuffer.allocateDirect(512 * 1024)
      val info = MediaCodec.BufferInfo()

      vExt.selectTrack(vIdx)
      while (true) {
        val size = vExt.readSampleData(buf, 0)
        if (size < 0) break
        info.offset = 0
        info.size = size
        info.presentationTimeUs = vExt.sampleTime
        info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(vExt.sampleFlags)
        muxer.writeSampleData(mv, buf, info)
        vExt.advance()
      }

      if (ma >= 0 && aIdx >= 0) {
        aExt.selectTrack(aIdx)
        while (true) {
          val size = aExt.readSampleData(buf, 0)
          if (size < 0) break
          info.offset = 0
          info.size = size
          info.presentationTimeUs = aExt.sampleTime
          info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(aExt.sampleFlags)
          muxer.writeSampleData(ma, buf, info)
          aExt.advance()
        }
      }
    } finally {
      runCatching { vExt.release() }
      runCatching { aExt.release() }
      runCatching {
        muxer?.stop()
        muxer?.release()
      }
    }
  }
}

package com.example.editor.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Live Studio Voice & Voiceover Recorder backed by Android [AudioRecord] with real-time dBFS & 32-Band FFT meter.
 * Caller must ensure Manifest.permission.RECORD_AUDIO is granted prior to calling [recordUntilStopped].
 */
class LiveStudioAudioRecorder {

  private val _liveMeterDb = MutableStateFlow(-60f)
  val liveMeterDb: StateFlow<Float> = _liveMeterDb.asStateFlow()

  private val _liveSpectrum = MutableStateFlow(List(32) { 0f })
  val liveSpectrum: StateFlow<List<Float>> = _liveSpectrum.asStateFlow()

  private val _elapsedMs = MutableStateFlow(0L)
  val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

  @Volatile private var recordingActive = false

  @SuppressLint("MissingPermission")
  suspend fun recordUntilStopped(
    sampleRate: Int = 44100,
    liveCleanHum: Boolean = true,
    maxSeconds: Int = 180,
  ): StereoPcmBuffer? =
    withContext(Dispatchers.IO) {
      val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
      if (minBuf <= 0) return@withContext null

      val audioRecord =
        runCatching {
          AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(
              AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            )
            .setBufferSizeInBytes(max(minBuf * 2, 4096))
            .build()
        }.getOrNull() ?: return@withContext null

      if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
        audioRecord.release()
        return@withContext null
      }

      val samples = ArrayList<Float>(sampleRate * 10)
      val readBuf = ShortArray(1024)
      val floatSlice = FloatArray(1024)
      val maxSamples = sampleRate * maxSeconds

      recordingActive = true
      _elapsedMs.value = 0L
      val startWall = System.currentTimeMillis()

      try {
        audioRecord.startRecording()
        while (recordingActive && isActive && samples.size < maxSamples) {
          val nRead = audioRecord.read(readBuf, 0, readBuf.size)
          if (nRead > 0) {
            var sumSq = 0.0
            for (i in 0 until nRead) {
              val f = readBuf[i] / 32768f
              samples.add(f)
              floatSlice[i] = f
              sumSq += f * f
            }
            val rms = sqrt(sumSq / nRead).toFloat()
            val db = (20f * kotlin.math.log10(rms + 1e-5f)).coerceIn(-60f, 0f)
            _liveMeterDb.value = db
            _elapsedMs.value = System.currentTimeMillis() - startWall
            if (nRead >= 512) {
              _liveSpectrum.value = AudioDspEngine.compute32BandSpectrum(floatSlice.copyOf(nRead), sampleRate, 512)
            }
          }
        }
      } finally {
        recordingActive = false
        runCatching { audioRecord.stop() }
        runCatching { audioRecord.release() }
        _liveMeterDb.value = -60f
        _liveSpectrum.value = List(32) { 0f }
      }

      if (samples.isEmpty()) return@withContext null
      val mono = samples.toFloatArray()
      var captured = StereoPcmBuffer(mono, mono.copyOf(), sampleRate)
      if (liveCleanHum) {
        captured = AudioDspEngine.applyHumNotchFilter(captured, HumNotchMode.BOTH_50_60)
        captured = AudioDspEngine.applySpectralNoiseSubtraction(captured, 0.35f)
      }
      captured
    }

  fun stopRecording() {
    recordingActive = false
  }
}

/**
 * Android TextToSpeech (TTS) Audio Synthesis Bridge for Arabic & English voiceover generation.
 */
class AndroidTtsSynthesisBridge(private val context: Context) {

  private var tts: TextToSpeech? = null
  private var ready = false

  suspend fun synthesizeTextToWav(
    text: String,
    languageTag: String = "ar",
    speechRate: Float = 1.0f,
    pitch: Float = 1.0f,
    outFile: File,
  ): Boolean =
    withContext(Dispatchers.Main) {
      if (text.isBlank()) return@withContext false
      val initDone = CompletableDeferred<Boolean>()
      if (tts == null || !ready) {
        tts =
          TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            initDone.complete(ready)
          }
        if (!initDone.await()) return@withContext false
      }

      val engine = tts ?: return@withContext false
      val locale =
        if (languageTag.startsWith("ar")) Locale.forLanguageTag("ar-SA") else Locale.US
      engine.language = locale
      engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
      engine.setPitch(pitch.coerceIn(0.5f, 2.0f))

      val uttId = "videhatak_tts_${UUID.randomUUID()}"
      val synthDone = CompletableDeferred<Boolean>()
      engine.setOnUtteranceProgressListener(
        object : UtteranceProgressListener() {
          override fun onStart(utteranceId: String?) {}
          override fun onDone(utteranceId: String?) {
            if (utteranceId == uttId) synthDone.complete(true)
          }
          @Deprecated("Deprecated in Java")
          override fun onError(utteranceId: String?) {
            if (utteranceId == uttId) synthDone.complete(false)
          }
          override fun onError(utteranceId: String?, errorCode: Int) {
            if (utteranceId == uttId) synthDone.complete(false)
          }
        }
      )

      val params = Bundle()
      val res = engine.synthesizeToFile(text, params, outFile, uttId)
      if (res != TextToSpeech.SUCCESS) return@withContext false
      val ok = synthDone.await()
      ok && outFile.exists() && outFile.length() > 44L
    }

  suspend fun speakPreview(text: String, languageTag: String = "ar", speechRate: Float = 1.0f, pitch: Float = 1.0f): Boolean =
    withContext(Dispatchers.Main) {
      val initDone = CompletableDeferred<Boolean>()
      if (tts == null || !ready) {
        tts =
          TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            initDone.complete(ready)
          }
        if (!initDone.await()) return@withContext false
      }
      val engine = tts ?: return@withContext false
      engine.language = if (languageTag.startsWith("ar")) Locale.forLanguageTag("ar-SA") else Locale.US
      engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
      engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
      engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "preview_${System.currentTimeMillis()}") == TextToSpeech.SUCCESS
    }

  fun release() {
    runCatching {
      tts?.stop()
      tts?.shutdown()
    }
    tts = null
    ready = false
  }
}

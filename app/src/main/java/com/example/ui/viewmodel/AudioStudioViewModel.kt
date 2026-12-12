package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.editor.EditorSubtitleCue
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.audio.AudioAnalysisReport
import com.example.editor.audio.AudioCreativeGenerators
import com.example.editor.audio.AudioDspChainConfig
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.AudioExportFileResult
import com.example.editor.audio.AudioExportFormat
import com.example.editor.audio.AudioId3Metadata
import com.example.editor.audio.AudiogramStyleConfig
import com.example.editor.audio.BuiltInSfxType
import com.example.editor.audio.HumNotchMode
import com.example.editor.audio.LiveStudioAudioRecorder
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.SoundscapePreset
import com.example.editor.audio.StereoPcmBuffer
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AudioMergeQueueItem(
  val id: String,
  val title: String,
  val buffer: StereoPcmBuffer,
)

data class AudioStudioUiState(
  val sourceTitle: String = "لم يتم تحميل ملف صوتي بعد",
  val hasActiveAudio: Boolean = false,
  val canRestoreOriginal: Boolean = false,
  val analysis: AudioAnalysisReport = AudioAnalysisReport(),
  val liveSpectrum: List<Float> = List(32) { 0f },
  val isPlaying: Boolean = false,
  val playheadMs: Long = 0L,
  val totalDurationMs: Long = 0L,
  val cutterStartMs: Long = 0L,
  val cutterEndMs: Long = 0L,
  val mergeQueue: List<AudioMergeQueueItem> = emptyList(),
  val secondaryMusicTitle: String = "",
  val hasSecondaryMusic: Boolean = false,
  val exportFormat: AudioExportFormat = AudioExportFormat.MP3,
  val bitrateKbps: Int = 192,
  val sampleRateHz: Int = 44100,
  val id3Metadata: AudioId3Metadata = AudioId3Metadata(),
  val dspConfig: AudioDspChainConfig = AudioDspChainConfig(),
  val isRecording: Boolean = false,
  val recordingMeterDb: Float = -60f,
  val recordingElapsedMs: Long = 0L,
  val liveCleanHumOnRecord: Boolean = true,
  val ttsText: String = "مرحباً بكم في استوديو فيديوهاتك الاحترافي لصناعة الصوت والمحتوى العربي.",
  val ttsLanguageTag: String = "ar",
  val ttsSpeed: Float = 1.0f,
  val ttsPitch: Float = 1.0f,
  val loopTargetSeconds: Int = 45,
  val soundscapeDurationSec: Int = 12,
  val soundscapeBpm: Int = 84,
  val audiogramStyle: AudiogramStyleConfig = AudiogramStyleConfig(),
  val audiogramSubtitleText: String = "",
  val libraryMedia: List<MediaAsset> = emptyList(),
  val isBusy: Boolean = false,
  val progressPercent: Int = 0,
  val progressLabel: String = "",
  val lastExportResult: AudioExportFileResult? = null,
  val lastAudiogramUri: String? = null,
  val statusMessage: String? = null,
)

class AudioStudioViewModel(
  application: Application,
  private val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val _uiState = MutableStateFlow(AudioStudioUiState())
  val uiState: StateFlow<AudioStudioUiState> = _uiState.asStateFlow()

  private var originalBuffer: StereoPcmBuffer? = null
  private var activeBuffer: StereoPcmBuffer? = null
  private var secondaryMusicBuffer: StereoPcmBuffer? = null

  private var exoPlayer: ExoPlayer? = null
  private var playheadJob: Job? = null
  private var previewWavFile: File? = null

  private val studioRecorder = LiveStudioAudioRecorder()
  private var recordJob: Job? = null
  private val ttsBridge = AndroidTtsSynthesisBridge(application)

  init {
    viewModelScope.launch {
      mediaRepository.allMediaFlow.collect { media ->
        _uiState.update { it.copy(libraryMedia = media) }
      }
    }
    viewModelScope.launch {
      studioRecorder.liveMeterDb.collect { db ->
        if (_uiState.value.isRecording) {
          _uiState.update { it.copy(recordingMeterDb = db) }
        }
      }
    }
    viewModelScope.launch {
      studioRecorder.liveSpectrum.collect { spec ->
        if (_uiState.value.isRecording) {
          _uiState.update { it.copy(liveSpectrum = spec) }
        }
      }
    }
    viewModelScope.launch {
      studioRecorder.elapsedMs.collect { ms ->
        if (_uiState.value.isRecording) {
          _uiState.update { it.copy(recordingElapsedMs = ms) }
        }
      }
    }
  }

  private fun obtainPlayer(): ExoPlayer {
    exoPlayer?.let { return it }
    return ExoPlayer.Builder(getApplication()).build().apply {
      addListener(
        object : Player.Listener {
          override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startPlaybackMeterJob() else playheadJob?.cancel()
          }

          override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
              seekTo(0L)
              pause()
              _uiState.update {
                it.copy(
                  isPlaying = false,
                  playheadMs = 0L,
                  liveSpectrum = it.analysis.spectrum32Bands,
                )
              }
            }
          }
        }
      )
      exoPlayer = this
    }
  }

  private fun startPlaybackMeterJob() {
    playheadJob?.cancel()
    playheadJob =
      viewModelScope.launch {
        while (isActive) {
          val player = exoPlayer ?: break
          val posMs = player.currentPosition.coerceAtLeast(0L)
          val buf = activeBuffer
          val spec =
            if (buf != null && buf.frameCount >= 512) {
              val centerFrame = ((posMs / 1000.0) * buf.sampleRate).toInt().coerceIn(0, buf.frameCount - 1)
              val start = max(0, centerFrame - 512)
              val sliceLen = min(1024, buf.frameCount - start)
              val slice = FloatArray(sliceLen) { idx ->
                0.5f * (buf.left[start + idx] + buf.right[start + idx])
              }
              AudioDspEngine.compute32BandSpectrum(slice, buf.sampleRate, 1024)
            } else {
              _uiState.value.liveSpectrum
            }
          _uiState.update { it.copy(playheadMs = posMs, liveSpectrum = spec) }
          delay(60L)
        }
      }
  }

  fun togglePlayPause() {
    val buf = activeBuffer ?: return
    val player = obtainPlayer()
    if (player.mediaItemCount == 0) {
      preparePreviewPlayer(buf)
    }
    if (player.isPlaying) player.pause() else player.play()
  }

  fun seekToMs(ms: Long) {
    val player = exoPlayer ?: return
    val clamped = ms.coerceIn(0L, _uiState.value.totalDurationMs.coerceAtLeast(1L))
    player.seekTo(clamped)
    _uiState.update { it.copy(playheadMs = clamped) }
  }

  private fun preparePreviewPlayer(buffer: StereoPcmBuffer) {
    viewModelScope.launch {
      val wav =
        withContext(Dispatchers.IO) {
          val dir = File(getApplication<Application>().cacheDir, "audio_preview").apply { mkdirs() }
          previewWavFile?.delete()
          File(dir, "preview_${System.currentTimeMillis()}.wav").also { f ->
            f.writeBytes(AudioCreativeGenerators.writeWavBytes(buffer))
            previewWavFile = f
          }
        }
      val player = obtainPlayer()
      player.setMediaItem(MediaItem.fromUri(Uri.fromFile(wav)))
      player.prepare()
    }
  }

  fun loadMediaFromUri(uri: Uri, overrideTitle: String? = null) {
    viewModelScope.launch {
      setBusy(true, 20, "جاري استخراج الصوت وتحليل الطيف...")
      val title = overrideTitle?.takeIf { it.isNotBlank() } ?: resolveUriDisplayName(uri)
      val decoded = AndroidAudioCodecBridge.decodeUriToStereoPcm(getApplication(), uri, targetSampleRate = _uiState.value.sampleRateHz)
      if (decoded == null || decoded.frameCount == 0) {
        setBusy(false, 0, "")
        setStatus("تعذّر استخراج الصوت من الملف المحدد")
        return@launch
      }
      originalBuffer = decoded.copy()
      setActiveBuffer(decoded, title = title, canRestore = false, status = "تم تحميل \"$title\" وتحليل الطيف والضجيج بنجاح")
      setBusy(false, 100, "")
    }
  }

  fun loadSecondaryMusicUri(uri: Uri) {
    viewModelScope.launch {
      setBusy(true, 25, "تحميل مسار الموسيقى للـ Ducking والدمج...")
      val title = resolveUriDisplayName(uri)
      val decoded = AndroidAudioCodecBridge.decodeUriToStereoPcm(getApplication(), uri, targetSampleRate = _uiState.value.sampleRateHz)
      setBusy(false, 0, "")
      if (decoded == null || decoded.frameCount == 0) {
        setStatus("تعذّر فك ترميز مسار الموسيقى")
        return@launch
      }
      secondaryMusicBuffer = decoded
      _uiState.update {
        it.copy(
          secondaryMusicTitle = title,
          hasSecondaryMusic = true,
          statusMessage = "تم ربط موسيقى الخلفية \"$title\" لـ Auto-Ducking والـ Bumper Mixer",
        )
      }
    }
  }

  fun addToMergeQueue(uri: Uri) {
    viewModelScope.launch {
      setBusy(true, 30, "فك ترميز المقطع لإضافته لقائمة الدمج...")
      val title = resolveUriDisplayName(uri)
      val decoded = AndroidAudioCodecBridge.decodeUriToStereoPcm(getApplication(), uri, targetSampleRate = _uiState.value.sampleRateHz)
      setBusy(false, 0, "")
      if (decoded == null || decoded.frameCount == 0) {
        setStatus("تعذّر قراءة المقطع الصوتي")
        return@launch
      }
      val item = AudioMergeQueueItem(id = "${System.currentTimeMillis()}_${_uiState.value.mergeQueue.size}", title = title, buffer = decoded)
      _uiState.update {
        it.copy(
          mergeQueue = it.mergeQueue + item,
          statusMessage = "تمت إضافة \"$title\" لقائمة الدمج (${it.mergeQueue.size + 1} مقاطع)",
        )
      }
    }
  }

  fun addActiveBufferToMergeQueue() {
    val buf = activeBuffer ?: return
    val item = AudioMergeQueueItem(id = "${System.currentTimeMillis()}_active", title = _uiState.value.sourceTitle, buffer = buf.copy())
    _uiState.update {
      it.copy(
        mergeQueue = it.mergeQueue + item,
        statusMessage = "تمت إضافة المقطع الحالي إلى طابور الدمج (${it.mergeQueue.size + 1})",
      )
    }
  }

  fun removeFromMergeQueue(id: String) {
    _uiState.update { st -> st.copy(mergeQueue = st.mergeQueue.filterNot { it.id == id }) }
  }

  fun mergeQueueWithAutoCrossfade() {
    val q = _uiState.value.mergeQueue
    if (q.size < 2) {
      setStatus("أضف مقطعين على الأقل لدمجهما بتداخل 200ms")
      return
    }
    viewModelScope.launch {
      setBusy(true, 45, "دمج المقاطع مع تداخل صوتي ناعم 200ms...")
      val merged =
        withContext(Dispatchers.Default) {
          val baseSr = q.first().buffer.sampleRate
          val normalized = q.map { AndroidAudioCodecBridge.resampleBuffer(it.buffer, baseSr) }
          AudioDspEngine.mergeWithCrossfade(normalized, crossfadeMs = 200)
        }
      originalBuffer = merged.copy()
      setActiveBuffer(merged, title = "دمج_${q.size}_مقاطع_200ms", canRestore = false, status = "تم دمج ${q.size} مقاطع بتداخل صوتي ناعم 200ms تلقائياً")
      setBusy(false, 100, "")
    }
  }

  fun updateCutterRange(startMs: Long, endMs: Long) {
    val maxDur = _uiState.value.totalDurationMs.coerceAtLeast(1000L)
    val s = startMs.coerceIn(0L, max(0L, maxDur - 250L))
    val e = endMs.coerceIn(s + 250L, maxDur)
    _uiState.update { it.copy(cutterStartMs = s, cutterEndMs = e) }
  }

  fun applyCutRange() {
    val buf = activeBuffer ?: return
    val st = _uiState.value
    viewModelScope.launch {
      setBusy(true, 40, "قص المقطع الصوتي المحدد...")
      val sliced = withContext(Dispatchers.Default) { AndroidAudioCodecBridge.sliceBufferMs(buf, st.cutterStartMs, st.cutterEndMs) }
      val withFade = withContext(Dispatchers.Default) { AudioDspEngine.applyFadeInOut(sliced, 15, 25) }
      setActiveBuffer(withFade, title = "${st.sourceTitle}_مقصوص", canRestore = true, status = "تم قص المقطع إلى ${withFade.durationMs / 1000.0} ثانية")
      setBusy(false, 100, "")
    }
  }

  fun cutRingtone30s() {
    val buf = activeBuffer ?: return
    val st = _uiState.value
    val startMs = st.cutterStartMs.coerceIn(0L, max(0L, buf.durationMs - 1000L))
    val endMs = min(buf.durationMs, startMs + 30_000L)
    viewModelScope.launch {
      setBusy(true, 45, "تجهيز نغمة رنين احترافية (30 ثانية)...")
      val sliced = withContext(Dispatchers.Default) { AndroidAudioCodecBridge.sliceBufferMs(buf, startMs, endMs) }
      val polished =
        withContext(Dispatchers.Default) {
          val faded = AudioDspEngine.applyFadeInOut(sliced, fadeInMs = 350, fadeOutMs = 900)
          AudioDspEngine.normalizeToLufs(faded, targetLufs = -14f)
        }
      _uiState.update { it.copy(cutterStartMs = startMs, cutterEndMs = endMs) }
      setActiveBuffer(polished, title = "نغمة_رنين_30s", canRestore = true, status = "تم قص نغمة الرنين (${polished.durationMs / 1000} ث) وتلاشيها وتطبيعها عند -14 LUFS")
      setBusy(false, 100, "")
    }
  }

  fun applySilenceJumpCutNow() {
    val buf = activeBuffer ?: return
    viewModelScope.launch {
      setBusy(true, 45, "تحليل الصمت بالـ PCM وتنفيذ Jump-Cut...")
      val (cutBuf, removedCount) =
        withContext(Dispatchers.Default) {
          AudioDspEngine.removeSilenceJumpCut(
            buf,
            thresholdDb = _uiState.value.dspConfig.silenceThresholdDb,
            minSilenceMs = _uiState.value.dspConfig.minSilenceMs,
          )
        }
      setBusy(false, 100, "")
      if (removedCount == 0) {
        setStatus("لم يتم رصد فترات صمت طويلة قابلة للقص")
      } else {
        setActiveBuffer(cutBuf, title = _uiState.value.sourceTitle, canRestore = true, status = "تم حذف $removedCount فترة صمت بذكاء Jump-Cut")
      }
    }
  }

  fun updateDspConfig(transform: (AudioDspChainConfig) -> AudioDspChainConfig) {
    _uiState.update { it.copy(dspConfig = transform(it.dspConfig)) }
  }

  fun applyFullDspChain() {
    val base = originalBuffer ?: activeBuffer ?: return
    val cfg = _uiState.value.dspConfig
    viewModelScope.launch {
      setBusy(true, 45, "تطبيق سلسلة هندسة الصوت والـ DSP...")
      val processed = withContext(Dispatchers.Default) { AudioDspEngine.processDspChain(base, cfg) }
      setActiveBuffer(processed, title = _uiState.value.sourceTitle, canRestore = true, status = "تم تطبيق معالجة الصوت وتحديث قياسات LUFS والطيف")
      setBusy(false, 100, "")
    }
  }

  fun applyOneTapPodcastMaster() {
    val base = originalBuffer ?: activeBuffer ?: return
    _uiState.update {
      it.copy(
        dspConfig =
          it.dspConfig.copy(
            podcastMasterOneTap = true,
            humNotchMode = HumNotchMode.BOTH_50_60,
            deEsserAmount = 0.45f,
            spectralNoiseReduction = 0.38f,
            compressorEnabled = true,
            lufsTarget = LufsTargetPreset.PODCAST,
          )
      )
    }
    viewModelScope.launch {
      setBusy(true, 50, "تشغيل ماسترينج البودكاست بضغطة واحدة (-16 LUFS)...")
      val processed = withContext(Dispatchers.Default) { AudioDspEngine.processDspChain(base, _uiState.value.dspConfig) }
      setActiveBuffer(processed, title = "${_uiState.value.sourceTitle}_PodcastMaster", canRestore = true, status = "تم ماسترينج البودكاست بنجاح (-16 LUFS · De-Ess · Noise Clean)")
      setBusy(false, 100, "")
    }
  }

  fun applyAutoDuckingMix() {
    val voice = activeBuffer
    val music = secondaryMusicBuffer
    if (voice == null) {
      setStatus("حمّل مقطع الصوت/الكلام الأساسي أولاً")
      return
    }
    viewModelScope.launch {
      setBusy(true, 45, "تطبيق Auto Audio Ducking لخفض الموسيقى أثناء الكلام...")
      val bed =
        music
          ?: withContext(Dispatchers.Default) {
            AudioCreativeGenerators.generateSoundscape(
              SoundscapePreset.LOFI_CHORDS,
              durationSeconds = ((voice.durationMs / 1000L).toInt() + 2).coerceIn(4, 90),
              bpm = _uiState.value.soundscapeBpm,
              sampleRate = voice.sampleRate,
            )
          }
      val mixed = withContext(Dispatchers.Default) { AudioDspEngine.mixWithAutoDucking(voice, bed) }
      setActiveBuffer(mixed, title = "${_uiState.value.sourceTitle}_DuckedMix", canRestore = true, status = "تم خفض الموسيقى تلقائياً أثناء الكلام (Auto Audio Ducking)")
      setBusy(false, 100, "")
    }
  }

  fun resetToOriginalAudio() {
    val orig = originalBuffer ?: return
    _uiState.update { it.copy(dspConfig = AudioDspChainConfig()) }
    viewModelScope.launch {
      setActiveBuffer(orig.copy(), title = _uiState.value.sourceTitle, canRestore = false, status = "تمت استعادة الصوت الأصلي قبل المعالجة")
    }
  }

  fun toggleRecording() {
    if (_uiState.value.isRecording) {
      studioRecorder.stopRecording()
      return
    }
    _uiState.update { it.copy(isRecording = true, recordingElapsedMs = 0L, statusMessage = "بدأ التسجيل من الميكروفون...") }
    recordJob =
      viewModelScope.launch {
        val captured =
          studioRecorder.recordUntilStopped(
            sampleRate = _uiState.value.sampleRateHz.coerceIn(22050, 48000),
            liveCleanHum = _uiState.value.liveCleanHumOnRecord,
          )
        _uiState.update { it.copy(isRecording = false) }
        if (captured != null && captured.frameCount > 0) {
          originalBuffer = captured.copy()
          setActiveBuffer(
            captured,
            title = "تسجيل_استوديو_${System.currentTimeMillis() % 10000}",
            canRestore = false,
            status = "تم حفظ التسجيل الصوتي (${captured.durationMs / 1000.0} ث) وتحليله",
          )
        } else {
          setStatus("لم يتم التقاط صوت كافٍ من الميكروفون")
        }
      }
  }

  fun setLiveCleanHumOnRecord(enabled: Boolean) {
    _uiState.update { it.copy(liveCleanHumOnRecord = enabled) }
  }

  fun extendCurrentLoop() {
    val buf = activeBuffer ?: return
    val targetMs = (_uiState.value.loopTargetSeconds.coerceIn(5, 300) * 1000L)
    viewModelScope.launch {
      setBusy(true, 45, "تمديد الخلفية الموسيقية بدون انقطاع (Seamless Loop)...")
      val extended = withContext(Dispatchers.Default) { AudioCreativeGenerators.extendAudioLoopSeamlessly(buf, targetMs) }
      setActiveBuffer(extended, title = "${_uiState.value.sourceTitle}_Loop_${_uiState.value.loopTargetSeconds}s", canRestore = true, status = "تم تمديد الحلقة الصوتية بنعومة إلى ${_uiState.value.loopTargetSeconds} ثانية")
      setBusy(false, 100, "")
    }
  }

  fun generateProceduralSoundscape(preset: SoundscapePreset) {
    val durSec = _uiState.value.soundscapeDurationSec.coerceIn(3, 90)
    val bpm = _uiState.value.soundscapeBpm
    viewModelScope.launch {
      setBusy(true, 45, "توليد ${preset.labelAr}...")
      val buf =
        withContext(Dispatchers.Default) {
          AudioCreativeGenerators.generateSoundscape(preset, durationSeconds = durSec, bpm = bpm, sampleRate = _uiState.value.sampleRateHz)
        }
      originalBuffer = buf.copy()
      setActiveBuffer(buf, title = preset.labelAr, canRestore = false, status = "تم توليد \"${preset.labelAr}\" بنجاح (${durSec} ث)")
      setBusy(false, 100, "")
    }
  }

  fun generateBuiltInSfx(type: BuiltInSfxType) {
    viewModelScope.launch {
      setBusy(true, 40, "توليد مؤثر ${type.labelAr}...")
      val sfx = withContext(Dispatchers.Default) { AudioCreativeGenerators.generateBuiltInSfx(type, _uiState.value.sampleRateHz) }
      originalBuffer = sfx.copy()
      setActiveBuffer(sfx, title = "SFX_${type.name}", canRestore = false, status = "تم توليد المؤثر الصوتي \"${type.labelAr}\"")
      setBusy(false, 100, "")
    }
  }

  fun mixBumperOutroIntro(sfxType: BuiltInSfxType) {
    val voice = activeBuffer
    val bed = secondaryMusicBuffer
    viewModelScope.launch {
      setBusy(true, 50, "خلط Audio Bumper (صوت + مؤثر + موسيقى + Ducking)...")
      val mixed =
        withContext(Dispatchers.Default) {
          val sfx = AudioCreativeGenerators.generateBuiltInSfx(sfxType, _uiState.value.sampleRateHz)
          val durMs = max(8000L, (voice?.durationMs ?: 0L) + 1500L).coerceAtMost(35_000L)
          AudioCreativeGenerators.mixAudioBumper(voice, sfx, bed, targetDurationMs = durMs, sampleRate = _uiState.value.sampleRateHz)
        }
      setActiveBuffer(mixed, title = "Audio_Bumper_Mix", canRestore = true, status = "تم إنتاج Audio Bumper احترافي مع خفض تلقائي للموسيقى")
      setBusy(false, 100, "")
    }
  }

  fun updateTtsConfig(text: String? = null, lang: String? = null, speed: Float? = null, pitch: Float? = null) {
    _uiState.update {
      it.copy(
        ttsText = text ?: it.ttsText,
        ttsLanguageTag = lang ?: it.ttsLanguageTag,
        ttsSpeed = speed ?: it.ttsSpeed,
        ttsPitch = pitch ?: it.ttsPitch,
      )
    }
  }

  fun speakTtsPreview() {
    val st = _uiState.value
    viewModelScope.launch {
      val ok = ttsBridge.speakPreview(st.ttsText, st.ttsLanguageTag, st.ttsSpeed, st.ttsPitch)
      if (!ok) setStatus("محرك القراءة الصوتية غير مهيأ على هذا الجهاز")
    }
  }

  fun synthesizeTtsToStudio() {
    val st = _uiState.value
    if (st.ttsText.isBlank()) {
      setStatus("أدخل النص المطلوب تحويله لصوت أولاً")
      return
    }
    viewModelScope.launch {
      setBusy(true, 35, "تحويل النص إلى صوت بشري (TextToSpeech)...")
      val outDir = File(getApplication<Application>().cacheDir, "tts_synth").apply { mkdirs() }
      val outFile = File(outDir, "tts_${System.currentTimeMillis()}.wav")
      val ok = ttsBridge.synthesizeTextToWav(st.ttsText, st.ttsLanguageTag, st.ttsSpeed, st.ttsPitch, outFile)
      if (!ok) {
        setBusy(false, 0, "")
        setStatus("تعذّر توليد ملف الصوت من النص — تحقق من تثبيت محرك TTS")
        return@launch
      }
      val decoded = AndroidAudioCodecBridge.decodeUriToStereoPcm(getApplication(), Uri.fromFile(outFile), st.sampleRateHz)
      setBusy(false, 100, "")
      if (decoded != null && decoded.frameCount > 0) {
        originalBuffer = decoded.copy()
        setActiveBuffer(decoded, title = "TTS_تعليق_صوتي", canRestore = false, status = "تم تحويل النص إلى ملف صوتي جاهز للدمج والمعالجة")
      } else {
        setStatus("فشل قراءة الملف الناتج من TTS")
      }
    }
  }

  fun setExportConfig(format: AudioExportFormat? = null, bitrateKbps: Int? = null, sampleRateHz: Int? = null) {
    _uiState.update {
      it.copy(
        exportFormat = format ?: it.exportFormat,
        bitrateKbps = bitrateKbps ?: it.bitrateKbps,
        sampleRateHz = sampleRateHz ?: it.sampleRateHz,
      )
    }
  }

  fun updateId3Metadata(transform: (AudioId3Metadata) -> AudioId3Metadata) {
    _uiState.update { it.copy(id3Metadata = transform(it.id3Metadata)) }
  }

  fun updateCreativeParams(loopSec: Int? = null, soundSec: Int? = null, bpm: Int? = null) {
    _uiState.update {
      it.copy(
        loopTargetSeconds = loopSec ?: it.loopTargetSeconds,
        soundscapeDurationSec = soundSec ?: it.soundscapeDurationSec,
        soundscapeBpm = bpm ?: it.soundscapeBpm,
      )
    }
  }

  fun updateAudiogramConfig(
    title: String? = null,
    subtitle: String? = null,
    includeSubtitles: Boolean? = null,
    subtitleText: String? = null,
    accentArgb: Long? = null,
  ) {
    _uiState.update { st ->
      st.copy(
        audiogramStyle =
          st.audiogramStyle.copy(
            title = title ?: st.audiogramStyle.title,
            subtitle = subtitle ?: st.audiogramStyle.subtitle,
            includeSubtitles = includeSubtitles ?: st.audiogramStyle.includeSubtitles,
            accentColorArgb = accentArgb ?: st.audiogramStyle.accentColorArgb,
          ),
        audiogramSubtitleText = subtitleText ?: st.audiogramSubtitleText,
      )
    }
  }

  fun exportCurrentAudio() {
    val buf = activeBuffer ?: return
    val st = _uiState.value
    viewModelScope.launch {
      setBusy(true, 10, "بدء تحويل وتصدير الصوت (${st.exportFormat.labelAr})...")
      val settings = settingsRepository.settingsFlow.first()
      val result =
        AndroidAudioCodecBridge.encodeStereoPcmToFormat(
          context = getApplication(),
          buffer = buf,
          format = st.exportFormat,
          bitrateKbps = st.bitrateKbps,
          targetSampleRate = st.sampleRateHz,
          metadata = st.id3Metadata.copy(title = st.id3Metadata.title.ifBlank { st.sourceTitle }),
          fileBaseName = st.id3Metadata.title.ifBlank { st.sourceTitle },
          saveFolderUriString = settings.saveFolderUri,
        ) { pct ->
          _uiState.update { it.copy(progressPercent = pct) }
        }
      setBusy(false, 100, "")
      if (result != null) {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "AUDIO_EXPORT_${result.format.name}",
            title = result.displayName,
            details = "${st.bitrateKbps}kbps · ${st.sampleRateHz}Hz · ${result.sizeBytes / 1024} KB",
            status = "SUCCESS",
            bytesProcessed = result.sizeBytes,
            durationMs = buf.durationMs,
          )
        )
        _uiState.update {
          it.copy(
            lastExportResult = result,
            statusMessage = "تم حفظ ${result.displayName} بنجاح (${result.format.labelAr})",
          )
        }
      } else {
        setStatus("فشل تصدير الملف الصوتي")
      }
    }
  }

  fun exportAudiogramVideo() {
    val buf = activeBuffer ?: return
    val st = _uiState.value
    if (st.isBusy || !com.example.domain.util.GlobalActionDebouncer.instance.allow("audiogram_export")) return
    val spaceCheck =
      com.example.domain.util.StoragePreflightGuard.checkStorageForTask(
        context = getApplication(),
        estimatedRequiredBytes = (buf.durationMs / 1000L).coerceAtLeast(5L) * 400_000L,
      )
    if (!spaceCheck.hasEnoughSpace) {
      setStatus(spaceCheck.messageAr)
      return
    }
    viewModelScope.launch {
      setBusy(true, 5, "تصيير فيديو Audiogram Pro بـ 32 نطاق طيفي...")
      val coverBmp: Bitmap? =
        st.id3Metadata.coverArtUri?.let { uriStr ->
          withContext(Dispatchers.IO) {
            runCatching {
              getApplication<Application>().contentResolver.openInputStream(uriStr.toUri())?.use {
                BitmapFactory.decodeStream(it)
              }
            }.getOrNull()
          }
        }
      val cues =
        if (st.audiogramStyle.includeSubtitles && st.audiogramSubtitleText.isNotBlank()) {
          val lines = st.audiogramSubtitleText.lines().map { it.trim() }.filter { it.isNotEmpty() }
          val slice = (buf.durationMs / lines.size.coerceAtLeast(1)).coerceAtLeast(1200L)
          lines.mapIndexed { idx, line ->
            EditorSubtitleCue(
              id = "ag_$idx",
              startMs = idx * slice,
              endMs = (idx + 1) * slice,
              text = line,
            )
          }
        } else {
          emptyList()
        }

      val cacheDir = File(getApplication<Application>().cacheDir, "audiogram_exports").apply { mkdirs() }
      val fileName = "Audiogram_${System.currentTimeMillis()}.mp4"
      val tempMp4 = File(cacheDir, fileName)
      val ok =
        AudioCreativeGenerators.exportAudiogramVideo(
          context = getApplication(),
          audioBuffer = buf,
          style = st.audiogramStyle.copy(title = st.audiogramStyle.title.ifBlank { st.sourceTitle }),
          coverArt = coverBmp,
          subtitles = cues,
          outFile = tempMp4,
        ) { pct ->
          _uiState.update { it.copy(progressPercent = pct) }
        }
      coverBmp?.recycle()

      if (!ok || !tempMp4.exists() || tempMp4.length() == 0L) {
        setBusy(false, 0, "")
        setStatus("تعذّر تصدير فيديو Audiogram MP4")
        return@launch
      }

      val settings = settingsRepository.settingsFlow.first()
      val savedUri = persistMp4ToUserStorage(tempMp4, fileName, settings.saveFolderUri)
      tempMp4.delete()
      setBusy(false, 100, "")
      if (savedUri != null) {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "AUDIOGRAM_PRO_EXPORT",
            title = fileName,
            details = "${st.audiogramStyle.widthPx}x${st.audiogramStyle.heightPx} MP4",
            status = "SUCCESS",
            durationMs = buf.durationMs,
          )
        )
        _uiState.update {
          it.copy(
            lastAudiogramUri = savedUri,
            statusMessage = "تم إنتاج فيديو Audiogram Pro بنجاح! يمكنك تشغيله الآن",
          )
        }
      }
    }
  }

  private suspend fun persistMp4ToUserStorage(tempMp4: File, fileName: String, saveFolderUri: String?): String? =
    withContext(Dispatchers.IO) {
      val ctx = getApplication<Application>()
      if (!saveFolderUri.isNullOrBlank()) {
        val doc = runCatching { DocumentFile.fromTreeUri(ctx, saveFolderUri.toUri())?.createFile("video/mp4", fileName) }.getOrNull()
        if (doc != null) {
          val ok =
            runCatching {
              ctx.contentResolver.openOutputStream(doc.uri)?.use { out -> tempMp4.inputStream().use { it.copyTo(out) } }
              true
            }.getOrDefault(false)
          if (ok) return@withContext doc.uri.toString()
        }
      }
      if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
        val values =
          android.content.ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/فيديوهاتك")
            put(MediaStore.Video.Media.IS_PENDING, 1)
          }
        val uri = runCatching { ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
        if (uri != null) {
          val ok =
            runCatching {
              ctx.contentResolver.openOutputStream(uri)?.use { out -> tempMp4.inputStream().use { it.copyTo(out) } }
              values.clear()
              values.put(MediaStore.Video.Media.IS_PENDING, 0)
              ctx.contentResolver.update(uri, values, null, null)
              true
            }.getOrDefault(false)
          if (ok) return@withContext uri.toString()
        }
      }
      val outDir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "exports").apply { mkdirs() }
      val dst = File(outDir, fileName)
      tempMp4.copyTo(dst, overwrite = true)
      Uri.fromFile(dst).toString()
    }

  private suspend fun setActiveBuffer(
    buffer: StereoPcmBuffer,
    title: String,
    canRestore: Boolean,
    status: String,
  ) {
    activeBuffer = buffer
    val report = withContext(Dispatchers.Default) { AudioDspEngine.analyzeBuffer(buffer) }
    _uiState.update {
      it.copy(
        sourceTitle = title,
        hasActiveAudio = true,
        canRestoreOriginal = canRestore,
        analysis = report,
        liveSpectrum = report.spectrum32Bands,
        totalDurationMs = buffer.durationMs,
        cutterStartMs = 0L,
        cutterEndMs = buffer.durationMs,
        playheadMs = 0L,
        id3Metadata = if (it.id3Metadata.title.isBlank()) it.id3Metadata.copy(title = title) else it.id3Metadata,
        statusMessage = status,
      )
    }
    preparePreviewPlayer(buffer)
  }

  private fun resolveUriDisplayName(uri: Uri): String {
    var name = uri.lastPathSegment ?: "صوت"
    runCatching {
      getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
          val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) name = c.getString(idx) ?: name
        }
      }
    }
    return name
  }

  private fun setBusy(busy: Boolean, pct: Int, label: String) {
    _uiState.update { it.copy(isBusy = busy, progressPercent = pct, progressLabel = label) }
  }

  private fun setStatus(msg: String) {
    _uiState.update { it.copy(statusMessage = msg) }
  }

  fun clearStatusMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }

  override fun onCleared() {
    super.onCleared()
    playheadJob?.cancel()
    recordJob?.cancel()
    studioRecorder.stopRecording()
    exoPlayer?.release()
    exoPlayer = null
    previewWavFile?.delete()
    ttsBridge.release()
  }

  class Factory(
    private val app: Application,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return AudioStudioViewModel(app, mediaDao, mediaRepository, settingsRepository) as T
    }
  }
}

package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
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
import com.example.editor.audio.LiveStudioAudioRecorder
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AudioMergeQueueItem(val id: String, val title: String, val buffer: StereoPcmBuffer)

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
  internal val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  internal val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  internal val _uiState = MutableStateFlow(AudioStudioUiState())
  val uiState: StateFlow<AudioStudioUiState> = _uiState.asStateFlow()

  internal var originalBuffer: StereoPcmBuffer? = null
  internal var activeBuffer: StereoPcmBuffer? = null
  internal var secondaryMusicBuffer: StereoPcmBuffer? = null

  private var exoPlayer: ExoPlayer? = null
  private var playheadJob: Job? = null
  private var previewWavFile: File? = null

  internal val studioRecorder = LiveStudioAudioRecorder()
  internal var recordJob: Job? = null
  internal val ttsBridge = AndroidTtsSynthesisBridge(application)

  init {
    viewModelScope.launch { mediaRepository.allMediaFlow.collect { media -> _uiState.update { it.copy(libraryMedia = media) } } }
    viewModelScope.launch { studioRecorder.liveMeterDb.collect { db -> if (_uiState.value.isRecording) _uiState.update { it.copy(recordingMeterDb = db) } } }
    viewModelScope.launch { studioRecorder.liveSpectrum.collect { spec -> if (_uiState.value.isRecording) _uiState.update { it.copy(liveSpectrum = spec) } } }
    viewModelScope.launch { studioRecorder.elapsedMs.collect { ms -> if (_uiState.value.isRecording) _uiState.update { it.copy(recordingElapsedMs = ms) } } }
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
              seekTo(0L); pause()
              _uiState.update { it.copy(isPlaying = false, playheadMs = 0L, liveSpectrum = it.analysis.spectrum32Bands) }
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
              val slice = FloatArray(sliceLen) { idx -> 0.5f * (buf.left[start + idx] + buf.right[start + idx]) }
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
    if (player.mediaItemCount == 0) preparePreviewPlayer(buf)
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

  fun loadMediaFromUri(uri: Uri, overrideTitle: String? = null) = performLoadMediaFromUri(uri, overrideTitle)
  fun loadSecondaryMusicUri(uri: Uri) = performLoadSecondaryMusicUri(uri)
  fun addToMergeQueue(uri: Uri) = performAddToMergeQueue(uri)

  fun addActiveBufferToMergeQueue() {
    val buf = activeBuffer ?: return
    val item = AudioMergeQueueItem(id = "${System.currentTimeMillis()}_active", title = _uiState.value.sourceTitle, buffer = buf.copy())
    _uiState.update { it.copy(mergeQueue = it.mergeQueue + item, statusMessage = "تمت إضافة المقطع الحالي إلى طابور الدمج (${it.mergeQueue.size + 1})") }
  }

  fun removeFromMergeQueue(id: String) { _uiState.update { st -> st.copy(mergeQueue = st.mergeQueue.filterNot { it.id == id }) } }
  fun mergeQueueWithAutoCrossfade() = performMergeQueueWithAutoCrossfade()

  fun updateCutterRange(startMs: Long, endMs: Long) {
    val maxDur = _uiState.value.totalDurationMs.coerceAtLeast(1000L)
    val s = startMs.coerceIn(0L, max(0L, maxDur - 250L))
    val e = endMs.coerceIn(s + 250L, maxDur)
    _uiState.update { it.copy(cutterStartMs = s, cutterEndMs = e) }
  }

  fun applyCutRange() = performApplyCutRange()
  fun cutRingtone30s() = performCutRingtone30s()
  fun applySilenceJumpCutNow() = performApplySilenceJumpCutNow()
  fun updateDspConfig(transform: (AudioDspChainConfig) -> AudioDspChainConfig) { _uiState.update { it.copy(dspConfig = transform(it.dspConfig)) } }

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

  fun applyOneTapPodcastMaster() = performApplyOneTapPodcastMaster()
  fun applyAutoDuckingMix() = performApplyAutoDuckingMix()

  fun resetToOriginalAudio() {
    val orig = originalBuffer ?: return
    _uiState.update { it.copy(dspConfig = AudioDspChainConfig()) }
    viewModelScope.launch { setActiveBuffer(orig.copy(), title = _uiState.value.sourceTitle, canRestore = false, status = "تمت استعادة الصوت الأصلي قبل المعالجة") }
  }

  fun toggleRecording() = performToggleRecording()
  fun setLiveCleanHumOnRecord(enabled: Boolean) { _uiState.update { it.copy(liveCleanHumOnRecord = enabled) } }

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
      val buf = withContext(Dispatchers.Default) { AudioCreativeGenerators.generateSoundscape(preset, durationSeconds = durSec, bpm = bpm, sampleRate = _uiState.value.sampleRateHz) }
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

  fun mixBumperOutroIntro(sfxType: BuiltInSfxType) = performMixBumperOutroIntro(sfxType)

  fun updateTtsConfig(text: String? = null, lang: String? = null, speed: Float? = null, pitch: Float? = null) {
    _uiState.update { it.copy(ttsText = text ?: it.ttsText, ttsLanguageTag = lang ?: it.ttsLanguageTag, ttsSpeed = speed ?: it.ttsSpeed, ttsPitch = pitch ?: it.ttsPitch) }
  }

  fun speakTtsPreview() {
    val st = _uiState.value
    viewModelScope.launch {
      val ok = ttsBridge.speakPreview(st.ttsText, st.ttsLanguageTag, st.ttsSpeed, st.ttsPitch)
      if (!ok) setStatus("محرك القراءة الصوتية غير مهيأ على هذا الجهاز")
    }
  }

  fun synthesizeTtsToStudio() = performSynthesizeTtsToStudio()

  fun setExportConfig(format: AudioExportFormat? = null, bitrateKbps: Int? = null, sampleRateHz: Int? = null) {
    _uiState.update { it.copy(exportFormat = format ?: it.exportFormat, bitrateKbps = bitrateKbps ?: it.bitrateKbps, sampleRateHz = sampleRateHz ?: it.sampleRateHz) }
  }

  fun updateId3Metadata(transform: (AudioId3Metadata) -> AudioId3Metadata) { _uiState.update { it.copy(id3Metadata = transform(it.id3Metadata)) } }

  fun updateCreativeParams(loopSec: Int? = null, soundSec: Int? = null, bpm: Int? = null) {
    _uiState.update { it.copy(loopTargetSeconds = loopSec ?: it.loopTargetSeconds, soundscapeDurationSec = soundSec ?: it.soundscapeDurationSec, soundscapeBpm = bpm ?: it.soundscapeBpm) }
  }

  fun updateAudiogramConfig(title: String? = null, subtitle: String? = null, includeSubtitles: Boolean? = null, subtitleText: String? = null, accentArgb: Long? = null) {
    _uiState.update { st ->
      st.copy(
        audiogramStyle = st.audiogramStyle.copy(title = title ?: st.audiogramStyle.title, subtitle = subtitle ?: st.audiogramStyle.subtitle, includeSubtitles = includeSubtitles ?: st.audiogramStyle.includeSubtitles, accentColorArgb = accentArgb ?: st.audiogramStyle.accentColorArgb),
        audiogramSubtitleText = subtitleText ?: st.audiogramSubtitleText,
      )
    }
  }

  fun exportCurrentAudio() = performExportCurrentAudio()
  fun exportAudiogramVideo() = performExportAudiogramVideo()

  internal suspend fun setActiveBuffer(buffer: StereoPcmBuffer, title: String, canRestore: Boolean, status: String) {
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

  internal fun setBusy(busy: Boolean, pct: Int, label: String) { _uiState.update { it.copy(isBusy = busy, progressPercent = pct, progressLabel = label) } }
  internal fun setStatus(msg: String) { _uiState.update { it.copy(statusMessage = msg) } }
  fun clearStatusMessage() { _uiState.update { it.copy(statusMessage = null) } }

  override fun onCleared() {
    super.onCleared()
    playheadJob?.cancel(); recordJob?.cancel()
    studioRecorder.stopRecording()
    exoPlayer?.release(); exoPlayer = null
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
    override fun <T : ViewModel> create(modelClass: Class<T>): T = AudioStudioViewModel(app, mediaDao, mediaRepository, settingsRepository) as T
  }
}

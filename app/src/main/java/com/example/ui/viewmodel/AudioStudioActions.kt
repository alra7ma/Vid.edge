package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.util.GlobalActionDebouncer
import com.example.domain.util.StoragePreflightGuard
import com.example.editor.EditorSubtitleCue
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AudioCreativeGenerators
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.BuiltInSfxType
import com.example.editor.audio.HumNotchMode
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.SoundscapePreset
import com.example.editor.automation.AutomationOutputStorage
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun AudioStudioViewModel.performLoadMediaFromUri(uri: Uri, overrideTitle: String?) {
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

internal fun AudioStudioViewModel.performLoadSecondaryMusicUri(uri: Uri) {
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

internal fun AudioStudioViewModel.performAddToMergeQueue(uri: Uri) {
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

internal fun AudioStudioViewModel.performMergeQueueWithAutoCrossfade() {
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

internal fun AudioStudioViewModel.performApplyCutRange() {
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

internal fun AudioStudioViewModel.performCutRingtone30s() {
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

internal fun AudioStudioViewModel.performApplySilenceJumpCutNow() {
  val buf = activeBuffer ?: return
  viewModelScope.launch {
    setBusy(true, 45, "تحليل الصمت بالـ PCM وتنفيذ Jump-Cut...")
    val (cutBuf, removedCount) =
      withContext(Dispatchers.Default) {
        AudioDspEngine.removeSilenceJumpCut(buf, thresholdDb = _uiState.value.dspConfig.silenceThresholdDb, minSilenceMs = _uiState.value.dspConfig.minSilenceMs)
      }
    setBusy(false, 100, "")
    if (removedCount == 0) {
      setStatus("لم يتم رصد فترات صمت طويلة قابلة للقص")
    } else {
      setActiveBuffer(cutBuf, title = _uiState.value.sourceTitle, canRestore = true, status = "تم حذف $removedCount فترة صمت بذكاء Jump-Cut")
    }
  }
}

internal fun AudioStudioViewModel.performApplyOneTapPodcastMaster() {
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

internal fun AudioStudioViewModel.performApplyAutoDuckingMix() {
  val voice = activeBuffer ?: run { setStatus("حمّل مقطع الصوت/الكلام الأساسي أولاً"); return }
  val music = secondaryMusicBuffer
  viewModelScope.launch {
    setBusy(true, 45, "تطبيق Auto Audio Ducking لخفض الموسيقى أثناء الكلام...")
    val bed =
      music ?: withContext(Dispatchers.Default) {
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

internal fun AudioStudioViewModel.performToggleRecording() {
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
        setActiveBuffer(captured, title = "تسجيل_استوديو_${System.currentTimeMillis() % 10000}", canRestore = false, status = "تم حفظ التسجيل الصوتي (${captured.durationMs / 1000.0} ث) وتحليله")
      } else {
        setStatus("لم يتم التقاط صوت كافٍ من الميكروفون")
      }
    }
}

internal fun AudioStudioViewModel.performMixBumperOutroIntro(sfxType: BuiltInSfxType) {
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

internal fun AudioStudioViewModel.performSynthesizeTtsToStudio() {
  val st = _uiState.value
  if (st.ttsText.isBlank()) { setStatus("أدخل النص المطلوب تحويله لصوت أولاً"); return }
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

internal fun AudioStudioViewModel.performExportCurrentAudio() {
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
      ) { pct -> _uiState.update { it.copy(progressPercent = pct) } }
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
      _uiState.update { it.copy(lastExportResult = result, statusMessage = "تم حفظ ${result.displayName} بنجاح (${result.format.labelAr})") }
    } else {
      setStatus("فشل تصدير الملف الصوتي")
    }
  }
}

internal fun AudioStudioViewModel.performExportAudiogramVideo() {
  val buf = activeBuffer ?: return
  val st = _uiState.value
  if (st.isBusy || !GlobalActionDebouncer.instance.allow("audiogram_export")) return
  val spaceCheck =
    StoragePreflightGuard.checkStorageForTask(
      context = getApplication(),
      estimatedRequiredBytes = (buf.durationMs / 1000L).coerceAtLeast(5L) * 400_000L,
    )
  if (!spaceCheck.hasEnoughSpace) { setStatus(spaceCheck.messageAr); return }
  viewModelScope.launch {
    setBusy(true, 5, "تصيير فيديو Audiogram Pro بـ 32 نطاق طيفي...")
    val coverBmp: Bitmap? =
      st.id3Metadata.coverArtUri?.let { uriStr ->
        withContext(Dispatchers.IO) {
          runCatching { getApplication<Application>().contentResolver.openInputStream(uriStr.toUri())?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
      }
    val cues =
      if (st.audiogramStyle.includeSubtitles && st.audiogramSubtitleText.isNotBlank()) {
        val lines = st.audiogramSubtitleText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val slice = (buf.durationMs / lines.size.coerceAtLeast(1)).coerceAtLeast(1200L)
        lines.mapIndexed { idx, line -> EditorSubtitleCue(id = "ag_$idx", startMs = idx * slice, endMs = (idx + 1) * slice, text = line) }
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
      ) { pct -> _uiState.update { it.copy(progressPercent = pct) } }
    coverBmp?.recycle()

    if (!ok || !tempMp4.exists() || tempMp4.length() == 0L) {
      setBusy(false, 0, "")
      setStatus("تعذّر تصدير فيديو Audiogram MP4")
      return@launch
    }

    val settings = settingsRepository.settingsFlow.first()
    val savedUri =
      AutomationOutputStorage.persistVideoOutput(
        context = getApplication<Application>(),
        sourceTempFile = tempMp4,
        fileName = fileName,
        mimeType = "video/mp4",
        saveFolderUriString = settings.saveFolderUri,
        keepCacheCopy = false,
        outputSubfolder = "استوديو_الصوت",
      )?.outputUriString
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
      _uiState.update { it.copy(lastAudiogramUri = savedUri, statusMessage = "تم إنتاج فيديو Audiogram Pro بنجاح! يمكنك تشغيله الآن") }
    }
  }
}

internal fun AudioStudioViewModel.resolveUriDisplayName(uri: Uri): String {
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

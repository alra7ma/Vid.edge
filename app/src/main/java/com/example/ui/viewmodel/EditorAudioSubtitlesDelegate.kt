package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.exoplayer.ExoPlayer
import com.example.editor.AudioSyncEngine
import com.example.editor.SubtitleEditorEngine
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.audio.AudioCreativeGenerators
import com.example.editor.audio.AudioDspChainConfig
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.BuiltInSfxType
import com.example.editor.audio.HumNotchMode
import com.example.editor.audio.LiveStudioAudioRecorder
import com.example.editor.audio.LufsTargetPreset
import com.example.editor.audio.SoundscapePreset
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles timeline subtitles (.srt), audio sync, voiceover recording, built-in SFX/soundscapes,
 * TTS synthesis, and audio mastering on behalf of [VideoEditorViewModel].
 */
internal class EditorAudioSubtitlesDelegate(
  private val app: Application,
  private val scope: CoroutineScope,
  private val state: MutableStateFlow<VideoEditorUiState>,
  private val voiceoverRecorder: LiveStudioAudioRecorder,
  private val ttsBridge: AndroidTtsSynthesisBridge,
  private val getPlayer: () -> ExoPlayer?,
  private val applyState: (next: TimelineProjectState, pushUndo: Boolean, scheduleSave: Boolean, preferredSelectedId: String?) -> Unit,
  private val updateOverlays: (pushUndo: Boolean, (TimelineProjectState) -> TimelineProjectState) -> Unit,
  private val postMessage: (String) -> Unit,
) {
  private var voiceoverJob: Job? = null

  fun synchronizeSecondaryClipAudio(targetClipId: String) {
    val clips = state.value.project.clips
    val referenceClip =
      clips.firstOrNull { it.trackType == TrackType.MAIN_VIDEO && !it.isFreezeFrame } ?: run {
        postMessage("أضف مقطع فيديو مرجعي في المسار الرئيسي أولاً")
        return
      }
    val targetClip = clips.firstOrNull { it.id == targetClipId && it.id != referenceClip.id } ?: return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val res = AudioSyncEngine.synchronizeClipAudioOffset(app, referenceClip, targetClip)
      state.update { it.copy(isAnalyzing = false, lastAudioSyncResult = res) }
      if (res == null) {
        postMessage("تعذّر استخراج الصوت للمزامنة من أحد المسارين")
        return@launch
      }
      val syncedStart = (referenceClip.timelineStartMs + res.offsetMs).coerceAtLeast(0L)
      updateOverlays(true) { prj ->
        prj.copy(
          clips = prj.clips.map { c ->
            if (c.id == targetClip.id) c.copy(timelineStartMs = syncedStart) else c
          }
        )
      }
      postMessage("تمت المزامنة الصوتية التلقائية (إزاحة ${res.offsetMs}ms · دقة ${(res.confidence * 100).roundToInt()}%)")
    }
  }

  fun importSrtFromUri(uri: Uri) {
    scope.launch {
      val raw =
        withContext(Dispatchers.IO) {
          runCatching {
            app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
          }.getOrNull()
        }
      if (raw.isNullOrBlank()) {
        postMessage("تعذّر قراءة ملف الترجمة SRT")
        return@launch
      }
      val cues = SubtitleEditorEngine.importFromSrtText(raw)
      if (cues.isEmpty()) {
        postMessage("ملف SRT فارغ أو بصيغة غير صالحة")
        return@launch
      }
      updateOverlays(true) { prj -> prj.copy(subtitles = cues) }
      postMessage("تم استيراد ${cues.size} جملة ترجمة من ملف .srt")
    }
  }

  fun exportSrtToUri(uri: Uri) {
    val cues = state.value.project.subtitles
    if (cues.isEmpty()) {
      postMessage("لا توجد جمل ترجمة لتصديرها")
      return
    }
    scope.launch {
      val content = SubtitleEditorEngine.exportToSrtText(cues)
      val ok =
        withContext(Dispatchers.IO) {
          runCatching {
            app.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
            true
          }.getOrDefault(false)
        }
      postMessage(if (ok) "تم تصدير ملف الترجمة .srt بنجاح" else "تعذّر حفظ ملف .srt")
    }
  }

  fun toggleSyncedVoiceoverRecording(cleanHum: Boolean) {
    if (state.value.isRecordingVoiceover) {
      voiceoverRecorder.stopRecording()
      getPlayer()?.pause()
      return
    }
    val startAtMs = state.value.playheadMs
    state.update { it.copy(isRecordingVoiceover = true, voiceoverElapsedMs = 0L) }
    getPlayer()?.let { player ->
      if (player.mediaItemCount > 0 && !player.isPlaying) player.play()
    }
    voiceoverJob =
      scope.launch {
        val captured = voiceoverRecorder.recordUntilStopped(sampleRate = 44100, liveCleanHum = cleanHum)
        state.update { it.copy(isRecordingVoiceover = false) }
        getPlayer()?.pause()
        if (captured == null || captured.frameCount == 0) {
          postMessage("لم يتم التقاط صوت لتعليق الفيديو")
          return@launch
        }
        val dir = File(app.cacheDir, "voiceovers").apply { mkdirs() }
        val wavFile = File(dir, "vo_${System.currentTimeMillis()}.wav")
        withContext(Dispatchers.IO) {
          wavFile.writeBytes(AudioCreativeGenerators.writeWavBytes(captured))
        }
        val voClip =
          TimelineClip(
            id = UUID.randomUUID().toString(),
            trackType = TrackType.AUDIO,
            sourceUri = Uri.fromFile(wavFile).toString(),
            displayName = "تعليق_صوتي_${(startAtMs / 1000)}s",
            sourceDurationMs = captured.durationMs.coerceAtLeast(300L),
            trimStartMs = 0L,
            trimEndMs = captured.durationMs.coerceAtLeast(300L),
            timelineStartMs = startAtMs,
          )
        val next = TimelineEngine.appendClip(state.value.project, voClip, TrackType.AUDIO, atTimelineMs = startAtMs)
        applyState(next, true, true, voClip.id)
        postMessage("تم إدراج التعليق الصوتي المتزامن (${captured.durationMs / 1000.0} ث) على المسار الصوتي")
      }
  }

  fun insertBuiltInSfxToTimeline(type: BuiltInSfxType) {
    val insertAtMs = state.value.playheadMs
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val sfxFile =
        withContext(Dispatchers.IO) {
          val buf = AudioCreativeGenerators.generateBuiltInSfx(type, 44100)
          val dir = File(app.cacheDir, "timeline_sfx").apply { mkdirs() }
          File(dir, "sfx_${type.name}_${System.currentTimeMillis()}.wav").also {
            it.writeBytes(AudioCreativeGenerators.writeWavBytes(buf))
          }
        }
      state.update { it.copy(isAnalyzing = false) }
      val clip =
        TimelineClip(
          id = UUID.randomUUID().toString(),
          trackType = TrackType.AUDIO,
          sourceUri = Uri.fromFile(sfxFile).toString(),
          displayName = "SFX: ${type.labelAr}",
          sourceDurationMs = type.durationMs.toLong().coerceAtLeast(250L),
          trimStartMs = 0L,
          trimEndMs = type.durationMs.toLong().coerceAtLeast(250L),
          timelineStartMs = insertAtMs,
        )
      val next = TimelineEngine.appendClip(state.value.project, clip, TrackType.AUDIO, atTimelineMs = insertAtMs)
      applyState(next, true, true, clip.id)
      postMessage("تمت إضافة مؤثر «${type.labelAr}» على مسار الصوت")
    }
  }

  fun insertProceduralSoundscapeToTimeline(preset: SoundscapePreset, durationSec: Int) {
    val insertAtMs = state.value.playheadMs
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val outFile =
        withContext(Dispatchers.IO) {
          val buf = AudioCreativeGenerators.generateSoundscape(preset, durationSeconds = durationSec, bpm = 82, sampleRate = 44100)
          val dir = File(app.cacheDir, "timeline_bgm").apply { mkdirs() }
          File(dir, "bgm_${preset.name}_${System.currentTimeMillis()}.wav").also {
            it.writeBytes(AudioCreativeGenerators.writeWavBytes(buf))
          }
        }
      state.update { it.copy(isAnalyzing = false) }
      val durMs = (durationSec * 1000L).coerceAtLeast(1000L)
      val clip =
        TimelineClip(
          id = UUID.randomUUID().toString(),
          trackType = TrackType.AUDIO,
          sourceUri = Uri.fromFile(outFile).toString(),
          displayName = preset.labelAr,
          sourceDurationMs = durMs,
          trimStartMs = 0L,
          trimEndMs = durMs,
          timelineStartMs = insertAtMs,
        )
      val next = TimelineEngine.appendClip(state.value.project, clip, TrackType.AUDIO, atTimelineMs = insertAtMs)
      applyState(next, true, true, clip.id)
      postMessage("تم إدراج خلفية «${preset.labelAr}» إلى مسار الصوت")
    }
  }

  fun synthesizeTtsToTimeline(text: String, languageTag: String) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    val insertAtMs = state.value.playheadMs
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val dir = File(app.cacheDir, "timeline_tts").apply { mkdirs() }
      val outFile = File(dir, "tts_tl_${System.currentTimeMillis()}.wav")
      val ok = ttsBridge.synthesizeTextToWav(clean, languageTag, 1.0f, 1.0f, outFile)
      if (!ok) {
        state.update { it.copy(isAnalyzing = false) }
        postMessage("تعذّر توليد نطق TTS — تأكد من تثبيت محرك النص إلى كلام")
        return@launch
      }
      val extracted =
        VideoEditorMediaHelper.extractClipFromUri(app, Uri.fromFile(outFile), TrackType.AUDIO)
          .copy(displayName = "TTS: ${clean.take(18)}")
      state.update { it.copy(isAnalyzing = false) }
      val next = TimelineEngine.appendClip(state.value.project, extracted, TrackType.AUDIO, atTimelineMs = insertAtMs)
      applyState(next, true, true, extracted.id)
      postMessage("تم توليد وإدراج نطق TTS على مسار الصوت")
    }
  }

  fun applyTimelineAudioMastering(
    lufsPreset: LufsTargetPreset,
    cleanHumAndNoise: Boolean,
    autoDuckMusicUnderMain: Boolean,
  ) {
    val clips = state.value.project.clips
    val targetAudio =
      state.value.selectedClip?.takeIf { it.trackType == TrackType.AUDIO }
        ?: clips.firstOrNull { it.trackType == TrackType.AUDIO }
    val mainClip = clips.firstOrNull { it.trackType == TrackType.MAIN_VIDEO && !it.isFreezeFrame }

    if (targetAudio == null && mainClip == null) {
      postMessage("لا يوجد مسار صوتي أو فيديو للمعالجة")
      return
    }
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val dir = File(app.cacheDir, "mastered_audio").apply { mkdirs() }
      val processedUri: String? =
        withContext(Dispatchers.IO) {
          if (autoDuckMusicUnderMain && targetAudio != null && mainClip != null) {
            val voice = AndroidAudioCodecBridge.decodeUriToStereoPcm(app, mainClip.sourceUri.toUri(), 44100, mainClip.trimStartMs, mainClip.trimEndMs)
            val music = AndroidAudioCodecBridge.decodeUriToStereoPcm(app, targetAudio.sourceUri.toUri(), 44100, targetAudio.trimStartMs, targetAudio.trimEndMs)
            if (voice != null && music != null) {
              val mixed = AudioDspEngine.mixWithAutoDucking(voice, music)
              val normed = if (lufsPreset != LufsTargetPreset.NONE) AudioDspEngine.normalizeToLufs(mixed, lufsPreset.targetLufs) else mixed
              val outFile = File(dir, "ducked_${System.currentTimeMillis()}.wav")
              outFile.writeBytes(AudioCreativeGenerators.writeWavBytes(normed))
              return@withContext Uri.fromFile(outFile).toString()
            }
          }
          val src = targetAudio ?: mainClip ?: return@withContext null
          val pcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(app, src.sourceUri.toUri(), 44100, src.trimStartMs, src.trimEndMs)
            ?: return@withContext null
          val cfg =
            AudioDspChainConfig(
              humNotchMode = if (cleanHumAndNoise) HumNotchMode.BOTH_50_60 else HumNotchMode.OFF,
              spectralNoiseReduction = if (cleanHumAndNoise) 0.35f else 0f,
              deEsserAmount = if (cleanHumAndNoise) 0.4f else 0f,
              compressorEnabled = true,
              lufsTarget = lufsPreset,
              podcastMasterOneTap = cleanHumAndNoise,
            )
          val processed = AudioDspEngine.processDspChain(pcm, cfg)
          val outFile = File(dir, "master_${System.currentTimeMillis()}.wav")
          outFile.writeBytes(AudioCreativeGenerators.writeWavBytes(processed))
          Uri.fromFile(outFile).toString()
        }

      state.update { it.copy(isAnalyzing = false) }
      if (processedUri == null) {
        postMessage("تعذّر معالجة الصوت لهذا المقطع")
        return@launch
      }

      if (targetAudio != null) {
        val updated =
          state.value.project.copy(
            clips =
              state.value.project.clips.map { c ->
                if (c.id == targetAudio.id) {
                  c.copy(
                    sourceUri = processedUri,
                    displayName = "${c.displayName} (Mastered)",
                    trimStartMs = 0L,
                    trimEndMs = c.sourceSpanMs,
                  )
                } else c
              }
          )
        applyState(updated, true, true, null)
        postMessage("تم تطبيق ماسترينج الصوت (${lufsPreset.labelAr}) على المسار الصوتي")
      } else {
        val extracted =
          VideoEditorMediaHelper.extractClipFromUri(app, processedUri.toUri(), TrackType.AUDIO)
            .copy(displayName = "صوت_نظيف_Mastered")
        val next = TimelineEngine.appendClip(state.value.project, extracted, TrackType.AUDIO, atTimelineMs = 0L)
        applyState(next, true, true, extracted.id)
        postMessage("تمت معالجة الصوت وإضافته كمسار صوتي محسّن")
      }
    }
  }

  fun cancel() {
    voiceoverJob?.cancel()
  }
}

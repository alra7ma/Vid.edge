package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.SettingsRepository
import com.example.domain.util.GlobalActionDebouncer
import com.example.domain.util.NetworkAndMediaSafety
import com.example.domain.util.StoragePreflightGuard
import com.example.editor.ClipAttributes
import com.example.editor.EditorPresetTemplatePayload
import com.example.editor.PortableProjectPackager
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.VideoFrameAnalyzerEngine
import com.example.editor.VideoTransformerEngine
import com.example.security.ExportSafetyLevel
import com.example.security.ThermalAndBatteryGuard
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

/**
 * Handles project hydration, proxy generation, EIS stabilization, scene-cut analysis,
 * freeze-frame insertion, personal templates, portable bundles, and guarded video export
 * on behalf of [VideoEditorViewModel].
 */
internal class EditorTimelineAndExportDelegate(
  private val app: Application,
  private val scope: CoroutineScope,
  private val studioDao: StudioDao,
  private val mediaDao: MediaAndSystemDao,
  private val settingsRepository: SettingsRepository,
  private val savedStateHandle: SavedStateHandle,
  private val state: MutableStateFlow<VideoEditorUiState>,
  private val clearHistory: () -> Unit,
  private val getLastOpenedProjectId: () -> Long,
  private val setLastOpenedProjectId: (Long) -> Unit,
  private val consumePreserveIncomingDraft: () -> Boolean,
  private val applyState: (next: TimelineProjectState, pushUndo: Boolean, scheduleSave: Boolean, preferredSelectedId: String?) -> Unit,
  private val refreshMissingThumbnails: (project: TimelineProjectState, forceIds: Set<String>) -> Unit,
  private val syncPlayerQueue: (TimelineProjectState) -> Unit,
  private val updateSelectedClipAttributes: ((ClipAttributes) -> ClipAttributes) -> Unit,
  private val postMessage: (String) -> Unit,
) {

  fun openOrCreateProject(projectId: Long, initialTitle: String?, seedMediaUri: String? = null) {
    scope.launch {
      val savedProjectId = savedStateHandle.get<Long>("editor_project_id") ?: 0L
      val effectiveProjectId =
        when {
          projectId > 0L -> projectId
          seedMediaUri.isNullOrBlank() && initialTitle.isNullOrBlank() && savedProjectId > 0L -> savedProjectId
          else -> 0L
        }
      if (effectiveProjectId > 0L) {
        if (getLastOpenedProjectId() == effectiveProjectId && state.value.project.projectId == effectiveProjectId) return@launch
        val entity = studioDao.getProjectById(effectiveProjectId)
        if (entity != null) {
          val decoded =
            TimelineEngine.decodeState(entity.timelineJson)
              ?: TimelineProjectState(
                projectId = entity.id,
                title = entity.title,
                aspectRatio = VideoEditorMediaHelper.parseAspectRatio(entity.aspectRatio),
                targetFps = entity.targetFps.coerceIn(24, 60),
                targetHeightPx = VideoEditorMediaHelper.parseHeight(entity.targetResolution),
                hdrToSdr = entity.hdrToSdr,
                useProxyPreview = entity.proxyEnabled,
              )
          val hydrated = decoded.copy(projectId = entity.id, title = entity.title)
          val savedClipId = savedStateHandle.get<String>("editor_selected_clip_id")
          clearHistory()
          setLastOpenedProjectId(entity.id)
          applyState(hydrated, false, false, savedClipId)
          refreshMissingThumbnails(hydrated, emptySet())
          syncPlayerQueue(hydrated)
          return@launch
        }
      }

      if (consumePreserveIncomingDraft()) {
        if (!initialTitle.isNullOrBlank()) {
          val renamed = state.value.project.copy(title = initialTitle)
          applyState(renamed, false, true, null)
        }
        return@launch
      }

      val appSettings = settingsRepository.settingsFlow.first()
      var fresh =
        TimelineProjectState(
          projectId = 0L,
          title = initialTitle?.takeIf { it.isNotBlank() } ?: "مشروع مونتاج جديد",
          targetFps = appSettings.defaultExportFps.coerceIn(24, 60),
          hdrToSdr = appSettings.defaultExportHdrToSdr,
        )
      clearHistory()
      setLastOpenedProjectId(0L)
      if (!seedMediaUri.isNullOrBlank()) {
        val clip = VideoEditorMediaHelper.extractClipFromUri(app, seedMediaUri.toUri(), TrackType.MAIN_VIDEO)
        fresh = TimelineEngine.appendClip(fresh, clip, trackType = TrackType.MAIN_VIDEO, atTimelineMs = null)
        applyState(fresh, false, true, clip.id)
        refreshMissingThumbnails(fresh, emptySet())
        syncPlayerQueue(fresh)
        postMessage("تم تحميل ${clip.displayName} في خط الزمن")
      } else {
        state.update {
          it.copy(
            project = fresh,
            selectedClipId = null,
            compoundSelectionIds = emptySet(),
            playheadMs = 0L,
            totalDurationMs = 0L,
            lastExportResult = null,
            renderEstimate = TimelineEngine.estimateRender(fresh),
          )
        }
        syncPlayerQueue(fresh)
      }
    }
  }

  fun generateProxiesInBackground(clips: List<TimelineClip>) {
    scope.launch {
      for (clip in clips) {
        val proxyUri =
          VideoTransformerEngine.generate720pProxy(
            context = app,
            sourceUriString = clip.sourceUri,
            clipId = clip.id,
          )
        if (!proxyUri.isNullOrBlank()) {
          val cur = state.value.project
          val updated = cur.copy(clips = cur.clips.map { c -> if (c.id == clip.id) c.copy(proxyUri = proxyUri) else c })
          applyState(updated, false, true, null)
          syncPlayerQueue(updated)
        }
      }
    }
  }

  fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long = 2000L) {
    val st = state.value
    val target = st.selectedClip ?: return
    if (target.isFreezeFrame) {
      postMessage("هذا المقطع عبارة عن لقطة مجمدة بالفعل")
      return
    }
    scope.launch {
      val eff = TimelineEngine.effectiveDurationMs(target).coerceAtLeast(250L)
      val localOffset = (st.playheadMs - target.timelineStartMs).coerceIn(0L, eff)
      val sourcePos =
        target.trimStartMs +
          ((target.trimEndMs - target.trimStartMs) * (localOffset.toDouble() / eff.toDouble())).roundToLong()
      val freezeUri = VideoFrameAnalyzerEngine.captureFreezeFrameToCache(app, target.activePlaybackUri, sourcePos)
      if (freezeUri.isNullOrBlank()) {
        postMessage("تعذّر التقاط اللقطة المجمدة عند هذا الموضع")
        return@launch
      }
      val next = TimelineEngine.insertFreezeFrame(state.value.project, target.id, st.playheadMs, freezeUri, freezeDurationMs)
      applyState(next, true, true, null)
      syncPlayerQueue(next)
      postMessage("تم إدراج لقطة مجمدة (${freezeDurationMs / 1000f} ثانية)")
    }
  }

  fun toggleEisStabilization(enabled: Boolean, strength: Float) {
    val sel = state.value.selectedClip ?: return
    if (!enabled) {
      updateSelectedClipAttributes { it.copy(stabilizeEis = false, eisStrength = strength) }
      return
    }
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val offsets =
        if (sel.motionOffsets.isNotEmpty()) sel.motionOffsets
        else VideoFrameAnalyzerEngine.analyzeClipMotionOffsets(app, sel, strength)
      val cur = state.value.project
      val updated =
        cur.copy(
          clips =
            cur.clips.map { c ->
              if (c.id == sel.id) c.copy(motionOffsets = offsets, attributes = c.attributes.copy(stabilizeEis = true, eisStrength = strength))
              else c
            }
        )
      state.update { it.copy(isAnalyzing = false) }
      applyState(updated, true, true, null)
      postMessage("تم تحليل حركة الكاميرا وتفعيل التثبيت البرمجي EIS")
    }
  }

  fun analyzeSceneCutsAndAutoTrimBlackBars(autoApplyBlackTrim: Boolean, autoCropBars: Boolean) {
    val sel = state.value.selectedClip ?: return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val (sceneRes, cropRect) = VideoFrameAnalyzerEngine.analyzeVideoClip(app, sel)
      var next = state.value.project
      next =
        next.copy(
          clips =
            next.clips.map { c ->
              if (c.id == sel.id) {
                val newTrimStart =
                  if (autoApplyBlackTrim && sceneRes.recommendedTrimStartMs > c.trimStartMs) sceneRes.recommendedTrimStartMs
                  else c.trimStartMs
                val newTrimEnd =
                  if (autoApplyBlackTrim && sceneRes.recommendedTrimEndMs < c.trimEndMs && sceneRes.recommendedTrimEndMs > newTrimStart + 300L)
                    sceneRes.recommendedTrimEndMs
                  else c.trimEndMs
                val newAttr = if (autoCropBars && !cropRect.isDefault) c.attributes.copy(cropRect = cropRect) else c.attributes
                c.copy(
                  trimStartMs = newTrimStart,
                  trimEndMs = newTrimEnd,
                  detectedSceneCutsMs = sceneRes.sceneCutTimestampsMs,
                  detectedBlackRangesMs = sceneRes.blackOrFrozenRangesMs,
                  attributes = newAttr,
                )
              } else c
            }
        )
      if (next.editMode == com.example.editor.EditMode.RIPPLE) next = TimelineEngine.reflowMainTrackRipple(next)
      state.update { it.copy(isAnalyzing = false) }
      applyState(next, true, true, null)
      syncPlayerQueue(next)
      postMessage("تم رصد ${sceneRes.sceneCutTimestampsMs.size} تغيير مشهد و ${sceneRes.blackOrFrozenRangesMs.size} نطاق أسود/متجمد")
    }
  }

  fun splitAtDetectedSceneCuts() {
    val sel = state.value.selectedClip ?: return
    if (sel.detectedSceneCutsMs.isEmpty()) return
    var cur = state.value.project
    for (srcCutMs in sel.detectedSceneCutsMs.sorted()) {
      val matchingClip =
        cur.clips.firstOrNull {
          it.trackType == TrackType.MAIN_VIDEO && srcCutMs in (it.trimStartMs + 200L)..(it.trimEndMs - 200L)
        } ?: continue
      val frac = (srcCutMs - matchingClip.trimStartMs).toDouble() / (matchingClip.trimEndMs - matchingClip.trimStartMs).coerceAtLeast(1L).toDouble()
      val timelineMs = matchingClip.timelineStartMs + (TimelineEngine.effectiveDurationMs(matchingClip) * frac).roundToLong()
      cur = TimelineEngine.splitClipAtTimelineMs(cur, matchingClip.id, timelineMs)
    }
    applyState(cur, true, true, null)
    refreshMissingThumbnails(cur, emptySet())
    syncPlayerQueue(cur)
    postMessage("تم تقسيم المقطع تلقائياً عند نقاط تغيير المشاهد")
  }

  fun savePersonalTemplate(name: String, category: String) {
    val cur = state.value.project
    val selAttr = state.value.selectedClip?.attributes ?: ClipAttributes()
    val payload = EditorPresetTemplatePayload(cur.aspectRatio, cur.targetFps, cur.targetHeightPx, cur.hdrToSdr, cur.beatGrid, selAttr)
    scope.launch {
      val cleanName = name.trim().ifEmpty { "قالب ${cur.aspectRatio.ratioTag} · ${cur.targetFps}fps" }
      studioDao.upsertTemplate(
        PersonalTemplateEntity(
          name = cleanName,
          category = category,
          presetJson = TimelineEngine.json.encodeToString(payload),
          targetFormat = "MP4",
          targetResolution = if (cur.targetHeightPx >= 2160) "4K" else "${cur.targetHeightPx}p",
          targetFps = cur.targetFps,
        )
      )
      postMessage("تم حفظ القالب الشخصي «$cleanName»")
    }
  }

  fun applyPersonalTemplate(template: PersonalTemplateEntity) {
    val next = TimelineEngine.applyPersonalTemplate(state.value.project, template.presetJson)
    applyState(next, true, true, null)
    syncPlayerQueue(next)
    scope.launch { studioDao.upsertTemplate(template.copy(usageCount = template.usageCount + 1)) }
    postMessage("تم تطبيق القالب «${template.name}»")
  }

  fun exportPortableBundleToUri(targetUri: Uri) {
    scope.launch {
      val ok = PortableProjectPackager.exportProjectToSafUri(app, state.value.project, targetUri)
      postMessage(if (ok) "تم تصدير حزمة المشروع المحمولة (.videhatak.zip)" else "تعذّر حفظ حزمة المشروع")
    }
  }

  fun importPortableBundleFromUri(sourceUri: Uri) {
    scope.launch {
      val bundle = PortableProjectPackager.importProjectFromSafUri(app, sourceUri)
      if (bundle == null) {
        postMessage("تعذّر قراءة حزمة المشروع المحددة")
        return@launch
      }
      val imported = bundle.project.copy(projectId = state.value.project.projectId)
      applyState(imported, true, true, null)
      refreshMissingThumbnails(imported, emptySet())
      syncPlayerQueue(imported)
      postMessage("تم استيراد حزمة المشروع «${imported.title}» بنجاح")
    }
  }

  fun exportProjectVideo(bypassGuard: Boolean = false) {
    if (state.value.isExporting) return
    if (!GlobalActionDebouncer.instance.allow("editor_export_btn")) return
    val project = state.value.project
    val mainClips = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }
    if (mainClips.isEmpty()) {
      postMessage("أضف مقطع فيديو على الأقل قبل التصدير")
      return
    }
    val brokenClip =
      mainClips.firstOrNull { clip ->
        !clip.isFreezeFrame &&
          !clip.isProceduralGenerator &&
          !NetworkAndMediaSafety.isMediaUriAccessible(app, clip.sourceUri)
      }
    if (brokenClip != null) {
      postMessage("تعذّر الوصول إلى «${brokenClip.displayName}» — قد يكون حُذف أو نُقل")
      return
    }
    val estimatedBytes = state.value.renderEstimate.estimatedSizeBytes.coerceAtLeast(15L * 1024L * 1024L)
    val spaceCheck = StoragePreflightGuard.checkStorageForTask(app, estimatedBytes)
    if (!spaceCheck.hasEnoughSpace) {
      postMessage(spaceCheck.messageAr)
      return
    }
    scope.launch {
      val settings = settingsRepository.settingsFlow.first()
      if (!bypassGuard) {
        val totalMs = TimelineEngine.totalTimelineDurationMs(project)
        val isHeavyExport = totalMs >= 20_000L || project.targetHeightPx >= 1080 || project.exportOriginal4K
        val safety =
          ThermalAndBatteryGuard.evaluateCurrentDevice(
            context = app,
            thermalGuardEnabled = settings.thermalGuardEnabled,
            requireChargingForHeavyExports = settings.requireChargingForHeavyExports,
            isHeavyExport = isHeavyExport,
          )
        if (safety.level != ExportSafetyLevel.SAFE) {
          state.update { it.copy(exportGuardDecision = safety) }
          return@launch
        }
      }
      val startMs = System.currentTimeMillis()
      state.update {
        it.copy(
          isExporting = true,
          exportProgress = 2,
          exportStageLabel = "تهيئة التصدير...",
          lastExportResult = null,
          exportGuardDecision = null,
        )
      }
      val res =
        VideoTransformerEngine.exportTimelineProject(app, project, settings.saveFolderUri) { pct, stage ->
          state.update { it.copy(exportProgress = pct, exportStageLabel = stage) }
        }
      val elapsed = System.currentTimeMillis() - startMs
      if (res != null) {
        val currentProjectId = state.value.project.projectId
        if (currentProjectId > 0L) {
          studioDao.getProjectById(currentProjectId)?.let { existing ->
            studioDao.upsertProject(existing.copy(status = "EXPORTED", updatedAt = System.currentTimeMillis()))
          }
        }
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "EDIT_EXPORT",
            title = "تصدير مونتاج: ${res.displayName}",
            details = "${project.aspectRatio.ratioTag} · ${project.targetFps}fps · ${if (TimelineEngine.canLosslessFastTrim(project)) "قص سريع" else "Media3"}",
            status = "SUCCESS",
            bytesProcessed = res.sizeBytes,
            durationMs = elapsed,
          )
        )
        state.update {
          it.copy(
            isExporting = false,
            exportProgress = 100,
            lastExportResult = res,
            statusMessage = "تم تصدير الفيديو بنجاح: ${res.displayName}",
          )
        }
      } else {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "EDIT_EXPORT",
            title = "فشل تصدير: ${project.title}",
            details = "تحقق من صلاحية ملفات المصدر في الخط الزمني",
            status = "FAILED",
            durationMs = elapsed,
          )
        )
        state.update {
          it.copy(
            isExporting = false,
            exportProgress = 0,
            statusMessage = "تعذّر إكمال التصدير؛ تأكد من صلاحية مقاطع المصدر",
          )
        }
      }
    }
  }
}

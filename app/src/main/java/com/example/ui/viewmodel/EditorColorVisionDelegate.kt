package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import com.example.editor.AspectRatioPreset
import com.example.editor.AutoReframeConfig
import com.example.editor.ClipAttributes
import com.example.editor.ColorLabEngine
import com.example.editor.EasingCurve
import com.example.editor.ManualBlurRegion
import com.example.editor.MlKitVisionEngine
import com.example.editor.NormalizedBoxKeyframe
import com.example.editor.ObjectAttachMode
import com.example.editor.ProceduralBgType
import com.example.editor.SmilingFrameCandidate
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.TransformKeyframe
import com.example.editor.gl.ProceduralCarrierGenerator
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles Color Lab grading, 3D LUTs, keyframes, procedural backgrounds, and local ML Kit Vision
 * tracking/reframe/blur features on behalf of [VideoEditorViewModel].
 */
internal class EditorColorVisionDelegate(
  private val app: Application,
  private val scope: CoroutineScope,
  private val state: MutableStateFlow<VideoEditorUiState>,
  private val applyState: (next: TimelineProjectState, pushUndo: Boolean, scheduleSave: Boolean, preferredSelectedId: String?) -> Unit,
  private val syncPlayer: (TimelineProjectState) -> Unit,
  private val updateClipAttributes: ((ClipAttributes) -> ClipAttributes) -> Unit,
  private val postMessage: (String) -> Unit,
) {

  fun pickWhiteBalanceAt(normX: Float, normY: Float) {
    val snap = state.value
    val clip = snap.selectedClip ?: return
    state.update { it.copy(eyedropperMode = false) }
    scope.launch {
      val bmp = VideoEditorMediaHelper.extractFrameBitmapAtPlayhead(app, clip, snap.playheadMs) ?: run {
        postMessage("تعذّر أخذ عينة من الإطار الحالي")
        return@launch
      }
      val px = (normX.coerceIn(0f, 1f) * (bmp.width - 1)).roundToInt().coerceIn(0, bmp.width - 1)
      val py = (normY.coerceIn(0f, 1f) * (bmp.height - 1)).roundToInt().coerceIn(0, bmp.height - 1)
      val pixel = bmp.getPixel(px, py)
      bmp.recycle()
      updateClipAttributes { attr ->
        attr.copy(colorGrading = ColorLabEngine.computeWhiteBalanceFromPixel(pixel, attr.colorGrading))
      }
      postMessage("تم ضبط توازن اللون الأبيض بالقطّارة بنجاح")
    }
  }

  fun applyReinhardColorMatchFromUri(refImageUri: Uri) {
    val snap = state.value
    val clip = snap.selectedClip ?: return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val refBmp = ColorLabEngine.loadBitmapSampleFromUri(app, refImageUri, maxDim = 160)
      val srcBmp = VideoEditorMediaHelper.extractFrameBitmapAtPlayhead(app, clip, snap.playheadMs)
      if (refBmp == null || srcBmp == null) {
        refBmp?.recycle()
        srcBmp?.recycle()
        state.update { it.copy(isAnalyzing = false) }
        postMessage("تعذّر قراءة الصورة المرجعية أو إطار الفيديو")
        return@launch
      }
      val srcSmall = Bitmap.createScaledBitmap(srcBmp, 96, 54, true)
      val refSmall = Bitmap.createScaledBitmap(refBmp, 96, 54, true)
      val srcPx = IntArray(srcSmall.width * srcSmall.height)
      val refPx = IntArray(refSmall.width * refSmall.height)
      srcSmall.getPixels(srcPx, 0, srcSmall.width, 0, 0, srcSmall.width, srcSmall.height)
      refSmall.getPixels(refPx, 0, refSmall.width, 0, 0, refSmall.width, refSmall.height)
      if (srcSmall !== srcBmp) srcSmall.recycle()
      if (refSmall !== refBmp) refSmall.recycle()
      srcBmp.recycle()
      refBmp.recycle()

      updateClipAttributes { attr ->
        attr.copy(colorGrading = ColorLabEngine.computeReinhardColorMatch(srcPx, refPx, attr.colorGrading))
      }
      state.update { it.copy(isAnalyzing = false) }
      postMessage("تمت مطابقة ألوان الصورة المرجعية عبر خوارزمية Reinhard بنجاح")
    }
  }

  fun importCubeLutFromUri(cubeUri: Uri) {
    state.value.selectedClip ?: return
    scope.launch {
      val content =
        withContext(Dispatchers.IO) {
          runCatching {
            app.contentResolver.openInputStream(cubeUri)?.bufferedReader()?.use { it.readText() }
          }.getOrNull()
        }
      if (content.isNullOrBlank()) {
        postMessage("تعذّر فتح ملف .cube")
        return@launch
      }
      val parsed = ColorLabEngine.parseCubeLut(content)
      if (parsed == null) {
        postMessage("صيغة ملف .cube غير صالحة أو حجمه غير مدعوم")
        return@launch
      }
      updateClipAttributes { attr ->
        attr.copy(
          colorGrading =
            attr.colorGrading.copy(
              activeLutId = null,
              customCubeLutText = content,
              customCubeLutName = parsed.title,
            )
        )
      }
      postMessage("تم تطبيق LUT 3D: «${parsed.title}» (${parsed.size}³)")
    }
  }

  fun addTransformKeyframeAtPlayhead(
    posX: Float,
    posY: Float,
    scale: Float,
    rotationDeg: Float,
    opacity: Float,
    easing: EasingCurve,
  ) {
    val clip = state.value.selectedClip ?: return
    val eff = TimelineEngine.effectiveDurationMs(clip).coerceAtLeast(300L)
    val frac = ((state.value.playheadMs - clip.timelineStartMs).toFloat() / eff.toFloat()).coerceIn(0f, 1f)
    val kf =
      TransformKeyframe(
        id = UUID.randomUUID().toString(),
        timeFraction = frac,
        posX = posX.coerceIn(-1f, 1f),
        posY = posY.coerceIn(-1f, 1f),
        scale = scale.coerceIn(0.2f, 3.0f),
        rotationDeg = rotationDeg.coerceIn(-180f, 180f),
        opacity = opacity.coerceIn(0f, 1f),
        easing = easing,
      )
    updateClipAttributes { attr ->
      val filtered = attr.transformKeyframes.filterNot { abs(it.timeFraction - frac) < 0.03f }
      attr.copy(transformKeyframes = (filtered + kf).sortedBy { it.timeFraction })
    }
    postMessage("تم تثبيت نقطة مفتاحية (Keyframe) عند ${(frac * 100).roundToInt()}%")
  }

  fun removeTransformKeyframe(keyframeId: String) {
    updateClipAttributes { attr ->
      attr.copy(transformKeyframes = attr.transformKeyframes.filterNot { it.id == keyframeId })
    }
  }

  fun addProceduralBackgroundClip(
    type: ProceduralBgType,
    durationMs: Long,
    trackType: TrackType,
  ) {
    if (type == ProceduralBgType.NONE) return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val carrierUri = ProceduralCarrierGenerator.ensureCarrierMp4(app, durationMs)
      state.update { it.copy(isAnalyzing = false) }
      if (carrierUri.isNullOrBlank()) {
        postMessage("تعذّر توليد مقطع الخلفية البرمجية")
        return@launch
      }
      val clip =
        TimelineClip(
          id = UUID.randomUUID().toString(),
          trackType = trackType,
          sourceUri = carrierUri,
          displayName = type.labelAr,
          sourceDurationMs = durationMs,
          trimStartMs = 0L,
          trimEndMs = durationMs,
          isProceduralGenerator = true,
          sourceWidth = 1920,
          sourceHeight = 1080,
          attributes = ClipAttributes(proceduralBg = type),
        )
      val cur = state.value.project
      val atMs = if (trackType == TrackType.MAIN_VIDEO) 0L else state.value.playheadMs
      val next = TimelineEngine.appendClip(cur, clip, trackType = trackType, atTimelineMs = atMs)
      applyState(next, true, true, clip.id)
      syncPlayer(next)
      postMessage("تم إدراج «${type.labelAr}» (${durationMs / 1000L} ثوانٍ)")
    }
  }

  fun scanFacesAndToggleBlur(enableBlur: Boolean) {
    val clip = state.value.selectedClip ?: return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val faces =
        if (clip.attributes.trackedFaces.isNotEmpty()) clip.attributes.trackedFaces
        else MlKitVisionEngine.scanFacesAcrossClip(app, clip)
      state.update { it.copy(isAnalyzing = false) }
      updateClipAttributes { attr ->
        attr.copy(autoFaceBlurEnabled = enableBlur, trackedFaces = faces)
      }
      postMessage(
        if (faces.isEmpty()) "لم يتم العثور على وجوه واضحة في هذا المقطع"
        else "تم رصد ${faces.size} وجوه محلياً عبر ML Kit وتفعيل تغبيش الخصوصية"
      )
    }
  }

  fun toggleFaceBlurEnabled(enabled: Boolean, intensity: Float) {
    val clip = state.value.selectedClip ?: return
    if (enabled && clip.attributes.trackedFaces.isEmpty()) {
      scanFacesAndToggleBlur(enableBlur = true)
    } else {
      updateClipAttributes { attr ->
        attr.copy(autoFaceBlurEnabled = enabled, faceBlurIntensity = intensity.coerceIn(0.15f, 1.0f))
      }
    }
  }

  fun toggleFaceExclusion(clusterId: Int) {
    updateClipAttributes { attr ->
      attr.copy(
        trackedFaces =
          attr.trackedFaces.map { f ->
            if (f.clusterId == clusterId) f.copy(excludedFromBlur = !f.excludedFromBlur) else f
          }
      )
    }
  }

  fun scanAndTrackObjects() {
    val clip = state.value.selectedClip ?: return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val objs = MlKitVisionEngine.trackObjectsAcrossClip(app, clip)
      state.update { it.copy(isAnalyzing = false) }
      updateClipAttributes { attr -> attr.copy(trackedObjects = objs) }
      postMessage(
        if (objs.isEmpty()) "لم يتم رصد أجسام متحركة بارزة في المقطع"
        else "تم تتبع ${objs.size} أجسام بنجاح لربط سهم أو نص أو تغبيش"
      )
    }
  }

  fun updateTrackedObjectBinding(trackingId: Int, mode: ObjectAttachMode, customLabel: String) {
    updateClipAttributes { attr ->
      attr.copy(
        trackedObjects =
          attr.trackedObjects.map { o ->
            if (o.trackingId == trackingId) {
              o.copy(attachMode = mode, customLabelText = customLabel.ifBlank { o.labelAr })
            } else o
          }
      )
    }
  }

  fun enableSmartAutoReframe916() {
    val clip = state.value.selectedClip ?: return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val reframe = MlKitVisionEngine.analyzeAutoReframeCenters(app, clip)
      state.update { it.copy(isAnalyzing = false) }
      val cur = state.value.project
      val updated =
        cur.copy(
          aspectRatio = AspectRatioPreset.RATIO_9_16,
          clips =
            cur.clips.map { c ->
              if (c.id == clip.id) c.copy(attributes = c.attributes.copy(autoReframe = reframe))
              else c
            },
        )
      applyState(updated, true, true, null)
      syncPlayer(updated)
      postMessage("تم تفعيل إعادة التأطير الذكي 9:16 المتتبع للوجه (${reframe.samples.size} عينة)")
    }
  }

  fun disableSmartAutoReframe() {
    updateClipAttributes { it.copy(autoReframe = AutoReframeConfig(enabled = false)) }
    postMessage("تم إيقاف إعادة التأطير التلقائي")
  }

  fun findBestSmilingFrames() {
    val clip = state.value.selectedClip ?: return
    scope.launch {
      state.update { it.copy(isAnalyzing = true) }
      val candidates = MlKitVisionEngine.findBestSmilingFrames(app, clip)
      state.update { it.copy(isAnalyzing = false, smilingFrameCandidates = candidates) }
      postMessage(
        if (candidates.isEmpty()) "لم يتم العثور على وجوه مبتسمة في هذا المقطع"
        else "تم اختيار أفضل ${candidates.size} لقطات مبتسمة للمصغرات"
      )
    }
  }

  fun insertSmilingCandidateAsFreezeFrame(candidate: SmilingFrameCandidate) {
    val target = state.value.selectedClip ?: return
    val next =
      TimelineEngine.insertFreezeFrame(
        state = state.value.project,
        targetClipId = target.id,
        playheadMs = state.value.playheadMs,
        freezeImageUri = candidate.previewUriString,
        freezeDurationMs = 2000L,
      )
    applyState(next, true, true, null)
    syncPlayer(next)
    postMessage("تم إدراج اللقطة المبتسمة في الخط الزمني")
  }

  fun addManualBlurAtPlayhead(centerX: Float, centerY: Float, widthNorm: Float, heightNorm: Float) {
    val clip = state.value.selectedClip ?: return
    val startMs = state.value.playheadMs
    val endMs = (startMs + 4000L).coerceAtMost(clip.timelineStartMs + TimelineEngine.effectiveDurationMs(clip))
    val region =
      ManualBlurRegion(
        id = UUID.randomUUID().toString(),
        title = "منطقة تغبيش (${clip.attributes.manualBlurRegions.size + 1})",
        startMs = startMs,
        endMs = endMs.coerceAtLeast(startMs + 500L),
        keyframes = listOf(NormalizedBoxKeyframe(0f, centerX, centerY, widthNorm, heightNorm)),
      )
    updateClipAttributes { attr -> attr.copy(manualBlurRegions = attr.manualBlurRegions + region) }
    postMessage("تمت إضافة منطقة تغبيش متحركة قابلة للتحريك عبر Keyframes")
  }

  fun addManualBlurKeyframe(regionId: String, centerX: Float, centerY: Float, widthNorm: Float, heightNorm: Float) {
    val playhead = state.value.playheadMs
    updateClipAttributes { attr ->
      attr.copy(
        manualBlurRegions =
          attr.manualBlurRegions.map { reg ->
            if (reg.id != regionId) reg
            else {
              val span = (reg.endMs - reg.startMs).coerceAtLeast(300L).toFloat()
              val frac = ((playhead - reg.startMs).toFloat() / span).coerceIn(0f, 1f)
              val kf = NormalizedBoxKeyframe(frac, centerX, centerY, widthNorm, heightNorm)
              val filtered = reg.keyframes.filterNot { abs(it.timeFraction - frac) < 0.04f }
              reg.copy(keyframes = (filtered + kf).sortedBy { it.timeFraction })
            }
          }
      )
    }
    postMessage("تم تثبيت موضع التغبيش عند مؤشر الزمن")
  }

  fun removeManualBlurRegion(regionId: String) {
    updateClipAttributes { attr ->
      attr.copy(manualBlurRegions = attr.manualBlurRegions.filterNot { it.id == regionId })
    }
  }
}

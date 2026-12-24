package com.example.editor.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import com.example.R
import com.example.editor.AnimatedGeometryMath
import com.example.editor.EditorFontChoice
import com.example.editor.ObjectAttachMode
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter

/**
 * Single composite BitmapOverlay that renders all Phase 6 dynamic graphic overlays onto one reusable
 * ARGB_8888 Bitmap canvas per frame, taking advantage of Media3 BitmapOverlay.getTextureId()'s
 * generationId change detection without leaking GL textures or allocating Bitmaps per frame:
 * - Tracked Object Arrow / Label tags
 * - Styled Arabic Text Layers (Stroke, Shadow, Glow, Typewriter, Fade, Slide, Curved Arc)
 * - Motion Graphics Templates (Luxury Intro/Outro, Lower Third, Follow Popup, Quote, Stats)
 * - Animated Path / Line Drawing Reveal & Freehand Brush Strokes
 * - Dynamic ZXing QR Code
 * - Burned-in SMPTE Timecode / Date Stamp
 * - Static / Bouncing Anti-Piracy Watermark
 * - In-Video Chapter Progress Bar
 * - Burn-in .srt Subtitles with Karaoke Word-by-Word Highlight
 */
@OptIn(UnstableApi::class)
class VidehatakDynamicOverlay(
  private val context: Context,
  private val project: TimelineProjectState,
  private val targetClip: TimelineClip? = null,
) : BitmapOverlay() {

  private var canvasBitmap: Bitmap? = null
  private var canvas: Canvas? = null
  private var cachedQrBitmap: Bitmap? = null
  private var cachedQrContent: String = ""
  private var lastVideoSize = Size(1280, 720)

  private val fontCache = mutableMapOf<EditorFontChoice, Typeface>()
  private val totalDurationMs = TimelineEngine.totalTimelineDurationMs(project).coerceAtLeast(1000L)

  private fun getFont(choice: EditorFontChoice): Typeface {
    return fontCache.getOrPut(choice) {
      val resId =
        when (choice) {
          EditorFontChoice.CAIRO -> R.font.cairo
          EditorFontChoice.IBM_PLEX -> R.font.ibm_plex_sans_arabic
          EditorFontChoice.JETBRAINS_MONO -> R.font.jetbrains_mono
        }
      runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull() ?: Typeface.DEFAULT_BOLD
    }
  }

  override fun configure(videoSize: Size) {
    super.configure(videoSize)
    lastVideoSize = videoSize
    ensureBitmap(videoSize.width, videoSize.height)
  }

  private fun ensureBitmap(videoW: Int, videoH: Int): Bitmap {
    // Cap overlay canvas at 1280px max edge for fast GPU upload while keeping sharp vector crispness
    val maxDim = maxOf(videoW, videoH).coerceAtLeast(640)
    val scale = if (maxDim > 1280) 1280f / maxDim.toFloat() else 1f
    val w = (videoW * scale).toInt().coerceIn(320, 1280)
    val h = (videoH * scale).toInt().coerceIn(240, 1280)
    val existing = canvasBitmap
    if (existing != null && !existing.isRecycled && existing.width == w && existing.height == h) {
      return existing
    }
    existing?.recycle()
    val created = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    canvasBitmap = created
    canvas = Canvas(created)
    return created
  }

  override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
    return OverlaySettings.Builder()
      .setAlphaScale(1f)
      .build()
  }

  override fun getBitmap(presentationTimeUs: Long): Bitmap {
    val bmp = ensureBitmap(lastVideoSize.width, lastVideoSize.height)
    val c = canvas ?: Canvas(bmp).also { canvas = it }
    c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

    val w = bmp.width.toFloat()
    val h = bmp.height.toFloat()
    val localMs = presentationTimeUs.coerceAtLeast(0L) / 1000L
    val timelineMs = (targetClip?.timelineStartMs ?: 0L) + localMs

    // 1. Moving Object Tracking Arrows & Labels
    targetClip?.attributes?.trackedObjects?.forEach { track ->
      if (track.attachMode != ObjectAttachMode.BLUR) {
        val box = AnimatedGeometryMath.interpolateTimedBoxes(track.samples, localMs)
        if (box != null) {
          DynamicOverlayGraphicDrawers.drawTrackedObjectTag(
            c, w, h, box, track.attachMode, track.customLabelText, track.accentColorArgb.toInt(), ::getFont,
          )
        }
      }
    }

    // 2. Animated Freehand / Path Reveal Drawings
    project.pathDrawings.forEach { layer ->
      if (timelineMs in layer.startMs..layer.endMs && layer.points.size >= 2) {
        DynamicOverlayGraphicDrawers.drawPathLayer(c, w, h, layer, timelineMs)
      }
    }

    // 3. Motion Graphics Templates (Intro, Outro, Lower Third, Follow Popup, Quote, Stats)
    project.motionTemplates.forEach { tpl ->
      val end = tpl.startMs + tpl.durationMs.coerceAtLeast(500L)
      if (timelineMs in tpl.startMs..end) {
        val progress = ((timelineMs - tpl.startMs).toFloat() / tpl.durationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        DynamicOverlayGraphicDrawers.drawMotionTemplate(c, w, h, tpl, progress, ::getFont)
      }
    }

    // 4. Styled Arabic Text Layers (non-matte overlays)
    project.textLayers.filter { !it.useVideoMatte }.forEach { txt ->
      if (timelineMs in txt.startMs..txt.endMs && txt.text.isNotBlank()) {
        DynamicOverlayGraphicDrawers.drawStyledTextLayer(c, w, h, txt, timelineMs, ::getFont)
      }
    }

    // 5. Dynamic QR Code Overlay
    if (project.qrOverlay.enabled && project.qrOverlay.contentUrl.isNotBlank()) {
      obtainQrBitmap(project.qrOverlay.contentUrl)?.let { qrBmp ->
        DynamicOverlayHudDrawers.drawQrOverlay(c, w, h, project, qrBmp, ::getFont)
      }
    }

    // 6. Burned-in Timecode / Date Stamp
    if (project.timecodeStamp.enabled) {
      DynamicOverlayHudDrawers.drawTimecodeStamp(c, w, h, project, timelineMs, ::getFont)
    }

    // 7. Static / Bouncing Anti-Piracy Watermark
    if (project.watermark.enabled && project.watermark.text.isNotBlank()) {
      DynamicOverlayHudDrawers.drawWatermark(c, w, h, project, timelineMs, ::getFont)
    }

    // 8. In-Video Chapter Progress Bar
    if (project.chapterProgressBar.enabled && project.chapters.isNotEmpty()) {
      DynamicOverlayHudDrawers.drawChapterProgressBar(c, w, h, project, timelineMs, totalDurationMs, ::getFont)
    }

    // 9. Burned-in Subtitles with Karaoke Word-by-Word Highlight
    if (project.subtitleStyle.burnInEnabled && project.subtitles.isNotEmpty()) {
      val activeCue = project.subtitles.firstOrNull { timelineMs in it.startMs..it.endMs }
      if (activeCue != null) {
        DynamicOverlayHudDrawers.drawSubtitleCue(c, w, h, project, activeCue, timelineMs, ::getFont)
      }
    }

    return bmp
  }

  private fun obtainQrBitmap(content: String): Bitmap? {
    val existing = cachedQrBitmap
    if (existing != null && !existing.isRecycled && cachedQrContent == content) return existing
    existing?.recycle()
    return runCatching {
      val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, 220, 220)
      val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
      for (x in 0 until matrix.width) {
        for (y in 0 until matrix.height) {
          bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
        }
      }
      cachedQrContent = content
      cachedQrBitmap = bmp
      bmp
    }.getOrNull()
  }

  override fun release() {
    super.release()
    canvasBitmap?.recycle()
    canvasBitmap = null
    cachedQrBitmap?.recycle()
    cachedQrBitmap = null
    canvas = null
  }

  companion object {
    fun hasAnyDynamicOverlays(project: TimelineProjectState, clip: TimelineClip?): Boolean {
      val hasTrackedTags =
        clip?.attributes?.trackedObjects?.any { it.attachMode != ObjectAttachMode.BLUR } == true
      val hasRegularText = project.textLayers.any { !it.useVideoMatte && it.text.isNotBlank() }
      val hasTemplates = project.motionTemplates.isNotEmpty()
      val hasPaths = project.pathDrawings.any { it.points.size >= 2 }
      val hasChaptersBar = project.chapterProgressBar.enabled && project.chapters.isNotEmpty()
      val hasQr = project.qrOverlay.enabled && project.qrOverlay.contentUrl.isNotBlank()
      val hasTc = project.timecodeStamp.enabled
      val hasWm = project.watermark.enabled && project.watermark.text.isNotBlank()
      val hasSubs = project.subtitleStyle.burnInEnabled && project.subtitles.isNotEmpty()
      return hasTrackedTags ||
        hasRegularText ||
        hasTemplates ||
        hasPaths ||
        hasChaptersBar ||
        hasQr ||
        hasTc ||
        hasWm ||
        hasSubs
    }

    fun buildOverlayEffectIfNeeded(
      context: Context,
      project: TimelineProjectState,
      clip: TimelineClip?,
    ): OverlayEffect? {
      if (!hasAnyDynamicOverlays(project, clip)) return null
      val overlay = VidehatakDynamicOverlay(context = context, project = project, targetClip = clip)
      return OverlayEffect(listOf(overlay))
    }
  }
}

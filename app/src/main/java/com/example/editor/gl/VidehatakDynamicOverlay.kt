package com.example.editor.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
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
import com.example.editor.MotionTemplateLayer
import com.example.editor.MotionTemplateType
import com.example.editor.ObjectAttachMode
import com.example.editor.OverlayCorner
import com.example.editor.PathBrushStyle
import com.example.editor.PathDrawLayer
import com.example.editor.SubtitleEditorEngine
import com.example.editor.TextAnimationType
import com.example.editor.TextLayerConfig
import com.example.editor.TimecodeStampStyle
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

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
          drawTrackedObjectTag(c, w, h, box, track.attachMode, track.customLabelText, track.accentColorArgb.toInt())
        }
      }
    }

    // 2. Animated Freehand / Path Reveal Drawings
    project.pathDrawings.forEach { layer ->
      if (timelineMs in layer.startMs..layer.endMs && layer.points.size >= 2) {
        drawPathLayer(c, w, h, layer, timelineMs)
      }
    }

    // 3. Motion Graphics Templates (Intro, Outro, Lower Third, Follow Popup, Quote, Stats)
    project.motionTemplates.forEach { tpl ->
      val end = tpl.startMs + tpl.durationMs.coerceAtLeast(500L)
      if (timelineMs in tpl.startMs..end) {
        val progress = ((timelineMs - tpl.startMs).toFloat() / tpl.durationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        drawMotionTemplate(c, w, h, tpl, progress)
      }
    }

    // 4. Styled Arabic Text Layers (non-matte overlays)
    project.textLayers.filter { !it.useVideoMatte }.forEach { txt ->
      if (timelineMs in txt.startMs..txt.endMs && txt.text.isNotBlank()) {
        drawStyledTextLayer(c, w, h, txt, timelineMs)
      }
    }

    // 5. Dynamic QR Code Overlay
    if (project.qrOverlay.enabled && project.qrOverlay.contentUrl.isNotBlank()) {
      drawQrOverlay(c, w, h)
    }

    // 6. Burned-in Timecode / Date Stamp
    if (project.timecodeStamp.enabled) {
      drawTimecodeStamp(c, w, h, timelineMs)
    }

    // 7. Static / Bouncing Anti-Piracy Watermark
    if (project.watermark.enabled && project.watermark.text.isNotBlank()) {
      drawWatermark(c, w, h, timelineMs)
    }

    // 8. In-Video Chapter Progress Bar
    if (project.chapterProgressBar.enabled && project.chapters.isNotEmpty()) {
      drawChapterProgressBar(c, w, h, timelineMs)
    }

    // 9. Burned-in Subtitles with Karaoke Word-by-Word Highlight
    if (project.subtitleStyle.burnInEnabled && project.subtitles.isNotEmpty()) {
      val activeCue = project.subtitles.firstOrNull { timelineMs in it.startMs..it.endMs }
      if (activeCue != null) {
        drawSubtitleCue(c, w, h, activeCue, timelineMs)
      }
    }

    return bmp
  }

  private fun drawTrackedObjectTag(
    c: Canvas,
    w: Float,
    h: Float,
    box: AnimatedGeometryMath.NormBox,
    mode: ObjectAttachMode,
    label: String,
    accent: Int,
  ) {
    val cx = box.centerX * w
    val topY = ((box.centerY - box.heightNorm * 0.5f) * h).coerceAtLeast(24f)
    val scale = h / 720f

    val boxPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = 3f * scale
      }
    val rect =
      RectF(
        (box.centerX - box.widthNorm * 0.5f) * w,
        (box.centerY - box.heightNorm * 0.5f) * h,
        (box.centerX + box.widthNorm * 0.5f) * w,
        (box.centerY + box.heightNorm * 0.5f) * h,
      )
    c.drawRoundRect(rect, 14f * scale, 14f * scale, boxPaint)

    if (mode == ObjectAttachMode.ARROW_TAG) {
      val arrowPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = accent
          strokeWidth = 5f * scale
          strokeCap = Paint.Cap.ROUND
          style = Paint.Style.STROKE
        }
      val startY = (topY - 46f * scale).coerceAtLeast(10f)
      val endY = (topY - 8f * scale).coerceAtLeast(startY + 12f)
      c.drawLine(cx, startY, cx, endY, arrowPaint)
      c.drawLine(cx - 12f * scale, endY - 12f * scale, cx, endY, arrowPaint)
      c.drawLine(cx + 12f * scale, endY - 12f * scale, cx, endY, arrowPaint)
    }

    val cleanLabel = label.trim().ifEmpty { "هدف متتبع" }
    val textPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f * scale
        typeface = getFont(EditorFontChoice.CAIRO)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
      }
    val textW = textPaint.measureText(cleanLabel) + 28f * scale
    val pillTop = (topY - (if (mode == ObjectAttachMode.ARROW_TAG) 82f else 44f) * scale).coerceAtLeast(8f)
    val pillRect = RectF(cx - textW * 0.5f, pillTop, cx + textW * 0.5f, pillTop + 34f * scale)
    c.drawRoundRect(
      pillRect,
      14f * scale,
      14f * scale,
      Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 9, 13, 22) },
    )
    c.drawRoundRect(
      pillRect,
      14f * scale,
      14f * scale,
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = 2f * scale
      },
    )
    c.drawText(cleanLabel, cx, pillRect.bottom - 9f * scale, textPaint)
  }

  private fun drawPathLayer(c: Canvas, w: Float, h: Float, layer: PathDrawLayer, timelineMs: Long) {
    val fullPath = Path()
    val pts = layer.points
    fullPath.moveTo(pts.first().x * w, pts.first().y * h)
    for (i in 1 until pts.size) {
      val prev = pts[i - 1]
      val cur = pts[i]
      val midX = ((prev.x + cur.x) * 0.5f) * w
      val midY = ((prev.y + cur.y) * 0.5f) * h
      fullPath.quadTo(prev.x * w, prev.y * h, midX, midY)
    }
    fullPath.lineTo(pts.last().x * w, pts.last().y * h)

    val revealSpan = ((layer.endMs - layer.startMs).coerceAtLeast(400L) * 0.55f).coerceAtMost(2400f)
    val frac =
      if (layer.animateReveal) ((timelineMs - layer.startMs).toFloat() / revealSpan).coerceIn(0.05f, 1f)
      else 1f

    val drawPath = Path()
    val measure = PathMeasure(fullPath, false)
    measure.getSegment(0f, measure.length * frac, drawPath, true)

    val scale = h / 720f
    val strokeW = layer.strokeWidthDp.coerceIn(2f, 24f) * scale
    val paint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = layer.colorArgb.toInt()
        style = Paint.Style.STROKE
        strokeWidth = strokeW
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        when (layer.brushStyle) {
          PathBrushStyle.SOLID_PEN -> Unit
          PathBrushStyle.NEON_HIGHLIGHT ->
            maskFilter = BlurMaskFilter(strokeW * 1.4f, BlurMaskFilter.Blur.SOLID)
          PathBrushStyle.DASHED_ARROW ->
            pathEffect = DashPathEffect(floatArrayOf(18f * scale, 12f * scale), 0f)
        }
      }
    c.drawPath(drawPath, paint)

    if (layer.brushStyle == PathBrushStyle.DASHED_ARROW) {
      val pos = FloatArray(2)
      val tan = FloatArray(2)
      measure.getPosTan(measure.length * frac, pos, tan)
      val angle = atan2(tan[1].toDouble(), tan[0].toDouble())
      val headLen = 18f * scale
      val headPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = layer.colorArgb.toInt()
          style = Paint.Style.STROKE
          strokeWidth = strokeW
          strokeCap = Paint.Cap.ROUND
        }
      val a1 = angle + Math.toRadians(150.0)
      val a2 = angle - Math.toRadians(150.0)
      c.drawLine(pos[0], pos[1], pos[0] + (cos(a1) * headLen).toFloat(), pos[1] + (sin(a1) * headLen).toFloat(), headPaint)
      c.drawLine(pos[0], pos[1], pos[0] + (cos(a2) * headLen).toFloat(), pos[1] + (sin(a2) * headLen).toFloat(), headPaint)
    }
  }

  private fun drawStyledTextLayer(
    c: Canvas,
    w: Float,
    h: Float,
    layer: TextLayerConfig,
    timelineMs: Long,
  ) {
    val span = (layer.endMs - layer.startMs).coerceAtLeast(300L).toFloat()
    val progress = ((timelineMs - layer.startMs).toFloat() / span).coerceIn(0f, 1f)
    val introFrac = (progress / 0.25f).coerceIn(0f, 1f)
    val outroFrac = ((1f - progress) / 0.15f).coerceIn(0f, 1f)
    val alphaMult =
      when (layer.animation) {
        TextAnimationType.FADE -> min(introFrac, outroFrac)
        TextAnimationType.SLIDE_UP -> min(introFrac, outroFrac)
        else -> outroFrac
      }

    val displayedText =
      if (layer.animation == TextAnimationType.TYPEWRITER) {
        val count = ((progress * 2.2f).coerceIn(0f, 1f) * layer.text.length).toInt().coerceIn(1, layer.text.length)
        layer.text.take(count)
      } else {
        layer.text
      }

    val scale = h / 720f
    val tf = getFont(layer.font)
    val fontSizePx = layer.fontSizeSp.coerceIn(14f, 96f) * scale * 1.15f
    val cx = layer.posX * w
    val cyOffset =
      if (layer.animation == TextAnimationType.SLIDE_UP) (1f - introFrac) * 44f * scale else 0f
    val cy = (layer.posY * h) + cyOffset

    if (layer.animation == TextAnimationType.CURVED_ARC) {
      val arcRadius = w * 0.36f
      val arcPath = Path().apply {
        val oval = RectF(cx - arcRadius, cy - arcRadius * 0.4f, cx + arcRadius, cy + arcRadius * 1.6f)
        addArc(oval, -155f, 130f)
      }
      val fillPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = layer.textColorArgb.toInt()
          alpha = (alphaMult * 255).toInt().coerceIn(0, 255)
          textSize = fontSizePx
          typeface = tf
          textAlign = Paint.Align.CENTER
          if (layer.shadowRadiusPx > 0f) {
            setShadowLayer(layer.shadowRadiusPx * scale, 2f * scale, 3f * scale, layer.shadowColorArgb.toInt())
          }
        }
      if (layer.strokeWidthPx > 0f) {
        val strokePaint =
          Paint(fillPaint).apply {
            color = layer.strokeColorArgb.toInt()
            alpha = (alphaMult * 255).toInt().coerceIn(0, 255)
            style = Paint.Style.STROKE
            strokeWidth = layer.strokeWidthPx * scale
          }
        c.drawTextOnPath(displayedText, arcPath, 0f, 0f, strokePaint)
      }
      c.drawTextOnPath(displayedText, arcPath, 0f, 0f, fillPaint)
      return
    }

    val boxW = (w * 0.86f).toInt().coerceAtLeast(100)
    val fillTp =
      TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = layer.textColorArgb.toInt()
        alpha = (alphaMult * 255).toInt().coerceIn(0, 255)
        textSize = fontSizePx
        typeface = tf
        if (layer.glowRadiusPx > 0f) {
          setShadowLayer(layer.glowRadiusPx * scale, 0f, 0f, layer.glowColorArgb.toInt())
        } else if (layer.shadowRadiusPx > 0f) {
          setShadowLayer(layer.shadowRadiusPx * scale, 2f * scale, 3f * scale, layer.shadowColorArgb.toInt())
        }
      }

    val fillLayout =
      StaticLayout.Builder
        .obtain(displayedText, 0, displayedText.length, fillTp, boxW)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setIncludePad(false)
        .build()

    c.save()
    c.translate(cx - boxW * 0.5f, cy - fillLayout.height * 0.5f)
    if (layer.strokeWidthPx > 0f) {
      val strokeTp =
        TextPaint(fillTp).apply {
          color = layer.strokeColorArgb.toInt()
          alpha = (alphaMult * 255).toInt().coerceIn(0, 255)
          style = Paint.Style.STROKE
          strokeWidth = layer.strokeWidthPx * scale
          clearShadowLayer()
        }
      StaticLayout.Builder
        .obtain(displayedText, 0, displayedText.length, strokeTp, boxW)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setIncludePad(false)
        .build()
        .draw(c)
    }
    fillLayout.draw(c)
    c.restore()
  }

  private fun drawMotionTemplate(
    c: Canvas,
    w: Float,
    h: Float,
    tpl: MotionTemplateLayer,
    progress: Float,
  ) {
    val scale = h / 720f
    val enter = (progress / 0.18f).coerceIn(0f, 1f)
    val exit = ((1f - progress) / 0.15f).coerceIn(0f, 1f)
    val ease = enter * enter * (3f - 2f * enter) * exit
    val accent = tpl.accentColorArgb.toInt()

    val titlePaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 32f * scale
        typeface = getFont(EditorFontChoice.CAIRO)
        isFakeBoldText = true
      }
    val subPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 226, 232, 240)
        textSize = 22f * scale
        typeface = getFont(EditorFontChoice.IBM_PLEX)
      }

    when (tpl.type) {
      MotionTemplateType.INTRO_LUXURY,
      MotionTemplateType.OUTRO_SUBSCRIBE -> {
        val bgAlpha = (ease * 200).toInt().coerceIn(0, 220)
        c.drawColor(Color.argb(bgAlpha, 9, 13, 22))
        val barW = w * 0.42f * ease
        c.drawRect(
          w * 0.5f - barW * 0.5f,
          h * 0.49f,
          w * 0.5f + barW * 0.5f,
          h * 0.49f + 4f * scale,
          Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent },
        )
        titlePaint.textAlign = Paint.Align.CENTER
        titlePaint.textSize = 44f * scale
        titlePaint.alpha = (ease * 255).toInt()
        subPaint.textAlign = Paint.Align.CENTER
        subPaint.alpha = (ease * 255).toInt()
        c.drawText(tpl.primaryTitle, w * 0.5f, h * 0.45f, titlePaint)
        if (tpl.secondarySubtitle.isNotBlank()) {
          c.drawText(tpl.secondarySubtitle, w * 0.5f, h * 0.57f, subPaint)
        }
      }
      MotionTemplateType.LOWER_THIRD -> {
        val slideOffset = (1f - ease) * (w * 0.25f)
        val boxW = maxOf(titlePaint.measureText(tpl.primaryTitle), subPaint.measureText(tpl.secondarySubtitle)) + 68f * scale
        val rightEdge = w * 0.94f + slideOffset
        val leftEdge = rightEdge - boxW
        val topEdge = h * 0.72f
        val botEdge = topEdge + 92f * scale
        c.drawRoundRect(
          RectF(leftEdge, topEdge, rightEdge, botEdge),
          14f * scale,
          14f * scale,
          Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((220 * ease).toInt(), 15, 23, 42) },
        )
        // Accent vertical strip on right edge (Arabic RTL anchor)
        c.drawRoundRect(
          RectF(rightEdge - 10f * scale, topEdge + 10f * scale, rightEdge - 2f * scale, botEdge - 10f * scale),
          4f * scale,
          4f * scale,
          Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent },
        )
        titlePaint.textAlign = Paint.Align.RIGHT
        subPaint.textAlign = Paint.Align.RIGHT
        c.drawText(tpl.primaryTitle, rightEdge - 24f * scale, topEdge + 40f * scale, titlePaint)
        c.drawText(tpl.secondarySubtitle, rightEdge - 24f * scale, topEdge + 74f * scale, subPaint)
      }
      MotionTemplateType.FOLLOW_POPUP -> {
        val pillW = 340f * scale
        val pillH = 66f * scale
        val px = w * 0.5f
        val py = h * 0.84f + (1f - ease) * 60f * scale
        val rect = RectF(px - pillW * 0.5f, py - pillH * 0.5f, px + pillW * 0.5f, py + pillH * 0.5f)
        c.drawRoundRect(rect, 33f * scale, 33f * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 17, 24, 39) })
        c.drawRoundRect(
          rect,
          33f * scale,
          33f * scale,
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 3f * scale
          },
        )
        titlePaint.textAlign = Paint.Align.CENTER
        titlePaint.textSize = 26f * scale
        c.drawText("🔔 ${tpl.primaryTitle}", px, py + 9f * scale, titlePaint)
      }
      MotionTemplateType.QUOTE_CARD,
      MotionTemplateType.STATS_CARD -> {
        val cardW = w * 0.56f
        val cardH = h * 0.24f
        val left = (w - cardW) * 0.5f
        val top = h * 0.65f + (1f - ease) * 40f * scale
        val rect = RectF(left, top, left + cardW, top + cardH)
        c.drawRoundRect(rect, 18f * scale, 18f * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((220 * ease).toInt(), 9, 13, 22) })
        c.drawRoundRect(
          rect,
          18f * scale,
          18f * scale,
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * scale
          },
        )
        titlePaint.textAlign = Paint.Align.CENTER
        titlePaint.color = accent
        subPaint.textAlign = Paint.Align.CENTER
        c.drawText(tpl.primaryTitle, w * 0.5f, top + cardH * 0.45f, titlePaint)
        c.drawText(tpl.secondarySubtitle, w * 0.5f, top + cardH * 0.78f, subPaint)
      }
    }
  }

  private fun drawQrOverlay(c: Canvas, w: Float, h: Float) {
    val cfg = project.qrOverlay
    val qrBmp = obtainQrBitmap(cfg.contentUrl) ?: return
    val scale = h / 720f
    val boxSize = (min(w, h) * cfg.sizeFraction.coerceIn(0.10f, 0.30f))
    val margin = 22f * scale
    val (left, top) = cornerCoords(cfg.corner, w, h, boxSize + 16f * scale, boxSize + 44f * scale, margin)

    val cardRect = RectF(left, top, left + boxSize + 16f * scale, top + boxSize + 42f * scale)
    c.drawRoundRect(
      cardRect,
      12f * scale,
      12f * scale,
      Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 255, 255, 255) },
    )
    c.drawBitmap(qrBmp, null, RectF(left + 8f * scale, top + 8f * scale, left + 8f * scale + boxSize, top + 8f * scale + boxSize), null)
    val capPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 23, 42)
        textSize = 15f * scale
        typeface = getFont(EditorFontChoice.CAIRO)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
      }
    c.drawText(cfg.caption.take(24), cardRect.centerX(), cardRect.bottom - 10f * scale, capPaint)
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

  private fun drawTimecodeStamp(c: Canvas, w: Float, h: Float, timelineMs: Long) {
    val cfg = project.timecodeStamp
    val label =
      when (cfg.style) {
        TimecodeStampStyle.TIMECODE_SMPTE ->
          AnimatedGeometryMath.formatSmpteTimecode(timelineMs, project.targetFps)
        TimecodeStampStyle.ELAPSED_SECONDS ->
          String.format(Locale.ENGLISH, "%.1fs", timelineMs / 1000f)
        TimecodeStampStyle.REC_CAM_DATE ->
          "● REC ${cfg.dateLabel} · ${AnimatedGeometryMath.formatSmpteTimecode(timelineMs, project.targetFps)}"
      }
    val scale = h / 720f
    val tp =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (cfg.style == TimecodeStampStyle.REC_CAM_DATE) Color.rgb(251, 113, 133) else Color.WHITE
        textSize = 20f * scale
        typeface = getFont(EditorFontChoice.JETBRAINS_MONO)
        isFakeBoldText = true
      }
    val boxW = tp.measureText(label) + 26f * scale
    val boxH = 34f * scale
    val (left, top) = cornerCoords(cfg.corner, w, h, boxW, boxH, 20f * scale)
    c.drawRoundRect(
      RectF(left, top, left + boxW, top + boxH),
      8f * scale,
      8f * scale,
      Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(180, 9, 13, 22) },
    )
    c.drawText(label, left + 13f * scale, top + 24f * scale, tp)
  }

  private fun drawWatermark(c: Canvas, w: Float, h: Float, timelineMs: Long) {
    val wm = project.watermark
    val scale = h / 720f
    val tp =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = (wm.opacity.coerceIn(0.15f, 1f) * 255).toInt()
        textSize = 24f * scale
        typeface = getFont(EditorFontChoice.CAIRO)
        isFakeBoldText = true
        setShadowLayer(4f * scale, 1f, 2f, Color.argb(160, 0, 0, 0))
      }
    if (wm.isBouncing) {
      val (nx, ny) = AnimatedGeometryMath.computeBouncingPosition(timelineMs)
      tp.textAlign = Paint.Align.CENTER
      c.drawText(wm.text, nx * w, ny * h, tp)
    } else {
      val tw = tp.measureText(wm.text) + 12f * scale
      val (left, top) = cornerCoords(wm.corner, w, h, tw, 32f * scale, 22f * scale)
      c.drawText(wm.text, left + 6f * scale, top + 24f * scale, tp)
    }
  }

  private fun drawChapterProgressBar(c: Canvas, w: Float, h: Float, timelineMs: Long) {
    val sorted = project.chapters.sortedBy { it.startMs }
    val scale = h / 720f
    val barY = h - 18f * scale
    val barLeft = 24f * scale
    val barRight = w - 24f * scale
    val barW = (barRight - barLeft).coerceAtLeast(100f)
    val accent = project.chapterProgressBar.accentColorArgb.toInt()

    c.drawRoundRect(
      RectF(barLeft, barY - 4f * scale, barRight, barY + 4f * scale),
      4f * scale,
      4f * scale,
      Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(130, 255, 255, 255) },
    )
    val progressFrac = (timelineMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
    c.drawRoundRect(
      RectF(barLeft, barY - 4f * scale, barLeft + barW * progressFrac, barY + 4f * scale),
      4f * scale,
      4f * scale,
      Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent },
    )
    // Chapter notch ticks
    val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(9, 13, 22) }
    sorted.forEach { ch ->
      val f = (ch.startMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0.01f, 0.99f)
      val x = barLeft + barW * f
      c.drawRect(x - 2f * scale, barY - 6f * scale, x + 2f * scale, barY + 6f * scale, tickPaint)
    }

    if (project.chapterProgressBar.showTitlePill) {
      val activeCh = sorted.lastOrNull { timelineMs >= it.startMs } ?: sorted.first()
      val tp =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = accent
          textSize = 18f * scale
          typeface = getFont(EditorFontChoice.CAIRO)
          isFakeBoldText = true
        }
      c.drawText("📑 ${activeCh.title}", barLeft + 8f * scale, barY - 12f * scale, tp)
    }
  }

  private fun drawSubtitleCue(
    c: Canvas,
    w: Float,
    h: Float,
    cue: com.example.editor.EditorSubtitleCue,
    timelineMs: Long,
  ) {
    val style = project.subtitleStyle
    val scale = h / 720f
    val fontSize = style.fontSizeSp.coerceIn(16f, 54f) * scale
    val tf = getFont(style.font)

    if (!style.karaokeWordHighlight) {
      val tp =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = style.textColorArgb.toInt()
          textSize = fontSize
          typeface = tf
        }
      val boxW = (w * 0.84f).toInt().coerceAtLeast(100)
      val layout =
        StaticLayout.Builder
          .obtain(cue.text, 0, cue.text.length, tp, boxW)
          .setAlignment(Layout.Alignment.ALIGN_CENTER)
          .setIncludePad(false)
          .build()
      val bgTop = h * 0.82f - layout.height * 0.5f - 10f * scale
      val bgRect = RectF(w * 0.5f - boxW * 0.5f - 12f * scale, bgTop, w * 0.5f + boxW * 0.5f + 12f * scale, bgTop + layout.height + 20f * scale)
      c.drawRoundRect(bgRect, 12f * scale, 12f * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.bgBoxArgb.toInt() })
      c.save()
      c.translate(w * 0.5f - boxW * 0.5f, bgTop + 10f * scale)
      layout.draw(c)
      c.restore()
      return
    }

    // Karaoke Word-by-Word Highlight Row (rendered cleanly in Arabic RTL or LTR word order)
    val (litCount, words) = SubtitleEditorEngine.computeKaraokeProgress(cue, timelineMs)
    if (words.isEmpty()) return

    val paintNormal =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = style.textColorArgb.toInt()
        textSize = fontSize
        typeface = tf
        isFakeBoldText = true
      }
    val paintLit =
      Paint(paintNormal).apply {
        color = style.highlightColorArgb.toInt()
      }

    val spaceW = paintNormal.measureText(" ")
    val wordWidths = words.map { paintNormal.measureText(it) }
    val totalLineW = (wordWidths.sum() + spaceW * (words.size - 1).coerceAtLeast(0)).coerceAtMost(w * 0.9f)
    val baseY = h * 0.84f
    val padX = 18f * scale
    val bgRect = RectF(w * 0.5f - totalLineW * 0.5f - padX, baseY - fontSize - 8f * scale, w * 0.5f + totalLineW * 0.5f + padX, baseY + 14f * scale)
    c.drawRoundRect(bgRect, 14f * scale, 14f * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.bgBoxArgb.toInt() })

    val containsArabic = words.any { word -> word.any { ch -> ch in '\u0600'..'\u06FF' } }
    if (containsArabic) {
      // Draw RTL from right edge to left edge so Arabic phrases flow naturally while highlighting spoken word
      var cursorRight = w * 0.5f + totalLineW * 0.5f
      words.forEachIndexed { idx, word ->
        val ww = wordWidths[idx]
        val p = if (idx < litCount) paintLit else paintNormal
        p.textAlign = Paint.Align.RIGHT
        c.drawText(word, cursorRight, baseY, p)
        cursorRight -= (ww + spaceW)
      }
    } else {
      var cursorLeft = w * 0.5f - totalLineW * 0.5f
      words.forEachIndexed { idx, word ->
        val ww = wordWidths[idx]
        val p = if (idx < litCount) paintLit else paintNormal
        p.textAlign = Paint.Align.LEFT
        c.drawText(word, cursorLeft, baseY, p)
        cursorLeft += (ww + spaceW)
      }
    }
  }

  private fun cornerCoords(
    corner: OverlayCorner,
    w: Float,
    h: Float,
    boxW: Float,
    boxH: Float,
    margin: Float,
  ): Pair<Float, Float> {
    return when (corner) {
      OverlayCorner.TOP_LEFT -> margin to margin
      OverlayCorner.TOP_RIGHT -> (w - boxW - margin).coerceAtLeast(margin) to margin
      OverlayCorner.BOTTOM_LEFT -> margin to (h - boxH - margin * 2.2f).coerceAtLeast(margin)
      OverlayCorner.BOTTOM_RIGHT ->
        (w - boxW - margin).coerceAtLeast(margin) to (h - boxH - margin * 2.2f).coerceAtLeast(margin)
      OverlayCorner.CENTER -> ((w - boxW) * 0.5f) to ((h - boxH) * 0.5f)
    }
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

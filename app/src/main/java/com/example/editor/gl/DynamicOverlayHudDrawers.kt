package com.example.editor.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.editor.AnimatedGeometryMath
import com.example.editor.EditorFontChoice
import com.example.editor.EditorSubtitleCue
import com.example.editor.OverlayCorner
import com.example.editor.SubtitleEditorEngine
import com.example.editor.TimecodeStampStyle
import com.example.editor.TimelineProjectState
import java.util.Locale
import kotlin.math.min

internal object DynamicOverlayHudDrawers {

  fun drawQrOverlay(
    c: Canvas,
    w: Float,
    h: Float,
    project: TimelineProjectState,
    qrBmp: Bitmap,
    fontProvider: (EditorFontChoice) -> Typeface,
  ) {
    val cfg = project.qrOverlay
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
        typeface = fontProvider(EditorFontChoice.CAIRO)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
      }
    c.drawText(cfg.caption.take(24), cardRect.centerX(), cardRect.bottom - 10f * scale, capPaint)
  }

  fun drawTimecodeStamp(
    c: Canvas,
    w: Float,
    h: Float,
    project: TimelineProjectState,
    timelineMs: Long,
    fontProvider: (EditorFontChoice) -> Typeface,
  ) {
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
        typeface = fontProvider(EditorFontChoice.JETBRAINS_MONO)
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

  fun drawWatermark(
    c: Canvas,
    w: Float,
    h: Float,
    project: TimelineProjectState,
    timelineMs: Long,
    fontProvider: (EditorFontChoice) -> Typeface,
  ) {
    val wm = project.watermark
    val scale = h / 720f
    val tp =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = (wm.opacity.coerceIn(0.15f, 1f) * 255).toInt()
        textSize = 24f * scale
        typeface = fontProvider(EditorFontChoice.CAIRO)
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

  fun drawChapterProgressBar(
    c: Canvas,
    w: Float,
    h: Float,
    project: TimelineProjectState,
    timelineMs: Long,
    totalDurationMs: Long,
    fontProvider: (EditorFontChoice) -> Typeface,
  ) {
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
          typeface = fontProvider(EditorFontChoice.CAIRO)
          isFakeBoldText = true
        }
      c.drawText("📑 ${activeCh.title}", barLeft + 8f * scale, barY - 12f * scale, tp)
    }
  }

  fun drawSubtitleCue(
    c: Canvas,
    w: Float,
    h: Float,
    project: TimelineProjectState,
    cue: EditorSubtitleCue,
    timelineMs: Long,
    fontProvider: (EditorFontChoice) -> Typeface,
  ) {
    val style = project.subtitleStyle
    val scale = h / 720f
    val fontSize = style.fontSizeSp.coerceIn(16f, 54f) * scale
    val tf = fontProvider(style.font)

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
}

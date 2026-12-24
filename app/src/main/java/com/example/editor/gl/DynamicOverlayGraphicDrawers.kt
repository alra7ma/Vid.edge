package com.example.editor.gl

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.editor.AnimatedGeometryMath
import com.example.editor.EditorFontChoice
import com.example.editor.MotionTemplateLayer
import com.example.editor.MotionTemplateType
import com.example.editor.ObjectAttachMode
import com.example.editor.PathBrushStyle
import com.example.editor.PathDrawLayer
import com.example.editor.TextAnimationType
import com.example.editor.TextLayerConfig
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal object DynamicOverlayGraphicDrawers {

  fun drawTrackedObjectTag(
    c: Canvas,
    w: Float,
    h: Float,
    box: AnimatedGeometryMath.NormBox,
    mode: ObjectAttachMode,
    label: String,
    accent: Int,
    fontProvider: (EditorFontChoice) -> Typeface,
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
        typeface = fontProvider(EditorFontChoice.CAIRO)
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

  fun drawPathLayer(c: Canvas, w: Float, h: Float, layer: PathDrawLayer, timelineMs: Long) {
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

  fun drawStyledTextLayer(
    c: Canvas,
    w: Float,
    h: Float,
    layer: TextLayerConfig,
    timelineMs: Long,
    fontProvider: (EditorFontChoice) -> Typeface,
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
    val tf = fontProvider(layer.font)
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

  fun drawMotionTemplate(
    c: Canvas,
    w: Float,
    h: Float,
    tpl: MotionTemplateLayer,
    progress: Float,
    fontProvider: (EditorFontChoice) -> Typeface,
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
        typeface = fontProvider(EditorFontChoice.CAIRO)
        isFakeBoldText = true
      }
    val subPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 226, 232, 240)
        textSize = 22f * scale
        typeface = fontProvider(EditorFontChoice.IBM_PLEX)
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
}

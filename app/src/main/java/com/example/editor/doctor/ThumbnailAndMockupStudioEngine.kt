package com.example.editor.doctor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import com.example.network.QrCodeGenerator
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Renders 16:9 Studio Thumbnails (Arabic fonts, Palette API, Stickers, QR Code, ML Kit Smile Pick),
 * Auto Before/After Animated Split Comparison MP4, Split Screen Dual Video MP4, and Device Mockup MP4.
 */
object ThumbnailAndMockupStudioEngine {

  suspend fun renderThumbnail16x9(
    context: Context,
    baseBitmap: Bitmap,
    config: ThumbnailStudioConfig,
  ): Bitmap =
    withContext(Dispatchers.Default) {
      val w = if (config.export1080p) 1920 else 1280
      val h = if (config.export1080p) 1080 else 720
      val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(out)

      // 1. Background image with brightness & subtle contrast polish
      val bgPaint =
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
          val b = config.brightnessBoost.coerceIn(0.75f, 1.35f)
          colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(b, b, b, 1f) })
        }
      val scale = max(w.toFloat() / baseBitmap.width.coerceAtLeast(1), h.toFloat() / baseBitmap.height.coerceAtLeast(1))
      val dw = baseBitmap.width * scale
      val dh = baseBitmap.height * scale
      canvas.drawBitmap(baseBitmap, null, RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f), bgPaint)

      // 2. Cinema vignette & bottom dark gradient for sharp Arabic headline contrast
      if (config.vignetteStrength > 0.05f) {
        val vig =
          Paint().apply {
            shader =
              RadialGradient(
                w / 2f,
                h / 2f,
                w * 0.72f,
                intArrayOf(Color.TRANSPARENT, Color.argb((config.vignetteStrength * 205).roundToInt().coerceIn(0, 220), 6, 10, 18)),
                floatArrayOf(0.45f, 1f),
                Shader.TileMode.CLAMP,
              )
          }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vig)
      }
      val bottomFade =
        Paint().apply {
          shader = LinearGradient(0f, h * 0.42f, 0f, h.toFloat(), Color.TRANSPARENT, 0xDF070B14.toInt(), Shader.TileMode.CLAMP)
        }
      canvas.drawRect(0f, h * 0.42f, w.toFloat(), h.toFloat(), bottomFade)

      // 3. Outer Palette-colored studio border
      val borderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = config.primaryColorArgb
          style = Paint.Style.STROKE
          strokeWidth = w * 0.01f
        }
      canvas.drawRect(w * 0.005f, w * 0.005f, w * 0.995f, h * 0.995f, borderPaint)

      val typeface =
        runCatching {
          val fontRes =
            when (config.fontFamily) {
              ThumbnailFontFamily.CAIRO -> R.font.cairo
              ThumbnailFontFamily.IBM_ARABIC -> R.font.ibm_plex_sans_arabic
            }
          ResourcesCompat.getFont(context, fontRes)
        }.getOrNull() ?: Typeface.DEFAULT_BOLD

      // 4. Top-Right Badge Pill (Palette Accent)
      if (config.badgeText.isNotBlank()) {
        val badgeTp =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0A0F1D.toInt()
            textSize = h * 0.045f
            this.typeface = typeface
            isFakeBoldText = true
          }
        val tw = badgeTp.measureText(config.badgeText)
        val padH = w * 0.028f
        val left = w - tw - padH * 2f - w * 0.04f
        val top = h * 0.06f
        val right = w - w * 0.04f
        val bottom = top + h * 0.095f
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = config.primaryColorArgb }
        canvas.drawRoundRect(RectF(left, top, right, bottom), 24f, 24f, pillPaint)
        canvas.drawText(config.badgeText, left + padH, top + h * 0.064f, badgeTp)
      }

      // 5. Optional Sticker Emoji in Top-Left
      if (config.stickerEmoji.isNotBlank()) {
        val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = h * 0.14f }
        canvas.drawText(config.stickerEmoji, w * 0.05f, h * 0.20f, emojiPaint)
      }

      // 6. Optional ZXing QR Code Card
      if (config.qrContent.isNotBlank()) {
        val qrSize = (h * 0.23f).roundToInt()
        val qrBmp = QrCodeGenerator.generateQrBitmap(config.qrContent, qrSize)?.asAndroidBitmap()
        if (qrBmp != null) {
          val qLeft = w * 0.045f
          val qTop = h - qrSize - h * 0.06f
          val cardP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
          canvas.drawRoundRect(RectF(qLeft - 10f, qTop - 10f, qLeft + qrSize + 10f, qTop + qrSize + 10f), 18f, 18f, cardP)
          canvas.drawBitmap(qrBmp, qLeft, qTop, null)
          qrBmp.recycle()
        }
      }

      // 7. Bold Arabic Headline
      if (config.headline.isNotBlank()) {
        val hlPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = h * 0.095f
            this.typeface = typeface
            isFakeBoldText = true
            setShadowLayer(16f, 0f, 5f, Color.BLACK)
          }
        val maxTextW = if (config.qrContent.isNotBlank()) (w * 0.72f).toInt() else (w * 0.88f).toInt()
        val layout =
          StaticLayout.Builder.obtain(config.headline, 0, config.headline.length, hlPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(2)
            .build()
        val x = w - maxTextW - w * 0.05f
        val y = h - layout.height - h * 0.075f
        val accentStrip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = config.accentColorArgb }
        canvas.drawRoundRect(RectF(w - w * 0.032f, y, w - w * 0.020f, y + layout.height), 6f, 6f, accentStrip)
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
      }
      out
    }

  suspend fun saveThumbnailImage(
    context: Context,
    thumbnail: Bitmap,
    title: String,
    saveFolderUriString: String?,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val base = AutomationOutputStorage.sanitizeFileName(title, "thumbnail")
      val tmp = File(context.cacheDir, "${base}_thumb_${System.currentTimeMillis()}.jpg")
      try {
        tmp.outputStream().use { thumbnail.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        OcrAndFrameSheetEngine.persistImageOrDoc(context, tmp, "${base}_16x9.jpg", "image/jpeg", saveFolderUriString)
      } finally {
        tmp.delete()
      }
    }

  suspend fun exportBeforeAfterSplitVideo(
    context: Context,
    beforeUriString: String,
    afterUriString: String,
    style: SplitComparisonStyle,
    durationCapSec: Int = 10,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    VideoComparisonAndMockupExporter.exportBeforeAfterSplitVideo(
      context,
      beforeUriString,
      afterUriString,
      style,
      durationCapSec,
      saveFolderUriString,
      onProgress,
    )

  suspend fun exportSplitScreenVideo(
    context: Context,
    firstUriString: String,
    secondUriString: String,
    config: SplitScreenVideoConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    VideoComparisonAndMockupExporter.exportSplitScreenVideo(
      context,
      firstUriString,
      secondUriString,
      config,
      saveFolderUriString,
      onProgress,
    )

  suspend fun exportDeviceMockupVideo(
    context: Context,
    sourceUriString: String,
    config: DeviceMockupConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    VideoComparisonAndMockupExporter.exportDeviceMockupVideo(
      context,
      sourceUriString,
      config,
      saveFolderUriString,
      onProgress,
    )
}

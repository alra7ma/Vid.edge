package com.example.editor.doctor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import com.example.R
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.StereoPcmBuffer
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.ContentCreationRenderEngine
import com.example.editor.automation.PersistedAutomationOutput
import com.example.network.QrCodeGenerator
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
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
    withContext(Dispatchers.IO) {
      val probeA = AutomationOutputStorage.probeMediaUri(context, beforeUriString)
      val durMs = min(probeA.durationMs, durationCapSec.coerceIn(4, 25) * 1000L).coerceAtLeast(3000L)
      val w = 1280
      val h = 720
      val fps = 20
      val totalFrames = ((durMs / 1000.0) * fps).roundToInt().coerceIn(20, 450)

      val retA = MediaMetadataRetriever()
      val retB = MediaMetadataRetriever()
      val framesA = mutableListOf<Bitmap>()
      val framesB = mutableListOf<Bitmap>()
      val tempDir = File(context.cacheDir, "doctor_tmp").apply { mkdirs() }
      val vidOnly = File(tempDir, "ba_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "ba_out_${System.currentTimeMillis()}.mp4")

      try {
        retA.setDataSource(context, beforeUriString.toUri())
        retB.setDataSource(context, afterUriString.toUri())
        // Sample key timestamps cleanly (<= 45 decoded frames interpolated cleanly)
        val sampleCount = min(totalFrames, 45)
        for (i in 0 until sampleCount) {
          onProgress(((i * 35) / sampleCount).coerceIn(3, 35), "استخراج إطارات المقارنة (${i + 1}/$sampleCount)...")
          val tsUs = ((durMs * i) / max(1, sampleCount - 1)) * 1000L
          val fA = retA.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val fB = retB.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: run { fA.recycle(); continue }
          framesA += Bitmap.createScaledBitmap(fA, w, h, true).also { if (it !== fA) fA.recycle() }
          framesB += Bitmap.createScaledBitmap(fB, w, h, true).also { if (it !== fB) fB.recycle() }
        }
        if (framesA.isEmpty() || framesB.isEmpty()) return@withContext null

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5B95C.toInt(); strokeWidth = 6f }
        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC090D16.toInt() }
        val labelTp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 30f; isFakeBoldText = true; textAlign = Paint.Align.CENTER }

        val ok =
          ContentCreationRenderEngine.encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = fps,
            totalDurationMs = durMs,
            bitrateBps = 5_000_000,
            outFile = vidOnly,
            onProgress = { p -> onProgress(35 + (p * 55) / 100, "تصيير فيديو المقارنة ($p%)...") },
          ) { canvas, idx, _ ->
            val sIdx = ((idx.toFloat() / max(1, totalFrames - 1)) * (framesA.size - 1)).roundToInt().coerceIn(0, framesA.lastIndex)
            val aBmp = framesA[sIdx]
            val bBmp = framesB[min(sIdx, framesB.lastIndex)]
            val progress = idx.toFloat() / max(1, totalFrames - 1).toFloat()

            when (style) {
              SplitComparisonStyle.SIDE_BY_SIDE -> {
                canvas.drawBitmap(aBmp, android.graphics.Rect(0, 0, w, h), RectF(0f, 0f, w / 2f, h.toFloat()), null)
                canvas.drawBitmap(bBmp, android.graphics.Rect(0, 0, w, h), RectF(w / 2f, 0f, w.toFloat(), h.toFloat()), null)
                canvas.drawLine(w / 2f, 0f, w / 2f, h.toFloat(), dividerPaint)
              }
              SplitComparisonStyle.SPLIT_CENTER, SplitComparisonStyle.SWEEP_SLIDER -> {
                val splitX =
                  if (style == SplitComparisonStyle.SPLIT_CENTER) w / 2f
                  else {
                    val osc = 0.5f - 0.38f * cos(progress * 2f * PI.toFloat())
                    w * osc
                  }
                canvas.drawBitmap(bBmp, 0f, 0f, null)
                canvas.save()
                canvas.clipRect(0f, 0f, splitX, h.toFloat())
                canvas.drawBitmap(aBmp, 0f, 0f, null)
                canvas.restore()
                canvas.drawLine(splitX, 0f, splitX, h.toFloat(), dividerPaint)
                canvas.drawCircle(splitX, h / 2f, 22f, dividerPaint)
              }
            }
            canvas.drawRoundRect(RectF(28f, 24f, 150f, 74f), 16f, 16f, badgeBg)
            canvas.drawText("قبل", 89f, 59f, labelTp)
            canvas.drawRoundRect(RectF(w - 150f, 24f, w - 28f, 74f), 16f, 16f, badgeBg)
            canvas.drawText("بعد", w - 89f, 59f, labelTp)
          }

        if (!ok) return@withContext null
        val audioPcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, beforeUriString.toUri(), 44100, maxSeconds = durationCapSec)
        val hasAudio =
          if (audioPcm != null) {
            val tmpAac = File(tempDir, "ba_a_${System.currentTimeMillis()}.m4a")
            val enc = AndroidAudioCodecBridge.encodePcmToAacM4a(audioPcm, 128, tmpAac)
            val muxed = enc && ContentCreationRenderEngine.muxVideoAndAudioFiles(vidOnly, tmpAac, outFile)
            tmpAac.delete()
            muxed
          } else false
        val srcOut = if (hasAudio) outFile else vidOnly
        onProgress(100, "تم تصدير فيديو المقارنة بنجاح")
        AutomationOutputStorage.persistVideoOutput(context, srcOut, "before_after_${System.currentTimeMillis()}.mp4", "video/mp4", saveFolderUriString)
      } finally {
        framesA.forEach { it.recycle() }
        framesB.forEach { it.recycle() }
        vidOnly.delete()
        outFile.delete()
        runCatching { retA.release() }
        runCatching { retB.release() }
      }
    }

  suspend fun exportSplitScreenVideo(
    context: Context,
    firstUriString: String,
    secondUriString: String,
    config: SplitScreenVideoConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probeA = AutomationOutputStorage.probeMediaUri(context, firstUriString)
      val durMs = min(probeA.durationMs, config.durationCapSec.coerceIn(4, 30) * 1000L).coerceAtLeast(3000L)
      val (w, h) = AutomationOutputStorage.resolveDimensions(config.layout.aspectRatio, 1080)
      val fps = 20
      val totalFrames = ((durMs / 1000.0) * fps).roundToInt().coerceIn(20, 600)
      val sampleCount = min(totalFrames, 55)

      val retA = MediaMetadataRetriever()
      val retB = MediaMetadataRetriever()
      val framesA = mutableListOf<Bitmap>()
      val framesB = mutableListOf<Bitmap>()
      val tempDir = File(context.cacheDir, "doctor_tmp").apply { mkdirs() }
      val vidOnly = File(tempDir, "split_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "split_out_${System.currentTimeMillis()}.mp4")

      try {
        retA.setDataSource(context, firstUriString.toUri())
        retB.setDataSource(context, secondUriString.toUri())
        for (i in 0 until sampleCount) {
          onProgress(((i * 35) / sampleCount).coerceIn(3, 35), "تحضير الشاشة المقسمة (${i + 1}/$sampleCount)...")
          val tsUs = ((durMs * i) / max(1, sampleCount - 1)) * 1000L
          val fA = retA.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val fB = retB.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: run { fA.recycle(); continue }
          framesA += Bitmap.createScaledBitmap(fA, w / 2 + 120, h / 2 + 120, true).also { if (it !== fA) fA.recycle() }
          framesB += Bitmap.createScaledBitmap(fB, w / 2 + 120, h / 2 + 120, true).also { if (it !== fB) fB.recycle() }
        }
        if (framesA.isEmpty() || framesB.isEmpty()) return@withContext null

        val gap = config.gapPx.toFloat()
        val rectA: RectF
        val rectB: RectF
        if (config.layout == SplitScreenLayoutMode.LEFT_RIGHT) {
          val cw = (w - 3f * gap) / 2f
          rectA = RectF(gap, gap, gap + cw, h - gap)
          rectB = RectF(gap * 2f + cw, gap, w - gap, h - gap)
        } else {
          val ch = (h - 3f * gap) / 2f
          rectA = RectF(gap, gap, w - gap, gap + ch)
          rectB = RectF(gap, gap * 2f + ch, w - gap, h - gap)
        }

        val bgPaint = Paint().apply { color = 0xFF090D16.toInt() }
        val ok =
          ContentCreationRenderEngine.encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = fps,
            totalDurationMs = durMs,
            bitrateBps = 5_500_000,
            outFile = vidOnly,
            onProgress = { p -> onProgress(35 + (p * 50) / 100, "تصدير الشاشة المقسمة ($p%)...") },
          ) { canvas, idx, _ ->
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            val sIdx = ((idx.toFloat() / max(1, totalFrames - 1)) * (framesA.size - 1)).roundToInt().coerceIn(0, framesA.lastIndex)
            drawCropInRect(canvas, framesA[sIdx], rectA)
            drawCropInRect(canvas, framesB[min(sIdx, framesB.lastIndex)], rectB)
          }
        if (!ok) return@withContext null

        onProgress(88, "دمج المسار الصوتي...")
        val pcmA =
          if (config.audioMode != SplitAudioSourceMode.SECOND_ONLY)
            AndroidAudioCodecBridge.decodeUriToStereoPcm(context, firstUriString.toUri(), 44100, maxSeconds = config.durationCapSec)
          else null
        val pcmB =
          if (config.audioMode != SplitAudioSourceMode.FIRST_ONLY)
            AndroidAudioCodecBridge.decodeUriToStereoPcm(context, secondUriString.toUri(), 44100, maxSeconds = config.durationCapSec)
          else null
        val finalPcm =
          when {
            pcmA != null && pcmB != null && config.audioMode == SplitAudioSourceMode.MIX_BOTH ->
              AudioDspEngine.mixWithAutoDucking(pcmA, pcmB, duckAmount = 0.45f)
            pcmA != null -> pcmA
            else -> pcmB
          }

        val muxed =
          if (finalPcm != null) {
            val tmpAac = File(tempDir, "split_a_${System.currentTimeMillis()}.m4a")
            val enc = AndroidAudioCodecBridge.encodePcmToAacM4a(finalPcm, 128, tmpAac)
            val m = enc && ContentCreationRenderEngine.muxVideoAndAudioFiles(vidOnly, tmpAac, outFile)
            tmpAac.delete()
            m
          } else false

        onProgress(100, "تم إنتاج فيديو الشاشة المقسمة")
        AutomationOutputStorage.persistVideoOutput(context, if (muxed) outFile else vidOnly, "split_screen_${System.currentTimeMillis()}.mp4", "video/mp4", saveFolderUriString)
      } finally {
        framesA.forEach { it.recycle() }
        framesB.forEach { it.recycle() }
        vidOnly.delete()
        outFile.delete()
        runCatching { retA.release() }
        runCatching { retB.release() }
      }
    }

  suspend fun exportDeviceMockupVideo(
    context: Context,
    sourceUriString: String,
    config: DeviceMockupConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val durMs = min(probe.durationMs, config.durationCapSec.coerceIn(4, 30) * 1000L).coerceAtLeast(3000L)
      val (w, h) = AutomationOutputStorage.resolveDimensions(config.aspectRatio, 1080)
      val fps = 20
      val totalFrames = ((durMs / 1000.0) * fps).roundToInt().coerceIn(20, 600)
      val sampleCount = min(totalFrames, 55)

      val ret = MediaMetadataRetriever()
      val frames = mutableListOf<Bitmap>()
      val tempDir = File(context.cacheDir, "doctor_tmp").apply { mkdirs() }
      val vidOnly = File(tempDir, "mock_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "mock_out_${System.currentTimeMillis()}.mp4")

      try {
        ret.setDataSource(context, sourceUriString.toUri())
        for (i in 0 until sampleCount) {
          onProgress(((i * 35) / sampleCount).coerceIn(3, 35), "تجهيز إطارات إطار الهاتف (${i + 1}/$sampleCount)...")
          val tsUs = ((durMs * i) / max(1, sampleCount - 1)) * 1000L
          val raw = ret.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          frames += Bitmap.createScaledBitmap(raw, 720, (720 * raw.height / raw.width.coerceAtLeast(1)).coerceIn(400, 1280), true)
            .also { if (it !== raw) raw.recycle() }
        }
        if (frames.isEmpty()) return@withContext null

        val phoneH = h * 0.72f
        val phoneW = (phoneH * 0.48f).coerceAtMost(w * 0.78f)
        val pLeft = (w - phoneW) / 2f
        val pTop = h * 0.16f
        val phoneOuter = RectF(pLeft, pTop, pLeft + phoneW, pTop + phoneH)
        val bezelThick = phoneW * 0.042f
        val screenRect = RectF(pLeft + bezelThick, pTop + bezelThick, pLeft + phoneW - bezelThick, pTop + phoneH - bezelThick)
        val screenPath = Path().apply { addRoundRect(screenRect, 48f, 48f, Path.Direction.CW) }

        val bgPaint =
          Paint().apply {
            shader =
              LinearGradient(
                0f,
                0f,
                w.toFloat(),
                h.toFloat(),
                config.backdropColorArgb.toInt(),
                0xFF192236.toInt(),
                Shader.TileMode.CLAMP,
              )
          }
        val frameFill =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = config.bezelStyle.frameColorArgb.toInt()
            setShadowLayer(34f, 0f, 18f, 0xBB000000.toInt())
          }
        val frameRim =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = config.bezelStyle.accentArgb.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f
          }
        val islandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val titlePaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.045f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
          }

        val ok =
          ContentCreationRenderEngine.encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = fps,
            totalDurationMs = durMs,
            bitrateBps = 6_000_000,
            outFile = vidOnly,
            onProgress = { p -> onProgress(35 + (p * 52) / 100, "تغليف الفيديو بإطار الهاتف الأنيق ($p%)...") },
          ) { canvas, idx, _ ->
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            if (config.titleOverlay.isNotBlank()) {
              canvas.drawText(config.titleOverlay, w / 2f, pTop * 0.62f, titlePaint)
            }
            canvas.drawRoundRect(phoneOuter, 60f, 60f, frameFill)
            canvas.drawRoundRect(phoneOuter, 60f, 60f, frameRim)

            val sIdx = ((idx.toFloat() / max(1, totalFrames - 1)) * (frames.size - 1)).roundToInt().coerceIn(0, frames.lastIndex)
            canvas.save()
            canvas.clipPath(screenPath)
            drawCropInRect(canvas, frames[sIdx], screenRect)
            canvas.restore()

            if (config.showDynamicIsland) {
              val iw = phoneW * 0.28f
              val ih = bezelThick * 1.15f
              val ix = w / 2f - iw / 2f
              val iy = screenRect.top + 14f
              canvas.drawRoundRect(RectF(ix, iy, ix + iw, iy + ih), ih / 2f, ih / 2f, islandPaint)
            }
          }
        if (!ok) return@withContext null

        val pcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, sourceUriString.toUri(), 44100, maxSeconds = config.durationCapSec)
        val muxed =
          if (pcm != null) {
            val tmpAac = File(tempDir, "mock_a_${System.currentTimeMillis()}.m4a")
            val enc = AndroidAudioCodecBridge.encodePcmToAacM4a(pcm, 128, tmpAac)
            val m = enc && ContentCreationRenderEngine.muxVideoAndAudioFiles(vidOnly, tmpAac, outFile)
            tmpAac.delete()
            m
          } else false
        onProgress(100, "تم تصدير إطار الهاتف الأنيق")
        AutomationOutputStorage.persistVideoOutput(context, if (muxed) outFile else vidOnly, "device_mockup_${System.currentTimeMillis()}.mp4", "video/mp4", saveFolderUriString)
      } finally {
        frames.forEach { it.recycle() }
        vidOnly.delete()
        outFile.delete()
        runCatching { ret.release() }
      }
    }

  private fun drawCropInRect(canvas: Canvas, bmp: Bitmap, dst: RectF) {
    val scale = max(dst.width() / bmp.width.coerceAtLeast(1), dst.height() / bmp.height.coerceAtLeast(1))
    val dw = bmp.width * scale
    val dh = bmp.height * scale
    val l = dst.centerX() - dw / 2f
    val t = dst.centerY() - dh / 2f
    canvas.save()
    canvas.clipRect(dst)
    canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), Paint(Paint.FILTER_BITMAP_FLAG))
    canvas.restore()
  }
}

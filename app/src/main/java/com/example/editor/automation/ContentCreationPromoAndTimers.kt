package com.example.editor.automation

import android.content.Context
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.net.toUri
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.audio.StereoPcmBuffer
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Text-to-Video Reels, Fast Promo Maker, and Progress/Countdown video generators backing
 * [ContentCreationRenderEngine].
 */
internal object ContentCreationPromoAndTimers {

  suspend fun renderTextToVideoReels(
    context: Context,
    config: TextToVideoConfig,
    ttsBridge: AndroidTtsSynthesisBridge,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val initialSlides =
        AutomationMathAndAnalysisEngine.segmentArticleIntoSlides(
          rawScript = config.scriptText,
          speechRate = config.ttsSpeechRate,
        )
      if (initialSlides.isEmpty()) return@withContext null

      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val ttsFiles = mutableListOf<File>()
      val syncedSlides = mutableListOf<TextSlideItem>()
      var combinedPcm: StereoPcmBuffer? = null

      try {
        if (config.enableTtsNarration) {
          onProgress(8, "توليد التعليق الصوتي TTS ومزامنة الشرائح...")
          val mergedParts = mutableListOf<StereoPcmBuffer>()
          for ((idx, slide) in initialSlides.withIndex()) {
            val wavFile = File(tempDir, "tts_slide_${idx}_${System.currentTimeMillis()}.wav")
            val okTts =
              ttsBridge.synthesizeTextToWav(
                text = slide.text,
                languageTag = config.ttsLanguageTag,
                speechRate = config.ttsSpeechRate,
                pitch = 1.0f,
                outFile = wavFile,
              )
            if (okTts && wavFile.exists()) {
              ttsFiles += wavFile
              val pcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, wavFile.toUri(), targetSampleRate = 44100, maxSeconds = 40)
              if (pcm != null && pcm.frameCount > 0) {
                val padded = ContentCreationCanvasSupport.padPcmTail(pcm, padMs = 350L)
                mergedParts += padded
                syncedSlides += slide.copy(durationMs = padded.durationMs.coerceAtLeast(1200L), synthesizedWavPath = wavFile.absolutePath)
              } else {
                syncedSlides += slide
              }
            } else {
              syncedSlides += slide
            }
            onProgress(8 + ((idx + 1) * 28) / initialSlides.size, "توليد الصوت للشريحة ${idx + 1}/${initialSlides.size}...")
          }
          if (mergedParts.isNotEmpty()) {
            combinedPcm = ContentCreationCanvasSupport.concatStereoPcm(mergedParts)
          }
        } else {
          syncedSlides += initialSlides
        }

        val (w, h) = AutomationOutputStorage.resolveDimensions(config.aspectRatio, 1080)
        val totalDurationMs = syncedSlides.sumOf { it.durationMs }.coerceAtLeast(2000L)
        val bounds = mutableListOf<LongRange>()
        var cursor = 0L
        for (s in syncedSlides) {
          bounds += cursor until (cursor + s.durationMs)
          cursor += s.durationMs
        }

        val bgPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader =
              LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                config.theme.bgStartArgb.toInt(),
                config.theme.bgEndArgb.toInt(),
                Shader.TileMode.CLAMP,
              )
          }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = config.theme.accentArgb.toInt() }
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        val mainTextPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = config.theme.textArgb.toInt()
            textSize = w * 0.062f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(10f, 0f, 4f, Color.BLACK)
          }
        val headerPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = config.theme.accentArgb.toInt()
            textSize = w * 0.036f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
          }

        val videoOnly = File(tempDir, "t2v_v_${System.currentTimeMillis()}.mp4")
        val outFile = File(tempDir, "t2v_out_${System.currentTimeMillis()}.mp4")

        val ok =
          ContentCreationCanvasSupport.encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = 30,
            totalDurationMs = totalDurationMs,
            bitrateBps = 5_500_000,
            outFile = videoOnly,
            onProgress = { p -> onProgress(36 + (p * 52) / 100, "تصيير فيديو المقال (${p}%)...") },
          ) { canvas, _, timeMs ->
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            val sIdx = bounds.indexOfFirst { timeMs in it }.let { if (it < 0) syncedSlides.lastIndex else it }
            val slide = syncedSlides[sIdx]
            val range = bounds[sIdx]
            val localFrac = ((timeMs - range.first).toFloat() / (range.last - range.first + 1L).coerceAtLeast(300L)).coerceIn(0f, 1f)

            val scaleIn = 0.94f + 0.06f * min(1f, localFrac * 4f)
            val cardRect = RectF(w * 0.08f, h * 0.24f, w * 0.92f, h * 0.76f)

            canvas.save()
            canvas.scale(scaleIn, scaleIn, w / 2f, h / 2f)
            canvas.drawRoundRect(cardRect, 36f, 36f, cardPaint)
            canvas.drawText("${sIdx + 1} / ${syncedSlides.size}", w / 2f, cardRect.top + h * 0.07f, headerPaint)

            val layout =
              StaticLayout.Builder.obtain(slide.text, 0, slide.text.length, mainTextPaint, (cardRect.width() * 0.86f).toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(10f, 1.18f)
                .build()
            canvas.save()
            val textY = cardRect.centerY() - layout.height / 2f + 24f
            canvas.translate(cardRect.left + cardRect.width() * 0.07f, textY)
            layout.draw(canvas)
            canvas.restore()
            canvas.restore()

            if (config.showProgressBar) {
              val totalFrac = (timeMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
              canvas.drawRect(0f, h - 14f, w * totalFrac, h.toFloat(), accentPaint)
            }
          }

        if (!ok) return@withContext null
        val muxed = ContentCreationCanvasSupport.attachPcmAudioIfPresent(context, videoOnly, combinedPcm, totalDurationMs, outFile)
        val fileName = "${AutomationOutputStorage.sanitizeFileName(config.title, "reels_article")}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, if (muxed) outFile else videoOnly, fileName, "video/mp4", saveFolderUriString)
        videoOnly.delete()
        outFile.delete()
        onProgress(100, "تم إنتاج فيديو الريلز النصي بنجاح")
        persisted
      } finally {
        ttsFiles.forEach { it.delete() }
      }
    }

  suspend fun renderFastPromoMp4(
    context: Context,
    config: PromoConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val (w, h) = AutomationOutputStorage.resolveDimensions(config.aspectRatio, 1080)
      val totalDurMs = config.durationSec.coerceIn(6, 30) * 1000L
      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val videoOnly = File(tempDir, "promo_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "promo_out_${System.currentTimeMillis()}.mp4")

      val accent = config.style.accentArgb.toInt()
      val bgPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF0A0D18.toInt(), 0xFF1A142D.toInt(), Shader.TileMode.CLAMP)
        }
      val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
      val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
      val titlePaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.WHITE
          textSize = w * 0.068f
          typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
      val bulletPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = 0xFFE2E8F0.toInt()
          textSize = w * 0.044f
          typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
      val badgeTextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.BLACK
          textSize = w * 0.040f
          typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
          textAlign = Paint.Align.CENTER
        }

      val audioPcm =
        if (config.audioUriString.isNotBlank()) {
          AndroidAudioCodecBridge.decodeUriToStereoPcm(context, config.audioUriString.toUri(), 44100, maxSeconds = 40)
        } else null

      try {
        val ok =
          ContentCreationCanvasSupport.encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = 30,
            totalDurationMs = totalDurMs,
            bitrateBps = 6_000_000,
            outFile = videoOnly,
            onProgress = { p -> onProgress(10 + (p * 78) / 100, "تصيير العرض التشويقي (${p}%)...") },
          ) { canvas, _, timeMs ->
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            val frac = (timeMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f)

            when {
              frac < 0.30f -> {
                val p = (frac / 0.30f).coerceIn(0f, 1f)
                val pulse = 1f + 0.05f * sin(p * PI * 2.0).toFloat()
                canvas.save()
                canvas.scale(pulse, pulse, w / 2f, h * 0.42f)
                val badgeRect = RectF(w * 0.22f, h * 0.26f, w * 0.78f, h * 0.33f)
                canvas.drawRoundRect(badgeRect, 30f, 30f, badgePaint)
                canvas.drawText(config.badgeText.take(24), w / 2f, badgeRect.centerY() + 14f, badgeTextPaint)
                ContentCreationCanvasSupport.drawMultilineCenteredText(canvas, config.headline, titlePaint, w * 0.84f, w * 0.08f, h * 0.42f)
                canvas.restore()
              }
              frac < 0.75f -> {
                val p = ((frac - 0.30f) / 0.45f).coerceIn(0f, 1f)
                val features = listOf(config.feature1, config.feature2, config.feature3).filter { it.isNotBlank() }
                features.forEachIndexed { idx, txt ->
                  val showP = ((p - idx * 0.18f) / 0.22f).coerceIn(0f, 1f)
                  if (showP > 0f) {
                    val yTop = h * (0.28f + idx * 0.16f)
                    val rect = RectF(w * 0.08f, yTop, w * 0.92f, yTop + h * 0.12f)
                    cardPaint.alpha = (showP * 70f).roundToInt()
                    canvas.drawRoundRect(rect, 24f, 24f, cardPaint)
                    ContentCreationCanvasSupport.drawMultilineCenteredText(canvas, "✓ $txt", bulletPaint, rect.width() * 0.88f, rect.left + rect.width() * 0.06f, rect.top + rect.height() * 0.30f)
                  }
                }
              }
              else -> {
                val ctaRect = RectF(w * 0.10f, h * 0.40f, w * 0.90f, h * 0.54f)
                canvas.drawRoundRect(ctaRect, 36f, 36f, badgePaint)
                ContentCreationCanvasSupport.drawMultilineCenteredText(canvas, config.ctaText, badgeTextPaint.apply { textAlign = Paint.Align.LEFT }, ctaRect.width() * 0.86f, ctaRect.left + ctaRect.width() * 0.07f, ctaRect.centerY() - 24f)
                badgeTextPaint.textAlign = Paint.Align.CENTER
              }
            }
            canvas.drawRect(0f, h - 12f, w * frac, h.toFloat(), badgePaint)
          }
        if (!ok) return@withContext null
        val muxed = ContentCreationCanvasSupport.attachPcmAudioIfPresent(context, videoOnly, audioPcm, totalDurMs, outFile)
        val fileName = "promo_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, if (muxed) outFile else videoOnly, fileName, "video/mp4", saveFolderUriString)
        onProgress(100, "تم إنتاج الملخص التشويقي بنجاح")
        persisted
      } finally {
        videoOnly.delete()
        outFile.delete()
      }
    }

  suspend fun renderProgressOrCountdownMp4(
    context: Context,
    config: OverlayGeneratorConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val (w, h) = AutomationOutputStorage.resolveDimensions(config.aspectRatio, 720)
      val durSec = config.durationSec.coerceIn(3, 180)
      val totalDurMs = durSec * 1000L
      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val outFile = File(tempDir, "timer_gen_${System.currentTimeMillis()}.mp4")

      val bgPaint = Paint().apply { color = config.bgColorArgb.toInt() }
      val accent = config.accentColorArgb.toInt()
      val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
      val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
      val ringPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = accent
          style = Paint.Style.STROKE
          strokeWidth = w * 0.026f
          strokeCap = Paint.Cap.ROUND
        }
      val ringTrackPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = 0x33FFFFFF
          style = Paint.Style.STROKE
          strokeWidth = w * 0.026f
        }
      val numPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.WHITE
          textSize = w * 0.16f
          typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
          textAlign = Paint.Align.CENTER
        }
      val labelPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = 0xFFCBD5E1.toInt()
          textSize = w * 0.045f
          typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
          textAlign = Paint.Align.CENTER
        }

      try {
        val ok =
          ContentCreationCanvasSupport.encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = 30,
            totalDurationMs = totalDurMs,
            bitrateBps = 3_500_000,
            outFile = outFile,
            onProgress = { p -> onProgress(10 + (p * 85) / 100, "توليد شريط التقدم / العداد (${p}%)...") },
          ) { canvas, _, timeMs ->
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            val frac = (timeMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f)
            val remainSec = ((totalDurMs - timeMs + 999L) / 1000L).coerceAtLeast(0L)

            when (config.style) {
              GeneratorWidgetStyle.TOP_PROGRESS_BAR -> {
                val barRect = RectF(w * 0.06f, h * 0.45f, w * 0.94f, h * 0.485f)
                canvas.drawRoundRect(barRect, 20f, 20f, trackPaint)
                val fill = RectF(barRect.left, barRect.top, barRect.left + barRect.width() * frac, barRect.bottom)
                canvas.drawRoundRect(fill, 20f, 20f, barPaint)
                canvas.drawText(config.labelText, w / 2f, h * 0.40f, labelPaint)
                canvas.drawText("${(frac * 100).roundToInt()}%", w / 2f, h * 0.56f, labelPaint)
              }
              GeneratorWidgetStyle.SEGMENTED_REELS_BAR -> {
                val segments = 5
                val totalW = w * 0.88f
                val gap = 12f
                val segW = (totalW - gap * (segments - 1)) / segments
                val startX = w * 0.06f
                val progressSeg = frac * segments
                for (s in 0 until segments) {
                  val x0 = startX + s * (segW + gap)
                  val r = RectF(x0, h * 0.46f, x0 + segW, h * 0.485f)
                  canvas.drawRoundRect(r, 10f, 10f, trackPaint)
                  val fillRatio = (progressSeg - s).coerceIn(0f, 1f)
                  if (fillRatio > 0f) {
                    canvas.drawRoundRect(RectF(r.left, r.top, r.left + segW * fillRatio, r.bottom), 10f, 10f, barPaint)
                  }
                }
                canvas.drawText(config.labelText, w / 2f, h * 0.40f, labelPaint)
              }
              GeneratorWidgetStyle.CIRCULAR_RING_TIMER -> {
                val r = min(w, h) * 0.24f
                val oval = RectF(w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r)
                canvas.drawOval(oval, ringTrackPaint)
                canvas.drawArc(oval, -90f, 360f * (1f - frac), false, ringPaint)
                val textStr =
                  if (remainSec >= 60) String.format(Locale.ENGLISH, "%d:%02d", remainSec / 60, remainSec % 60)
                  else remainSec.toString()
                canvas.drawText(textStr, w / 2f, h / 2f + numPaint.textSize * 0.34f, numPaint)
                canvas.drawText(config.labelText, w / 2f, h / 2f + r + h * 0.08f, labelPaint)
              }
              GeneratorWidgetStyle.BIG_COUNTDOWN -> {
                canvas.drawText(config.labelText, w / 2f, h * 0.32f, labelPaint)
                canvas.drawText(remainSec.toString(), w / 2f, h * 0.56f, numPaint.apply { textSize = w * 0.28f })
                numPaint.textSize = w * 0.16f
              }
            }
          }
        if (!ok) return@withContext null
        val fileName = "generator_${config.style.name.lowercase(Locale.ENGLISH)}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)
        onProgress(100, "تم توليد المقطع بنجاح")
        persisted
      } finally {
        outFile.delete()
      }
    }
}

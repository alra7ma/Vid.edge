package com.example.editor.automation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.net.toUri
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.audio.AudioCreativeGenerators
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.StereoPcmBuffer
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Hardware-accelerated Canvas -> MediaCodec (Surface) -> MediaMuxer engine for Phase (8/14):
 * - Photo Slideshow Maker with transitions, Reels templates & Beat Sync cuts
 * - Animated Photo Collage Video Grid (2/3/4/6 cells)
 * - Time-Lapse & Stop-Motion Frame Compiler
 * - Text-to-Video Reels Generator with synchronized Android TTS voiceover
 * - Fast Promo Maker
 * - Progress Bars & Countdown Timer Video Generators
 */
object ContentCreationRenderEngine {

  // ---------------------------------------------------------------------------
  // 1. PHOTO SLIDESHOW MAKER (WITH BEAT SYNC & TRANSITIONS)
  // ---------------------------------------------------------------------------

  suspend fun renderSlideshowToMp4(
    context: Context,
    slides: List<SlideshowSlideItem>,
    config: SlideshowConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      if (slides.isEmpty()) return@withContext null
      onProgress(4, "فحص الصور وتحليل إيقاع الصوت...")

      val (w, h) = AutomationOutputStorage.resolveDimensions(config.template.aspectRatio, config.targetHeightPx.coerceIn(720, 1080))
      val bitmaps =
        slides.mapNotNull { slide ->
          AutomationOutputStorage.decodeSampledBitmap(context, slide.imageUriString.toUri(), maxOf(w, h))
            ?.let { bmp -> slide to bmp }
        }
      if (bitmaps.isEmpty()) return@withContext null

      // Optional audio decoding + Beat Sync Timing calculation
      var audioPcm: StereoPcmBuffer? = null
      var effectiveDurations = bitmaps.map { it.first.durationMs.coerceIn(800L, 12000L) }
      if (config.audioUriString.isNotBlank()) {
        audioPcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, config.audioUriString.toUri(), targetSampleRate = 44100, maxSeconds = 180)
        if (audioPcm != null && config.beatSyncEnabled) {
          val analysis = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(audioPcm)
          effectiveDurations =
            AutomationMathAndAnalysisEngine.computeBeatSyncedSlideDurations(
              slideCount = bitmaps.size,
              beatsMs = analysis.beatTimestampsMs,
              fallbackSlideMs = config.template.defaultSlideMs,
            )
        }
      }

      val totalDurationMs = effectiveDurations.sum().coerceAtLeast(1500L)
      val slideBounds = mutableListOf<LongRange>()
      var cursor = 0L
      for (dur in effectiveDurations) {
        slideBounds += cursor until (cursor + dur)
        cursor += dur
      }

      val fps = config.fps.coerceIn(24, 60)
      val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = config.template.bgColorArgb.toInt() }
      val captionPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.WHITE
          textSize = w * 0.044f
          typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
          setShadowLayer(8f, 0f, 3f, Color.BLACK)
        }
      val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = config.template.accentColorArgb.toInt() }
      val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
      val fadeBlackPaint = Paint()

      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val videoOnly = File(tempDir, "slide_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "slide_out_${System.currentTimeMillis()}.mp4")

      try {
        val encodedOk =
          encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = fps,
            totalDurationMs = totalDurationMs,
            bitrateBps = if (maxOf(w, h) >= 1080) 7_500_000 else 4_500_000,
            outFile = videoOnly,
            onProgress = { p -> onProgress(12 + (p * 72) / 100, "تصيير عرض الصور (${p}%)...") },
          ) { canvas, _, timeMs ->
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            val currentIdx = slideBounds.indexOfFirst { timeMs in it }.let { if (it < 0) bitmaps.lastIndex else it }
            val range = slideBounds[currentIdx]
            val localMs = (timeMs - range.first).coerceAtLeast(0L)
            val slideDur = (range.last - range.first + 1L).coerceAtLeast(500L)
            val slideFrac = (localMs.toFloat() / slideDur.toFloat()).coerceIn(0f, 1f)

            val transMs = config.transitionDurationMs.coerceIn(150L, slideDur / 2L)
            val transFrac = if (currentIdx > 0 && localMs < transMs) (localMs.toFloat() / transMs.toFloat()).coerceIn(0f, 1f) else 1f

            if (currentIdx > 0 && transFrac < 1f && config.transition != SlideshowTransition.NONE) {
              val prevBmp = bitmaps[currentIdx - 1].second
              val curBmp = bitmaps[currentIdx].second
              when (config.transition) {
                SlideshowTransition.CROSSFADE -> {
                  bmpPaint.alpha = 255
                  drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                  bmpPaint.alpha = (transFrac * 255f).roundToInt()
                  drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                  bmpPaint.alpha = 255
                }
                SlideshowTransition.SLIDE_LEFT -> {
                  canvas.save()
                  canvas.translate(-w * transFrac, 0f)
                  drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                  canvas.restore()
                  canvas.save()
                  canvas.translate(w * (1f - transFrac), 0f)
                  drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                  canvas.restore()
                }
                SlideshowTransition.ZOOM_IN -> {
                  bmpPaint.alpha = ((1f - transFrac) * 255f).roundToInt()
                  drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f + transFrac * 0.2f, true, bmpPaint)
                  bmpPaint.alpha = (transFrac * 255f).roundToInt()
                  drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, true, bmpPaint)
                  bmpPaint.alpha = 255
                }
                SlideshowTransition.FADE_BLACK -> {
                  if (transFrac < 0.5f) {
                    drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                    fadeBlackPaint.color = Color.BLACK
                    fadeBlackPaint.alpha = ((transFrac * 2f) * 255f).roundToInt().coerceIn(0, 255)
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fadeBlackPaint)
                  } else {
                    drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                    fadeBlackPaint.color = Color.BLACK
                    fadeBlackPaint.alpha = (((1f - transFrac) * 2f) * 255f).roundToInt().coerceIn(0, 255)
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fadeBlackPaint)
                  }
                }
                SlideshowTransition.WIPE_RADIAL -> {
                  drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                  val maxR = kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat() * 0.6f
                  val clip = Path().apply { addCircle(w / 2f, h / 2f, maxR * transFrac, Path.Direction.CW) }
                  canvas.save()
                  canvas.clipPath(clip)
                  drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                  canvas.restore()
                }
                SlideshowTransition.NONE -> {
                  drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                }
              }
            } else {
              drawKenBurnsBitmap(canvas, bitmaps[currentIdx].second, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
            }

            // Optional Arabic Slide Caption + Progress Strip
            val caption = bitmaps[currentIdx].first.caption.trim()
            if (caption.isNotEmpty()) {
              drawMultilineCenteredCard(canvas, caption, captionPaint, w, (h * 0.84f))
            }
            val overallFrac = (timeMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            canvas.drawRect(0f, h - 10f, w * overallFrac, h.toFloat(), accentPaint)
          }

        if (!encodedOk) return@withContext null

        onProgress(88, "دمج المسار الصوتي والحفظ...")
        val finalReady = attachPcmAudioIfPresent(context, videoOnly, audioPcm, totalDurationMs, outFile)
        val fileName = "${AutomationOutputStorage.sanitizeFileName(config.title, "slideshow")}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, if (finalReady) outFile else videoOnly, fileName, "video/mp4", saveFolderUriString)
        onProgress(100, "تم إنتاج عرض الصور بنجاح")
        persisted
      } finally {
        bitmaps.forEach { it.second.recycle() }
        videoOnly.delete()
        outFile.delete()
      }
    }

  // ---------------------------------------------------------------------------
  // 2. ANIMATED PHOTO COLLAGE VIDEO GRID
  // ---------------------------------------------------------------------------

  suspend fun renderCollageGridToMp4(
    context: Context,
    imageUris: List<String>,
    config: CollageConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      if (imageUris.isEmpty()) return@withContext null
      onProgress(5, "تحضير شبكة تجميع الصور المتحركة...")

      val (w, h) = AutomationOutputStorage.resolveDimensions(config.aspectRatio, 1080)
      val bitmaps =
        imageUris.take(config.layout.cellCount).mapNotNull { uriStr ->
          AutomationOutputStorage.decodeSampledBitmap(context, uriStr.toUri(), maxOf(w, h) / 2 + 240)
        }
      if (bitmaps.isEmpty()) return@withContext null

      val cellRects = buildCollageCellRects(config.layout, w.toFloat(), h.toFloat(), config.gapPx.toFloat())
      val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = config.bgColorArgb.toInt() }
      val borderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = config.borderColorArgb.toInt()
          style = Paint.Style.STROKE
          strokeWidth = 4f
        }
      val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
      val audioPcm =
        if (config.audioUriString.isNotBlank()) {
          AndroidAudioCodecBridge.decodeUriToStereoPcm(context, config.audioUriString.toUri(), 44100, maxSeconds = 60)
        } else null

      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val videoOnly = File(tempDir, "collage_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "collage_out_${System.currentTimeMillis()}.mp4")

      try {
        val totalDur = config.durationMs.coerceIn(3000L, 30_000L)
        val ok =
          encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = 30,
            totalDurationMs = totalDur,
            bitrateBps = 6_500_000,
            outFile = videoOnly,
            onProgress = { p -> onProgress(10 + (p * 78) / 100, "تصيير الشبكة المتحركة (${p}%)...") },
          ) { canvas, _, timeMs ->
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            val tFrac = (timeMs.toFloat() / totalDur.toFloat()).coerceIn(0f, 1f)

            cellRects.forEachIndexed { idx, rect ->
              val bmp = bitmaps[idx % bitmaps.size]
              val staggerStart = idx * 0.10f
              val appearAlpha =
                if (config.animationStyle == CollageAnimationStyle.STAGGER_REVEAL) {
                  ((tFrac - staggerStart) / 0.18f).coerceIn(0f, 1f)
                } else 1f
              val scaleBoost =
                when (config.animationStyle) {
                  CollageAnimationStyle.BREATHING_ZOOM -> 1.0f + 0.09f * sin((tFrac * PI * 2.0 + idx * 0.8)).toFloat()
                  CollageAnimationStyle.PAN_DRIFT -> 1.12f
                  CollageAnimationStyle.STAGGER_REVEAL -> 1.04f + 0.04f * tFrac
                }
              val panShift =
                if (config.animationStyle == CollageAnimationStyle.PAN_DRIFT) {
                  (sin(tFrac * PI * 2.0 + idx).toFloat() * 0.05f)
                } else 0f

              canvas.save()
              val clip = Path().apply { addRoundRect(rect, config.cornerRadiusPx, config.cornerRadiusPx, Path.Direction.CW) }
              canvas.clipPath(clip)
              bmpPaint.alpha = (appearAlpha * 255f).roundToInt()
              drawBitmapCenterCrop(canvas, bmp, rect, scaleBoost, panShift, 0f, bmpPaint)
              canvas.restore()

              borderPaint.alpha = (appearAlpha * 180f).roundToInt()
              canvas.drawRoundRect(rect, config.cornerRadiusPx, config.cornerRadiusPx, borderPaint)
            }
          }

        if (!ok) return@withContext null
        val finalReady = attachPcmAudioIfPresent(context, videoOnly, audioPcm, totalDur, outFile)
        val fileName = "${AutomationOutputStorage.sanitizeFileName(config.title, "collage")}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, if (finalReady) outFile else videoOnly, fileName, "video/mp4", saveFolderUriString)
        onProgress(100, "تم إنتاج شبكة الصور المتحركة")
        persisted
      } finally {
        bitmaps.forEach { it.recycle() }
        videoOnly.delete()
        outFile.delete()
      }
    }

  // ---------------------------------------------------------------------------
  // 3. TIME-LAPSE & STOP-MOTION FRAME COMPILER
  // ---------------------------------------------------------------------------

  suspend fun compileFramesToMp4(
    context: Context,
    frameUris: List<String>,
    config: TimeLapseConfig,
    title: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      if (frameUris.isEmpty()) return@withContext null
      onProgress(5, "تحضير إطارات ${config.mode.labelAr}...")

      val (w, h) = AutomationOutputStorage.resolveDimensions(config.aspectRatio, 1080)
      val fps = config.playbackFps.coerceIn(6, 60)
      val totalFrames = frameUris.size
      val frameDurationUs = 1_000_000L / fps

      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val outFile = File(tempDir, "tl_sm_${System.currentTimeMillis()}.mp4")
      val bgPaint = Paint().apply { color = Color.BLACK }
      val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)

      val ok =
        encodePerIndexFramesToMp4(
          width = w,
          height = h,
          fps = fps,
          frameCount = totalFrames,
          bitrateBps = 8_000_000,
          outFile = outFile,
          onProgress = { p -> onProgress(10 + (p * 85) / 100, "تجميع الإطارات (${p}%)...") },
        ) { canvas, idx ->
          canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
          val bmp = AutomationOutputStorage.decodeSampledBitmap(context, frameUris[idx].toUri(), maxOf(w, h))
          if (bmp != null) {
            drawBitmapCenterCrop(canvas, bmp, RectF(0f, 0f, w.toFloat(), h.toFloat()), 1f, 0f, 0f, bmpPaint)
            bmp.recycle()
          }
        }

      try {
        if (!ok) return@withContext null
        val prefix = if (config.mode == CaptureStudioMode.TIME_LAPSE) "timelapse" else "stopmotion"
        val fileName = "${AutomationOutputStorage.sanitizeFileName(title, prefix)}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)
        onProgress(100, "تم إنتاج الفيديو من ${totalFrames} إطار (${frameDurationUs / 1000L}ms/إطار)")
        persisted
      } finally {
        outFile.delete()
      }
    }

  // ---------------------------------------------------------------------------
  // 4. TEXT-TO-VIDEO REELS GENERATOR (WITH SYNCED TTS NARRATION)
  // ---------------------------------------------------------------------------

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
                val padded = padPcmTail(pcm, padMs = 350L)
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
            combinedPcm = concatStereoPcm(mergedParts)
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
          encodeCanvasFramesToMp4(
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

            // Subtle animated card entrance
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
        val muxed = attachPcmAudioIfPresent(context, videoOnly, combinedPcm, totalDurationMs, outFile)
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

  // ---------------------------------------------------------------------------
  // 5. FAST PROMO MAKER & PROGRESS/COUNTDOWN GENERATORS
  // ---------------------------------------------------------------------------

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
          encodeCanvasFramesToMp4(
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

            // Scene 1 (0..30%): Badge + Headline Hook
            // Scene 2 (30..75%): 3 Animated Features
            // Scene 3 (75..100%): Strong CTA
            when {
              frac < 0.30f -> {
                val p = (frac / 0.30f).coerceIn(0f, 1f)
                val pulse = 1f + 0.05f * sin(p * PI * 2.0).toFloat()
                canvas.save()
                canvas.scale(pulse, pulse, w / 2f, h * 0.42f)
                val badgeRect = RectF(w * 0.22f, h * 0.26f, w * 0.78f, h * 0.33f)
                canvas.drawRoundRect(badgeRect, 30f, 30f, badgePaint)
                canvas.drawText(config.badgeText.take(24), w / 2f, badgeRect.centerY() + 14f, badgeTextPaint)
                drawMultilineCenteredText(canvas, config.headline, titlePaint, w * 0.84f, w * 0.08f, h * 0.42f)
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
                    drawMultilineCenteredText(canvas, "✓ $txt", bulletPaint, rect.width() * 0.88f, rect.left + rect.width() * 0.06f, rect.top + rect.height() * 0.30f)
                  }
                }
              }
              else -> {
                val ctaRect = RectF(w * 0.10f, h * 0.40f, w * 0.90f, h * 0.54f)
                canvas.drawRoundRect(ctaRect, 36f, 36f, badgePaint)
                drawMultilineCenteredText(canvas, config.ctaText, badgeTextPaint.apply { textAlign = Paint.Align.LEFT }, ctaRect.width() * 0.86f, ctaRect.left + ctaRect.width() * 0.07f, ctaRect.centerY() - 24f)
                badgeTextPaint.textAlign = Paint.Align.CENTER
              }
            }
            canvas.drawRect(0f, h - 12f, w * frac, h.toFloat(), badgePaint)
          }
        if (!ok) return@withContext null
        val muxed = attachPcmAudioIfPresent(context, videoOnly, audioPcm, totalDurMs, outFile)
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
          encodeCanvasFramesToMp4(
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

  // ---------------------------------------------------------------------------
  // INTERNAL SURFACE ENCODING & AUDIO MUXING HELPERS
  // ---------------------------------------------------------------------------

  internal fun encodeCanvasFramesToMp4(
    width: Int,
    height: Int,
    fps: Int,
    totalDurationMs: Long,
    bitrateBps: Int,
    outFile: File,
    onProgress: (Int) -> Unit,
    drawFrame: (Canvas, Int, Long) -> Unit,
  ): Boolean {
    val totalFrames = max(2, ((totalDurationMs / 1000.0) * fps).roundToInt())
    return encodePerIndexFramesToMp4(width, height, fps, totalFrames, bitrateBps, outFile, onProgress) { canvas, idx ->
      val timeMs = (idx * 1000L) / fps
      drawFrame(canvas, idx, timeMs)
    }
  }

  private fun encodePerIndexFramesToMp4(
    width: Int,
    height: Int,
    fps: Int,
    frameCount: Int,
    bitrateBps: Int,
    outFile: File,
    onProgress: (Int) -> Unit,
    drawAtIndex: (Canvas, Int) -> Unit,
  ): Boolean {
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    return try {
      val fmt =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
          setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
          setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
          setInteger(MediaFormat.KEY_FRAME_RATE, fps)
          setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
      encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      encoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      val surface = encoder.createInputSurface()
      encoder.start()

      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var trackIdx = -1
      var started = false
      val info = MediaCodec.BufferInfo()

      fun drain(eos: Boolean) {
        if (eos) encoder.signalEndOfInputStream()
        while (true) {
          val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
          when {
            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos) break
            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              if (!started) {
                trackIdx = muxer.addTrack(encoder.outputFormat)
                muxer.start()
                started = true
              }
            }
            outIdx >= 0 -> {
              val buf = encoder.getOutputBuffer(outIdx)
              if (buf != null && info.size > 0 && started && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                buf.position(info.offset)
                buf.limit(info.offset + info.size)
                muxer.writeSampleData(trackIdx, buf, info)
              }
              encoder.releaseOutputBuffer(outIdx, false)
              if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
          }
        }
      }

      for (i in 0 until frameCount) {
        val canvas = surface.lockCanvas(null)
        try {
          drawAtIndex(canvas, i)
        } finally {
          surface.unlockCanvasAndPost(canvas)
        }
        drain(false)
        if (i % 3 == 0 || i == frameCount - 1) {
          onProgress(((i + 1) * 100) / frameCount)
        }
      }
      drain(true)
      outFile.exists() && outFile.length() > 0L
    } catch (_: Exception) {
      false
    } finally {
      runCatching { encoder?.stop(); encoder?.release() }
      runCatching { muxer?.stop(); muxer?.release() }
    }
  }

  private fun attachPcmAudioIfPresent(
    context: Context,
    videoOnlyFile: File,
    audioPcm: StereoPcmBuffer?,
    targetDurationMs: Long,
    outFile: File,
  ): Boolean {
    if (audioPcm == null || audioPcm.frameCount <= 0) return false
    val fitted =
      if (audioPcm.durationMs < targetDurationMs) {
        AudioCreativeGenerators.extendAudioLoopSeamlessly(audioPcm, targetDurationMs, crossfadeMs = 350)
      } else {
        val maxFrames = ((targetDurationMs / 1000.0) * audioPcm.sampleRate).roundToInt().coerceAtMost(audioPcm.frameCount)
        val trimmed = StereoPcmBuffer(audioPcm.left.copyOf(maxFrames), audioPcm.right.copyOf(maxFrames), audioPcm.sampleRate)
        AudioDspEngine.applyFadeInOut(trimmed, fadeInMs = 30, fadeOutMs = 400)
      }
    val tempAac = File(context.cacheDir, "tmp_aac_${System.currentTimeMillis()}.m4a")
    return try {
      val aacOk = AndroidAudioCodecBridge.encodePcmToAacM4a(fitted, 128, tempAac)
      if (!aacOk) return false
      muxVideoAndAudioFiles(videoOnlyFile, tempAac, outFile)
      outFile.exists() && outFile.length() > 0L
    } finally {
      tempAac.delete()
    }
  }

  fun muxVideoAndAudioFiles(videoFile: File, audioFile: File, outFile: File): Boolean {
    val vExt = MediaExtractor()
    val aExt = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      vExt.setDataSource(videoFile.absolutePath)
      aExt.setDataSource(audioFile.absolutePath)
      var vIdx = -1
      var aIdx = -1
      var vFmt: MediaFormat? = null
      var aFmt: MediaFormat? = null
      for (i in 0 until vExt.trackCount) {
        val f = vExt.getTrackFormat(i)
        if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
          vIdx = i; vFmt = f; break
        }
      }
      for (i in 0 until aExt.trackCount) {
        val f = aExt.getTrackFormat(i)
        if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
          aIdx = i; aFmt = f; break
        }
      }
      if (vFmt == null) return false
      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val mv = muxer.addTrack(vFmt)
      val ma = if (aFmt != null) muxer.addTrack(aFmt) else -1
      muxer.start()

      val buf = ByteBuffer.allocateDirect(512 * 1024)
      val info = MediaCodec.BufferInfo()
      vExt.selectTrack(vIdx)
      while (true) {
        val sz = vExt.readSampleData(buf, 0)
        if (sz < 0) break
        info.offset = 0; info.size = sz
        info.presentationTimeUs = vExt.sampleTime
        info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(vExt.sampleFlags)
        muxer.writeSampleData(mv, buf, info)
        if (!vExt.advance()) break
      }
      if (ma >= 0 && aIdx >= 0) {
        aExt.selectTrack(aIdx)
        while (true) {
          val sz = aExt.readSampleData(buf, 0)
          if (sz < 0) break
          info.offset = 0; info.size = sz
          info.presentationTimeUs = aExt.sampleTime
          info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(aExt.sampleFlags)
          muxer.writeSampleData(ma, buf, info)
          if (!aExt.advance()) break
        }
      }
      true
    } catch (_: Exception) {
      false
    } finally {
      runCatching { vExt.release() }
      runCatching { aExt.release() }
      runCatching { muxer?.stop(); muxer?.release() }
    }
  }

  private fun padPcmTail(pcm: StereoPcmBuffer, padMs: Long): StereoPcmBuffer {
    val extra = ((padMs / 1000.0) * pcm.sampleRate).roundToInt().coerceAtLeast(0)
    if (extra == 0) return pcm
    return StereoPcmBuffer(
      left = pcm.left + FloatArray(extra),
      right = pcm.right + FloatArray(extra),
      sampleRate = pcm.sampleRate,
    )
  }

  private fun concatStereoPcm(parts: List<StereoPcmBuffer>): StereoPcmBuffer {
    val sr = parts.first().sampleRate
    val total = parts.sumOf { it.frameCount }
    val outL = FloatArray(total)
    val outR = FloatArray(total)
    var off = 0
    for (p in parts) {
      p.left.copyInto(outL, off)
      p.right.copyInto(outR, off)
      off += p.frameCount
    }
    return StereoPcmBuffer(outL, outR, sr)
  }

  private fun drawKenBurnsBitmap(
    canvas: Canvas,
    bmp: Bitmap,
    w: Int,
    h: Int,
    frac: Float,
    kenBurns: Boolean,
    paint: Paint,
  ) {
    val scale = if (kenBurns) 1.0f + 0.14f * frac else 1.0f
    val panX = if (kenBurns) (frac - 0.5f) * 0.04f else 0f
    drawBitmapCenterCrop(canvas, bmp, RectF(0f, 0f, w.toFloat(), h.toFloat()), scale, panX, 0f, paint)
  }

  private fun drawBitmapCenterCrop(
    canvas: Canvas,
    bmp: Bitmap,
    dst: RectF,
    extraScale: Float,
    panXNorm: Float,
    panYNorm: Float,
    paint: Paint,
  ) {
    val bw = bmp.width.toFloat().coerceAtLeast(1f)
    val bh = bmp.height.toFloat().coerceAtLeast(1f)
    val baseScale = max(dst.width() / bw, dst.height() / bh) * extraScale
    val drawW = bw * baseScale
    val drawH = bh * baseScale
    val left = dst.centerX() - drawW / 2f + panXNorm * dst.width()
    val top = dst.centerY() - drawH / 2f + panYNorm * dst.height()
    val targetRect = RectF(left, top, left + drawW, top + drawH)
    canvas.save()
    canvas.clipRect(dst)
    canvas.drawBitmap(bmp, null, targetRect, paint)
    canvas.restore()
  }

  private fun drawMultilineCenteredCard(
    canvas: Canvas,
    text: String,
    textPaint: TextPaint,
    w: Int,
    centerY: Float,
  ) {
    val layout =
      StaticLayout.Builder.obtain(text, 0, text.length, textPaint, (w * 0.82f).toInt())
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .build()
    val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() }
    val top = centerY - layout.height / 2f - 18f
    val bottom = centerY + layout.height / 2f + 18f
    canvas.drawRoundRect(RectF(w * 0.06f, top, w * 0.94f, bottom), 24f, 24f, boxPaint)
    canvas.save()
    canvas.translate(w * 0.09f, top + 18f)
    layout.draw(canvas)
    canvas.restore()
  }

  private fun drawMultilineCenteredText(
    canvas: Canvas,
    text: String,
    paint: TextPaint,
    maxWidth: Float,
    x: Float,
    y: Float,
  ) {
    val layout =
      StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth.toInt().coerceAtLeast(100))
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .build()
    canvas.save()
    canvas.translate(x, y)
    layout.draw(canvas)
    canvas.restore()
  }

  private fun buildCollageCellRects(
    layout: CollageGridLayout,
    w: Float,
    h: Float,
    gap: Float,
  ): List<RectF> {
    val p = gap
    return when (layout) {
      CollageGridLayout.SPLIT_2_H -> {
        val ch = (h - 3f * p) / 2f
        listOf(
          RectF(p, p, w - p, p + ch),
          RectF(p, p * 2f + ch, w - p, h - p),
        )
      }
      CollageGridLayout.SPLIT_2_V -> {
        val cw = (w - 3f * p) / 2f
        listOf(
          RectF(p, p, p + cw, h - p),
          RectF(p * 2f + cw, p, w - p, h - p),
        )
      }
      CollageGridLayout.GRID_3_HERO -> {
        val topH = (h - 3f * p) * 0.56f
        val botTop = p * 2f + topH
        val cw = (w - 3f * p) / 2f
        listOf(
          RectF(p, p, w - p, p + topH),
          RectF(p, botTop, p + cw, h - p),
          RectF(p * 2f + cw, botTop, w - p, h - p),
        )
      }
      CollageGridLayout.QUAD_4 -> {
        val cw = (w - 3f * p) / 2f
        val ch = (h - 3f * p) / 2f
        listOf(
          RectF(p, p, p + cw, p + ch),
          RectF(p * 2f + cw, p, w - p, p + ch),
          RectF(p, p * 2f + ch, p + cw, h - p),
          RectF(p * 2f + cw, p * 2f + ch, w - p, h - p),
        )
      }
      CollageGridLayout.GRID_6 -> {
        val cw = (w - 3f * p) / 2f
        val ch = (h - 4f * p) / 3f
        val rects = mutableListOf<RectF>()
        for (r in 0 until 3) {
          for (c in 0 until 2) {
            val l = p + c * (cw + p)
            val t = p + r * (ch + p)
            rects += RectF(l, t, l + cw, t + ch)
          }
        }
        rects
      }
    }
  }
}

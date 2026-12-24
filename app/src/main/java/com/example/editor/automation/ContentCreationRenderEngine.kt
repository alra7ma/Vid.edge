package com.example.editor.automation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import androidx.core.net.toUri
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.audio.StereoPcmBuffer
import java.io.File
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Hardware-accelerated Canvas -> MediaCodec (Surface) -> MediaMuxer engine for Phase (8/14):
 * - Photo Slideshow Maker with transitions, Reels templates & Beat Sync cuts
 * - Animated Photo Collage Video Grid (2/3/4/6 cells)
 * - Time-Lapse & Stop-Motion Frame Compiler
 * - Delegates Text-to-Video, Promo & Countdown generation to [ContentCreationPromoAndTimers]
 * - Delegates encoding/muxing/canvas primitives to [ContentCreationCanvasSupport]
 */
object ContentCreationRenderEngine {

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
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                  bmpPaint.alpha = (transFrac * 255f).roundToInt()
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                  bmpPaint.alpha = 255
                }
                SlideshowTransition.SLIDE_LEFT -> {
                  canvas.save()
                  canvas.translate(-w * transFrac, 0f)
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                  canvas.restore()
                  canvas.save()
                  canvas.translate(w * (1f - transFrac), 0f)
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                  canvas.restore()
                }
                SlideshowTransition.ZOOM_IN -> {
                  bmpPaint.alpha = ((1f - transFrac) * 255f).roundToInt()
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f + transFrac * 0.2f, true, bmpPaint)
                  bmpPaint.alpha = (transFrac * 255f).roundToInt()
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, true, bmpPaint)
                  bmpPaint.alpha = 255
                }
                SlideshowTransition.FADE_BLACK -> {
                  if (transFrac < 0.5f) {
                    ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                    fadeBlackPaint.color = Color.BLACK
                    fadeBlackPaint.alpha = ((transFrac * 2f) * 255f).roundToInt().coerceIn(0, 255)
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fadeBlackPaint)
                  } else {
                    ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                    fadeBlackPaint.color = Color.BLACK
                    fadeBlackPaint.alpha = (((1f - transFrac) * 2f) * 255f).roundToInt().coerceIn(0, 255)
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fadeBlackPaint)
                  }
                }
                SlideshowTransition.WIPE_RADIAL -> {
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, prevBmp, w, h, 1f, config.kenBurnsMotion, bmpPaint)
                  val maxR = kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat() * 0.6f
                  val clip = Path().apply { addCircle(w / 2f, h / 2f, maxR * transFrac, Path.Direction.CW) }
                  canvas.save()
                  canvas.clipPath(clip)
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                  canvas.restore()
                }
                SlideshowTransition.NONE -> {
                  ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, curBmp, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
                }
              }
            } else {
              ContentCreationCanvasSupport.drawKenBurnsBitmap(canvas, bitmaps[currentIdx].second, w, h, slideFrac, config.kenBurnsMotion, bmpPaint)
            }

            val caption = bitmaps[currentIdx].first.caption.trim()
            if (caption.isNotEmpty()) {
              ContentCreationCanvasSupport.drawMultilineCenteredCard(canvas, caption, captionPaint, w, (h * 0.84f))
            }
            val overallFrac = (timeMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            canvas.drawRect(0f, h - 10f, w * overallFrac, h.toFloat(), accentPaint)
          }

        if (!encodedOk) return@withContext null

        onProgress(88, "دمج المسار الصوتي والحفظ...")
        val finalReady = ContentCreationCanvasSupport.attachPcmAudioIfPresent(context, videoOnly, audioPcm, totalDurationMs, outFile)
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

      val cellRects = ContentCreationCanvasSupport.buildCollageCellRects(config.layout, w.toFloat(), h.toFloat(), config.gapPx.toFloat())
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
              ContentCreationCanvasSupport.drawBitmapCenterCrop(canvas, bmp, rect, scaleBoost, panShift, 0f, bmpPaint)
              canvas.restore()

              borderPaint.alpha = (appearAlpha * 180f).roundToInt()
              canvas.drawRoundRect(rect, config.cornerRadiusPx, config.cornerRadiusPx, borderPaint)
            }
          }

        if (!ok) return@withContext null
        val finalReady = ContentCreationCanvasSupport.attachPcmAudioIfPresent(context, videoOnly, audioPcm, totalDur, outFile)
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
        ContentCreationCanvasSupport.encodePerIndexFramesToMp4(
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
            ContentCreationCanvasSupport.drawBitmapCenterCrop(canvas, bmp, RectF(0f, 0f, w.toFloat(), h.toFloat()), 1f, 0f, 0f, bmpPaint)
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

  suspend fun renderTextToVideoReels(
    context: Context,
    config: TextToVideoConfig,
    ttsBridge: AndroidTtsSynthesisBridge,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    ContentCreationPromoAndTimers.renderTextToVideoReels(context, config, ttsBridge, saveFolderUriString, onProgress)

  suspend fun renderFastPromoMp4(
    context: Context,
    config: PromoConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    ContentCreationPromoAndTimers.renderFastPromoMp4(context, config, saveFolderUriString, onProgress)

  suspend fun renderProgressOrCountdownMp4(
    context: Context,
    config: OverlayGeneratorConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    ContentCreationPromoAndTimers.renderProgressOrCountdownMp4(context, config, saveFolderUriString, onProgress)

  internal fun encodeCanvasFramesToMp4(
    width: Int,
    height: Int,
    fps: Int,
    totalDurationMs: Long,
    bitrateBps: Int,
    outFile: File,
    onProgress: (Int) -> Unit,
    drawFrame: (Canvas, Int, Long) -> Unit,
  ): Boolean =
    ContentCreationCanvasSupport.encodeCanvasFramesToMp4(width, height, fps, totalDurationMs, bitrateBps, outFile, onProgress, drawFrame)

  fun muxVideoAndAudioFiles(videoFile: File, audioFile: File, outFile: File): Boolean =
    ContentCreationCanvasSupport.muxVideoAndAudioFiles(videoFile, audioFile, outFile)
}

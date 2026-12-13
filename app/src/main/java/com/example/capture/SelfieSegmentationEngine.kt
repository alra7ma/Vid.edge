package com.example.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaCodec
import androidx.core.net.toUri
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.ContentCreationRenderEngine
import com.example.editor.automation.PersistedAutomationOutput
import com.example.editor.doctor.OcrAndFrameSheetEngine
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Offline On-Device Background Removal & Replacement Engine via Google ML Kit Selfie Segmentation.
 * Supports:
 * - Background Blur (fast separable box blur)
 * - Studio Solid Color backdrop
 * - Custom Background Photo (center-cropped)
 * - Transparent PNG Sticker Cutout export
 * - Video Background Replacement MP4 export (preserving original audio)
 */
object SelfieSegmentationEngine {

  /**
   * Pure-Kotlin alpha mask compositor suitable for JVM unit testing & pixel-exact rendering.
   * When [bgArgb] is null, outputs transparent RGBA pixels whose alpha follows [confidenceMask].
   */
  fun blendForegroundMask(
    fgArgb: IntArray,
    bgArgb: IntArray?,
    confidenceMask: FloatArray,
    width: Int,
    height: Int,
  ): IntArray {
    val count = min(fgArgb.size, width * height)
    val out = IntArray(count)
    for (i in 0 until count) {
      val fg = fgArgb[i]
      val rawConf = if (i < confidenceMask.size) confidenceMask[i] else 0f
      // Slight soft ramp around 0.38..0.68 for clean edges without jagged fringes
      val alpha = ((rawConf - 0.25f) / 0.50f).coerceIn(0f, 1f)
      val fgA = (fg ushr 24) and 0xFF
      val fgR = (fg ushr 16) and 0xFF
      val fgG = (fg ushr 8) and 0xFF
      val fgB = fg and 0xFF

      if (bgArgb == null) {
        val outA = ((fgA / 255f) * alpha * 255f).roundToInt().coerceIn(0, 255)
        out[i] = (outA shl 24) or (fgR shl 16) or (fgG shl 8) or fgB
      } else {
        val bg = if (i < bgArgb.size) bgArgb[i] else 0xFF000000.toInt()
        val bgR = (bg ushr 16) and 0xFF
        val bgG = (bg ushr 8) and 0xFF
        val bgB = bg and 0xFF
        val inv = 1f - alpha
        val r = (fgR * alpha + bgR * inv).roundToInt().coerceIn(0, 255)
        val g = (fgG * alpha + bgG * inv).roundToInt().coerceIn(0, 255)
        val b = (fgB * alpha + bgB * inv).roundToInt().coerceIn(0, 255)
        out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
      }
    }
    return out
  }

  /**
   * Fast separable 2-pass box blur on ARGB pixel array.
   */
  fun boxBlurArgb(src: IntArray, width: Int, height: Int, radius: Int): IntArray {
    val r = radius.coerceIn(1, 36)
    if (width <= 2 || height <= 2) return src.copyOf()
    val tmp = IntArray(width * height)
    val dst = IntArray(width * height)
    val win = r * 2 + 1

    // Horizontal pass
    for (y in 0 until height) {
      val row = y * width
      var sumR = 0; var sumG = 0; var sumB = 0
      for (dx in -r..r) {
        val px = src[row + dx.coerceIn(0, width - 1)]
        sumR += (px ushr 16) and 0xFF
        sumG += (px ushr 8) and 0xFF
        sumB += px and 0xFF
      }
      for (x in 0 until width) {
        tmp[row + x] = (0xFF shl 24) or ((sumR / win) shl 16) or ((sumG / win) shl 8) or (sumB / win)
        val remPx = src[row + (x - r).coerceIn(0, width - 1)]
        val addPx = src[row + (x + r + 1).coerceIn(0, width - 1)]
        sumR += ((addPx ushr 16) and 0xFF) - ((remPx ushr 16) and 0xFF)
        sumG += ((addPx ushr 8) and 0xFF) - ((remPx ushr 8) and 0xFF)
        sumB += (addPx and 0xFF) - (remPx and 0xFF)
      }
    }

    // Vertical pass
    for (x in 0 until width) {
      var sumR = 0; var sumG = 0; var sumB = 0
      for (dy in -r..r) {
        val px = tmp[dy.coerceIn(0, height - 1) * width + x]
        sumR += (px ushr 16) and 0xFF
        sumG += (px ushr 8) and 0xFF
        sumB += px and 0xFF
      }
      for (y in 0 until height) {
        dst[y * width + x] = (0xFF shl 24) or ((sumR / win) shl 16) or ((sumG / win) shl 8) or (sumB / win)
        val remPx = tmp[(y - r).coerceIn(0, height - 1) * width + x]
        val addPx = tmp[(y + r + 1).coerceIn(0, height - 1) * width + x]
        sumR += ((addPx ushr 16) and 0xFF) - ((remPx ushr 16) and 0xFF)
        sumG += ((addPx ushr 8) and 0xFF) - ((remPx ushr 8) and 0xFF)
        sumB += (addPx and 0xFF) - (remPx and 0xFF)
      }
    }
    return dst
  }

  suspend fun segmentBitmapWithEffect(
    context: Context,
    sourceBitmap: Bitmap,
    config: SelfieSegmentationConfig,
    customBgBitmap: Bitmap? = null,
  ): Bitmap =
    withContext(Dispatchers.Default) {
      val opts =
        SelfieSegmenterOptions.Builder()
          .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
          .enableRawSizeMask()
          .build()
      val segmenter = Segmentation.getClient(opts)
      try {
        segmentSingleFrameWithClient(context, segmenter, sourceBitmap, config, customBgBitmap)
      } finally {
        runCatching { segmenter.close() }
      }
    }

  private fun segmentSingleFrameWithClient(
    context: Context,
    segmenter: com.google.mlkit.vision.segmentation.Segmenter,
    sourceBitmap: Bitmap,
    config: SelfieSegmentationConfig,
    customBgBitmap: Bitmap?,
  ): Bitmap {
    val w = sourceBitmap.width.coerceAtLeast(16)
    val h = sourceBitmap.height.coerceAtLeast(16)
    val argbBmp =
      if (sourceBitmap.config == Bitmap.Config.ARGB_8888) sourceBitmap
      else sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)

    val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(argbBmp, 0)))
    val mw = mask.width.coerceAtLeast(1)
    val mh = mask.height.coerceAtLeast(1)
    val fb = mask.buffer.asFloatBuffer()
    fb.rewind()
    val rawMask = FloatArray(min(mw * mh, fb.remaining()))
    fb.get(rawMask)

    val scaledMask =
      if (mw == w && mh == h && rawMask.size == w * h) {
        rawMask
      } else {
        FloatArray(w * h).also { dst ->
          for (y in 0 until h) {
            val sy = ((y * mh) / h).coerceIn(0, mh - 1)
            for (x in 0 until w) {
              val sx = ((x * mw) / w).coerceIn(0, mw - 1)
              val idx = sy * mw + sx
              dst[y * w + x] = if (idx < rawMask.size) rawMask[idx] else 0f
            }
          }
        }
      }

    val fgPixels = IntArray(w * h)
    argbBmp.getPixels(fgPixels, 0, w, 0, 0, w, h)
    if (argbBmp !== sourceBitmap) argbBmp.recycle()

    val bgPixels: IntArray? =
      when (config.bgMode) {
        SelfieBgMode.TRANSPARENT_STICKER -> null
        SelfieBgMode.BLUR -> boxBlurArgb(fgPixels, w, h, config.blurRadiusPx)
        SelfieBgMode.SOLID_COLOR -> IntArray(w * h) { config.solidColorArgb }
        SelfieBgMode.CUSTOM_IMAGE -> {
          val resolvedBg =
            customBgBitmap
              ?: config.customBgImageUri.takeIf { it.isNotBlank() }?.let {
                AutomationOutputStorage.decodeSampledBitmap(context, it.toUri(), max(w, h))
              }
          if (resolvedBg != null) {
            val canvasBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(canvasBmp)
            val s = max(w.toFloat() / resolvedBg.width.coerceAtLeast(1), h.toFloat() / resolvedBg.height.coerceAtLeast(1))
            val dw = resolvedBg.width * s
            val dh = resolvedBg.height * s
            val dst = RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
            c.drawBitmap(resolvedBg, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            val arr = IntArray(w * h)
            canvasBmp.getPixels(arr, 0, w, 0, 0, w, h)
            canvasBmp.recycle()
            arr
          } else {
            boxBlurArgb(fgPixels, w, h, config.blurRadiusPx)
          }
        }
      }

    val blended = blendForegroundMask(fgPixels, bgPixels, scaledMask, w, h)
    return Bitmap.createBitmap(blended, w, h, Bitmap.Config.ARGB_8888)
  }

  suspend fun exportSegmentedStickerPng(
    context: Context,
    imageUriString: String,
    config: SelfieSegmentationConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      onProgress(15, "قراءة الصورة وتشغيل ذكاء عزل الخلفية (ML Kit)...")
      val srcBmp =
        AutomationOutputStorage.decodeSampledBitmap(context, imageUriString.toUri(), 1440)
          ?: return@withContext null
      val stickerConfig = config.copy(bgMode = SelfieBgMode.TRANSPARENT_STICKER)
      val outBmp = segmentBitmapWithEffect(context, srcBmp, stickerConfig)
      srcBmp.recycle()

      onProgress(78, "تصدير ملصق PNG بخلفية شفافة...")
      val tmp = File(context.cacheDir, "cutout_${System.currentTimeMillis()}.png")
      return@withContext try {
        tmp.outputStream().use { outBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        outBmp.recycle()
        onProgress(100, "تم حفظ الملصق الشفاف PNG")
        OcrAndFrameSheetEngine.persistImageOrDoc(
          context,
          tmp,
          "Cutout_${System.currentTimeMillis()}.png",
          "image/png",
          saveFolderUriString,
        )
      } finally {
        tmp.delete()
      }
    }

  suspend fun exportSegmentedVideoMp4(
    context: Context,
    videoUriString: String,
    config: SelfieSegmentationConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, videoUriString)
      val durMs = probe.durationMs.coerceIn(1500L, 25_000L)
      val maxDim = 720
      val aspectScale = min(1f, maxDim.toFloat() / max(probe.width, probe.height).coerceAtLeast(1))
      val outW = ((probe.width * aspectScale).roundToInt() and 0xFFFE).coerceIn(360, 1080)
      val outH = ((probe.height * aspectScale).roundToInt() and 0xFFFE).coerceIn(360, 1080)

      val bgBmp =
        config.customBgImageUri.takeIf { config.bgMode == SelfieBgMode.CUSTOM_IMAGE && it.isNotBlank() }?.let {
          AutomationOutputStorage.decodeSampledBitmap(context, it.toUri(), max(outW, outH))
        }

      val effectiveCfg =
        if (config.bgMode == SelfieBgMode.TRANSPARENT_STICKER) config.copy(bgMode = SelfieBgMode.SOLID_COLOR)
        else config

      val sampleCount = ((durMs / 1000.0) * 10.0).roundToInt().coerceIn(16, 90)
      val processedFrames = mutableListOf<Bitmap>()
      val ret = MediaMetadataRetriever()
      val segmenter =
        Segmentation.getClient(
          SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .enableRawSizeMask()
            .build()
        )

      val tempDir = File(context.cacheDir, "capture_tmp").apply { mkdirs() }
      val vidOnly = File(tempDir, "seg_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "seg_out_${System.currentTimeMillis()}.mp4")

      try {
        ret.setDataSource(context, videoUriString.toUri())
        for (i in 0 until sampleCount) {
          onProgress(((i * 62) / sampleCount).coerceIn(5, 62), "عزل خلفية الإطار ${i + 1}/$sampleCount...")
          val tsUs = ((durMs * i) / max(1, sampleCount - 1)) * 1000L
          val raw = ret.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val scaled = Bitmap.createScaledBitmap(raw, outW, outH, true).also { if (it !== raw) raw.recycle() }
          processedFrames += segmentSingleFrameWithClient(context, segmenter, scaled, effectiveCfg, bgBmp)
          scaled.recycle()
        }
        if (processedFrames.isEmpty()) return@withContext null

        val fps = 24
        val totalFrames = ((durMs / 1000.0) * fps).roundToInt().coerceAtLeast(1)
        val ok =
          ContentCreationRenderEngine.encodeCanvasFramesToMp4(
            width = outW,
            height = outH,
            fps = fps,
            totalDurationMs = durMs,
            bitrateBps = 4_500_000,
            outFile = vidOnly,
            onProgress = { p -> onProgress(62 + (p * 30) / 100, "تغليف الفيديو المعزول ($p%)...") },
          ) { canvas, idx, _ ->
            val fIdx = ((idx.toFloat() / max(1, totalFrames - 1)) * (processedFrames.size - 1)).roundToInt().coerceIn(0, processedFrames.lastIndex)
            canvas.drawBitmap(processedFrames[fIdx], 0f, 0f, null)
          }
        if (!ok) return@withContext null

        onProgress(94, "دمج المسار الصوتي الأصلي...")
        val muxed = muxOriginalAudioWithNewVideo(context, vidOnly, videoUriString, outFile)
        onProgress(100, "تم إنتاج فيديو عزل الخلفية بنجاح")
        AutomationOutputStorage.persistVideoOutput(
          context,
          if (muxed) outFile else vidOnly,
          "AI_BgCutout_${System.currentTimeMillis()}.mp4",
          "video/mp4",
          saveFolderUriString,
        )
      } finally {
        processedFrames.forEach { it.recycle() }
        bgBmp?.recycle()
        vidOnly.delete()
        outFile.delete()
        runCatching { ret.release() }
        runCatching { segmenter.close() }
      }
    }

  private fun muxOriginalAudioWithNewVideo(
    context: Context,
    newVideoFile: File,
    originalUriString: String,
    outFile: File,
  ): Boolean {
    val vExt = MediaExtractor()
    val aExt = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      vExt.setDataSource(newVideoFile.absolutePath)
      aExt.setDataSource(context, originalUriString.toUri(), null)
      var vIdx = -1
      var aIdx = -1
      var vFmt: MediaFormat? = null
      var aFmt: MediaFormat? = null
      for (i in 0 until vExt.trackCount) {
        val f = vExt.getTrackFormat(i)
        if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
          vIdx = i; vFmt = f; break
        }
      }
      for (i in 0 until aExt.trackCount) {
        val f = aExt.getTrackFormat(i)
        if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
          aIdx = i; aFmt = f; break
        }
      }
      if (vIdx < 0 || vFmt == null || aIdx < 0 || aFmt == null) return false

      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val dstV = muxer.addTrack(vFmt)
      val dstA = muxer.addTrack(aFmt)
      muxer.start()

      val buf = ByteBuffer.allocateDirect(1024 * 1024)
      val info = MediaCodec.BufferInfo()
      vExt.selectTrack(vIdx)
      var maxVideoPts = 0L
      while (true) {
        val sz = vExt.readSampleData(buf, 0)
        if (sz < 0) break
        info.offset = 0; info.size = sz
        info.presentationTimeUs = vExt.sampleTime.coerceAtLeast(0L)
        info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(vExt.sampleFlags)
        muxer.writeSampleData(dstV, buf, info)
        maxVideoPts = max(maxVideoPts, info.presentationTimeUs)
        if (!vExt.advance()) break
      }

      aExt.selectTrack(aIdx)
      while (true) {
        val sz = aExt.readSampleData(buf, 0)
        if (sz < 0) break
        val t = aExt.sampleTime.coerceAtLeast(0L)
        if (t > maxVideoPts + 100_000L) break
        info.offset = 0; info.size = sz
        info.presentationTimeUs = t
        info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(aExt.sampleFlags)
        muxer.writeSampleData(dstA, buf, info)
        if (!aExt.advance()) break
      }

      runCatching { muxer.stop(); muxer.release() }
      muxer = null
      outFile.exists() && outFile.length() > 1024L
    } catch (_: Exception) {
      false
    } finally {
      runCatching { muxer?.stop(); muxer?.release() }
      runCatching { vExt.release() }
      runCatching { aExt.release() }
    }
  }
}

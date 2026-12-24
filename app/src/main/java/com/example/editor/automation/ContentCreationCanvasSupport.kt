package com.example.editor.automation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AudioCreativeGenerators
import com.example.editor.audio.AudioDspEngine
import com.example.editor.audio.StereoPcmBuffer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Low-level MediaCodec Surface encoding, audio muxing, PCM concatenation, and Canvas drawing
 * helpers shared by [ContentCreationRenderEngine] and [ContentCreationPromoAndTimers].
 */
internal object ContentCreationCanvasSupport {

  fun encodeCanvasFramesToMp4(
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

  fun encodePerIndexFramesToMp4(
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

  fun attachPcmAudioIfPresent(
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

  fun padPcmTail(pcm: StereoPcmBuffer, padMs: Long): StereoPcmBuffer {
    val extra = ((padMs / 1000.0) * pcm.sampleRate).roundToInt().coerceAtLeast(0)
    if (extra == 0) return pcm
    return StereoPcmBuffer(
      left = pcm.left + FloatArray(extra),
      right = pcm.right + FloatArray(extra),
      sampleRate = pcm.sampleRate,
    )
  }

  fun concatStereoPcm(parts: List<StereoPcmBuffer>): StereoPcmBuffer {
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

  fun drawKenBurnsBitmap(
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

  fun drawBitmapCenterCrop(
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

  fun drawMultilineCenteredCard(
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

  fun drawMultilineCenteredText(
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

  fun buildCollageCellRects(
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

package com.example.editor.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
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
import com.example.editor.EditorSubtitleCue
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Audiogram Pro / animated spectrum waveform MP4 video exporter backing
 * [AudioCreativeGenerators].
 */
internal object AudiogramVideoExporter {

  suspend fun exportAudiogramVideo(
    context: Context,
    audioBuffer: StereoPcmBuffer,
    style: AudiogramStyleConfig,
    coverArt: Bitmap?,
    subtitles: List<EditorSubtitleCue>,
    outFile: File,
    onProgress: (Int) -> Unit = {},
  ): Boolean =
    withContext(Dispatchers.IO) {
      if (audioBuffer.frameCount == 0) return@withContext false
      val w = (style.widthPx.coerceIn(480, 1080) and 0xFFFE)
      val h = (style.heightPx.coerceIn(480, 1920) and 0xFFFE)
      val fps = 24
      val durationSec = (audioBuffer.durationMs / 1000.0).coerceIn(1.0, 180.0)
      val totalFrames = (durationSec * fps).roundToInt().coerceAtLeast(fps)

      val tempAudioAac = File(context.cacheDir, "audiogram_tmp_${System.currentTimeMillis()}.m4a")
      var videoEncoder: MediaCodec? = null
      var muxer: MediaMuxer? = null

      try {
        onProgress(5)
        val aacOk =
          AndroidAudioCodecBridge.encodePcmToAacM4a(
            buffer = audioBuffer,
            bitrateKbps = 192,
            outFile = tempAudioAac,
          )

        val vFormat =
          MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 3_600_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
          }

        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        videoEncoder = enc
        enc.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = enc.createInputSurface()
        enc.start()

        val videoOnlyFile = File(context.cacheDir, "audiogram_vid_${System.currentTimeMillis()}.mp4")
        val mx = MediaMuxer(videoOnlyFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = mx
        var vTrack = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()

        fun drainVideo(eos: Boolean) {
          if (eos) enc.signalEndOfInputStream()
          while (true) {
            val outIdx = enc.dequeueOutputBuffer(info, 10_000L)
            when {
              outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos) break
              outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                if (!muxerStarted) {
                  vTrack = mx.addTrack(enc.outputFormat)
                  mx.start()
                  muxerStarted = true
                }
              }
              outIdx >= 0 -> {
                val outBuf = enc.getOutputBuffer(outIdx)
                if (outBuf != null && info.size > 0 && muxerStarted && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                  outBuf.position(info.offset)
                  outBuf.limit(info.offset + info.size)
                  mx.writeSampleData(vTrack, outBuf, info)
                }
                enc.releaseOutputBuffer(outIdx, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
              }
            }
          }
        }

        val bgPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader =
              LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                style.bgStartArgb.toInt(), style.bgEndArgb.toInt(),
                Shader.TileMode.CLAMP,
              )
          }
        val accentColor = style.accentColorArgb.toInt()
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val wavePaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF38BDF8.toInt()
            strokeWidth = 5f
            setStyle(Paint.Style.STROKE)
            strokeCap = Paint.Cap.ROUND
          }
        val titlePaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = w * 0.048f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
          }
        val subPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD5E1.toInt()
            textSize = w * 0.028f
            textAlign = Paint.Align.CENTER
          }
        val captionPaint =
          TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = w * 0.036f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(8f, 0f, 3f, android.graphics.Color.BLACK)
          }
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        val glowPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 65
            setStyle(Paint.Style.STROKE)
            strokeWidth = 8f
          }

        val sr = audioBuffer.sampleRate
        val sliceBuf = FloatArray(1024)
        val smoothed = FloatArray(32)

        for (frameIdx in 0 until totalFrames) {
          val tSec = frameIdx.toFloat() / fps
          val timeMs = (tSec * 1000f).toLong()
          val sampleCenter = ((tSec * sr).toInt()).coerceIn(0, max(0, audioBuffer.frameCount - 1))
          val startS = max(0, sampleCenter - 512)
          for (k in 0 until 1024) {
            val sIdx = startS + k
            sliceBuf[k] =
              if (sIdx < audioBuffer.frameCount) 0.5f * (audioBuffer.left[sIdx] + audioBuffer.right[sIdx]) else 0f
          }
          val bands = AudioDspEngine.compute32BandSpectrum(sliceBuf, sr, 1024)
          for (b in 0 until 32) {
            smoothed[b] = smoothed[b] * 0.45f + bands[b] * 0.55f
          }

          val canvas: Canvas = surface.lockCanvas(null)
          try {
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

            val artSize = w * 0.34f
            val artLeft = (w - artSize) / 2f
            val artTop = h * 0.14f
            val artRect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize)
            val pulse = 1f + smoothed.take(8).average().toFloat() * 0.12f
            canvas.drawRoundRect(
              RectF(
                artRect.left - 10f * pulse,
                artRect.top - 10f * pulse,
                artRect.right + 10f * pulse,
                artRect.bottom + 10f * pulse,
              ),
              36f, 36f, glowPaint,
            )
            if (coverArt != null) {
              canvas.save()
              val clipPath = Path().apply { addRoundRect(artRect, 28f, 28f, Path.Direction.CW) }
              canvas.clipPath(clipPath)
              canvas.drawBitmap(coverArt, null, Rect(artRect.left.toInt(), artRect.top.toInt(), artRect.right.toInt(), artRect.bottom.toInt()), null)
              canvas.restore()
            } else {
              canvas.drawRoundRect(artRect, 28f, 28f, cardPaint)
              canvas.drawText("🎙️", w / 2f, artRect.centerY() + 24f, titlePaint)
            }

            canvas.drawText(style.title.take(38), w / 2f, artRect.bottom + h * 0.08f, titlePaint)
            canvas.drawText(style.subtitle.take(48), w / 2f, artRect.bottom + h * 0.125f, subPaint)

            val specAreaW = w * 0.82f
            val specLeft = (w - specAreaW) / 2f
            val specBaseY = h * 0.77f
            val maxBarH = h * 0.16f
            val barSlot = specAreaW / 32f
            val barW = barSlot * 0.68f
            for (b in 0 until 32) {
              val bh = max(10f, smoothed[b] * maxBarH)
              val bx = specLeft + b * barSlot
              barPaint.alpha = (160 + (smoothed[b] * 95f).toInt()).coerceIn(140, 255)
              canvas.drawRoundRect(RectF(bx, specBaseY - bh, bx + barW, specBaseY), 8f, 8f, barPaint)
            }

            val waveY = h * 0.84f
            val wavePath = Path()
            for (p in 0 until 64) {
              val idx = (p * 16).coerceAtMost(1023)
              val x = specLeft + (p / 63f) * specAreaW
              val y = waveY + sliceBuf[idx] * (h * 0.06f)
              if (p == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
            }
            canvas.drawPath(wavePath, wavePaint)

            if (style.includeSubtitles && subtitles.isNotEmpty()) {
              val cue = subtitles.firstOrNull { timeMs in it.startMs..it.endMs }
              if (cue != null && cue.text.isNotBlank()) {
                val layout =
                  StaticLayout.Builder.obtain(cue.text, 0, cue.text.length, captionPaint, (w * 0.84f).toInt())
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .build()
                canvas.save()
                canvas.translate(w * 0.08f, h * 0.90f - layout.height / 2f)
                layout.draw(canvas)
                canvas.restore()
              }
            }

            val curStr = String.format(Locale.US, "%02d:%02d", (timeMs / 1000) / 60, (timeMs / 1000) % 60)
            val totStr = String.format(Locale.US, "%02d:%02d", (audioBuffer.durationMs / 1000) / 60, (audioBuffer.durationMs / 1000) % 60)
            canvas.drawText("$curStr / $totStr", w / 2f, h * 0.96f, subPaint)
          } finally {
            surface.unlockCanvasAndPost(canvas)
          }
          drainVideo(false)
          if (frameIdx % 4 == 0) {
            onProgress(10 + ((frameIdx + 1) * 75) / totalFrames)
          }
        }
        drainVideo(true)
        runCatching {
          mx.stop()
          mx.release()
          muxer = null
        }
        runCatching {
          enc.stop()
          enc.release()
          videoEncoder = null
        }

        if (aacOk && tempAudioAac.exists()) {
          muxVideoAndAudioTracks(videoOnlyFile, tempAudioAac, outFile)
          videoOnlyFile.delete()
        } else {
          videoOnlyFile.copyTo(outFile, overwrite = true)
          videoOnlyFile.delete()
        }
        onProgress(100)
        outFile.exists() && outFile.length() > 0L
      } catch (_: Exception) {
        false
      } finally {
        tempAudioAac.delete()
        runCatching {
          videoEncoder?.stop()
          videoEncoder?.release()
        }
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
      }
    }

  private fun muxVideoAndAudioTracks(videoFile: File, audioFile: File, outFile: File) {
    val vExt = MediaExtractor()
    val aExt = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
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
      if (vFmt == null) return
      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val mv = muxer.addTrack(vFmt)
      val ma = if (aFmt != null) muxer.addTrack(aFmt) else -1
      muxer.start()

      val buf = ByteBuffer.allocateDirect(512 * 1024)
      val info = MediaCodec.BufferInfo()

      vExt.selectTrack(vIdx)
      while (true) {
        val size = vExt.readSampleData(buf, 0)
        if (size < 0) break
        info.offset = 0; info.size = size
        info.presentationTimeUs = vExt.sampleTime
        info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(vExt.sampleFlags)
        muxer.writeSampleData(mv, buf, info)
        vExt.advance()
      }

      if (ma >= 0 && aIdx >= 0) {
        aExt.selectTrack(aIdx)
        while (true) {
          val size = aExt.readSampleData(buf, 0)
          if (size < 0) break
          info.offset = 0; info.size = size
          info.presentationTimeUs = aExt.sampleTime
          info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(aExt.sampleFlags)
          muxer.writeSampleData(ma, buf, info)
          aExt.advance()
        }
      }
    } finally {
      runCatching { vExt.release() }
      runCatching { aExt.release() }
      runCatching {
        muxer?.stop()
        muxer?.release()
      }
    }
  }
}

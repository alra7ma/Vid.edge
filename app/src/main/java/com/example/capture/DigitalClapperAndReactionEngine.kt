package com.example.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import androidx.core.net.toUri
import com.example.editor.AspectRatioPreset
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AudioDspEngine
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.ContentCreationRenderEngine
import com.example.editor.automation.PersistedAutomationOutput
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Digital Clapperboard (1kHz Audio Sync Beep Generator) + Reaction Video PiP Combiner
 * + Multi-Take Scene Merger for Phase (10/14).
 */
object DigitalClapperAndReactionEngine {

  /**
   * Generates a crisp 1kHz sine burst PCM sample array (16-bit mono 44.1kHz) for Slate clapper sync.
   */
  fun synthesize1kHzClapPcm(sampleRate: Int = 44100, durationMs: Int = 110): ShortArray {
    val total = ((sampleRate * durationMs) / 1000).coerceIn(400, sampleRate)
    val pcm = ShortArray(total)
    val attack = (sampleRate * 0.004f).coerceAtLeast(1f)
    for (i in 0 until total) {
      val t = i.toFloat() / sampleRate
      val env =
        if (i < attack) i / attack
        else exp(-6.5f * ((i - attack) / max(1f, total - attack)))
      val sample = sin(2.0 * PI * 1000.0 * t) * env * 0.90
      pcm[i] = (sample * Short.MAX_VALUE).roundToInt().toShort()
    }
    return pcm
  }

  fun play1kHzSyncClapBeep() {
    val sr = 44100
    val pcm = synthesize1kHzClapPcm(sr, 110)
    runCatching {
      val track =
        AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_MEDIA)
              .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(sr)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setBufferSizeInBytes(pcm.size * 2)
          .setTransferMode(AudioTrack.MODE_STATIC)
          .build()
      track.write(pcm, 0, pcm.size)
      track.play()
      Thread {
        Thread.sleep(160L)
        runCatching { track.stop(); track.release() }
      }.start()
    }
  }

  /**
   * Merges a local source video with the user's front-camera reaction video & audio into one MP4.
   */
  suspend fun mergeReactionVideo(
    context: Context,
    sourceVideoUri: String,
    reactionCamUri: String,
    layoutMode: ReactionLayoutMode,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val srcProbe = AutomationOutputStorage.probeMediaUri(context, sourceVideoUri)
      val camProbe = AutomationOutputStorage.probeMediaUri(context, reactionCamUri)
      val durMs = min(max(srcProbe.durationMs, 3000L), max(camProbe.durationMs, 3000L)).coerceIn(2500L, 45_000L)

      val preset = if (layoutMode == ReactionLayoutMode.SPLIT_VERTICAL) AspectRatioPreset.RATIO_9_16 else AspectRatioPreset.RATIO_16_9
      val (w, h) = AutomationOutputStorage.resolveDimensions(preset, 1080)
      val fps = 20
      val totalFrames = ((durMs / 1000.0) * fps).roundToInt().coerceIn(20, 900)
      val sampleCount = min(totalFrames, 65)

      val retSrc = MediaMetadataRetriever()
      val retCam = MediaMetadataRetriever()
      val srcFrames = mutableListOf<Bitmap>()
      val camFrames = mutableListOf<Bitmap>()
      val tempDir = File(context.cacheDir, "capture_tmp").apply { mkdirs() }
      val vidOnly = File(tempDir, "react_v_${System.currentTimeMillis()}.mp4")
      val outFile = File(tempDir, "react_out_${System.currentTimeMillis()}.mp4")

      try {
        retSrc.setDataSource(context, sourceVideoUri.toUri())
        retCam.setDataSource(context, reactionCamUri.toUri())
        for (i in 0 until sampleCount) {
          onProgress(((i * 35) / sampleCount).coerceIn(5, 35), "تحضير إطارات ردة الفعل (${i + 1}/$sampleCount)...")
          val tsUs = ((durMs * i) / max(1, sampleCount - 1)) * 1000L
          val fS = retSrc.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val fC = retCam.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: run { fS.recycle(); continue }
          srcFrames += Bitmap.createScaledBitmap(fS, w, h, true).also { if (it !== fS) fS.recycle() }
          camFrames += Bitmap.createScaledBitmap(fC, w / 2 + 120, h / 2 + 120, true).also { if (it !== fC) fC.recycle() }
        }
        if (srcFrames.isEmpty() || camFrames.isEmpty()) return@withContext null

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5B95C.toInt(); style = Paint.Style.STROKE; strokeWidth = 6f }
        val ok =
          ContentCreationRenderEngine.encodeCanvasFramesToMp4(
            width = w,
            height = h,
            fps = fps,
            totalDurationMs = durMs,
            bitrateBps = 5_500_000,
            outFile = vidOnly,
            onProgress = { p -> onProgress(35 + (p * 52) / 100, "دمج الكاميرا مع الفيديو ($p%)...") },
          ) { canvas, idx, _ ->
            val sIdx = ((idx.toFloat() / max(1, totalFrames - 1)) * (srcFrames.size - 1)).roundToInt().coerceIn(0, srcFrames.lastIndex)
            val fS = srcFrames[sIdx]
            val fC = camFrames[min(sIdx, camFrames.lastIndex)]

            when (layoutMode) {
              ReactionLayoutMode.TOP_RIGHT_PIP, ReactionLayoutMode.BOTTOM_LEFT_PIP -> {
                drawCenterCrop(canvas, fS, RectF(0f, 0f, w.toFloat(), h.toFloat()))
                val pipW = w * 0.28f
                val pipH = pipW * 1.25f
                val margin = 28f
                val pipRect =
                  if (layoutMode == ReactionLayoutMode.TOP_RIGHT_PIP) {
                    RectF(w - pipW - margin, margin, w - margin, margin + pipH)
                  } else {
                    RectF(margin, h - pipH - margin, margin + pipW, h - margin)
                  }
                val path = Path().apply { addRoundRect(pipRect, 24f, 24f, Path.Direction.CW) }
                canvas.save()
                canvas.clipPath(path)
                drawCenterCrop(canvas, fC, pipRect)
                canvas.restore()
                canvas.drawRoundRect(pipRect, 24f, 24f, borderPaint)
              }
              ReactionLayoutMode.SIDE_BY_SIDE -> {
                drawCenterCrop(canvas, fS, RectF(0f, 0f, w / 2f - 4f, h.toFloat()))
                drawCenterCrop(canvas, fC, RectF(w / 2f + 4f, 0f, w.toFloat(), h.toFloat()))
              }
              ReactionLayoutMode.SPLIT_VERTICAL -> {
                drawCenterCrop(canvas, fS, RectF(0f, 0f, w.toFloat(), h / 2f - 4f))
                drawCenterCrop(canvas, fC, RectF(0f, h / 2f + 4f, w.toFloat(), h.toFloat()))
              }
            }
          }
        if (!ok) return@withContext null

        onProgress(88, "دمج صوت المتحدث مع صوت الفيديو الأصلي...")
        val maxSec = (durMs / 1000).toInt().coerceIn(3, 60)
        val pcmSrc = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, sourceVideoUri.toUri(), 44100, maxSeconds = maxSec)
        val pcmCam = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, reactionCamUri.toUri(), 44100, maxSeconds = maxSec)
        val mixedPcm =
          when {
            pcmCam != null && pcmSrc != null -> AudioDspEngine.mixWithAutoDucking(voice = pcmCam, music = pcmSrc, duckAmount = 0.65f)
            pcmCam != null -> pcmCam
            else -> pcmSrc
          }

        val muxed =
          if (mixedPcm != null) {
            val tmpAac = File(tempDir, "react_a_${System.currentTimeMillis()}.m4a")
            val enc = AndroidAudioCodecBridge.encodePcmToAacM4a(mixedPcm, 128, tmpAac)
            val m = enc && ContentCreationRenderEngine.muxVideoAndAudioFiles(vidOnly, tmpAac, outFile)
            tmpAac.delete()
            m
          } else false

        onProgress(100, "تم إنتاج فيديو ردة الفعل بنجاح")
        AutomationOutputStorage.persistVideoOutput(
          context,
          if (muxed) outFile else vidOnly,
          "reaction_video_${System.currentTimeMillis()}.mp4",
          "video/mp4",
          saveFolderUriString,
        )
      } finally {
        srcFrames.forEach { it.recycle() }
        camFrames.forEach { it.recycle() }
        vidOnly.delete()
        outFile.delete()
        runCatching { retSrc.release() }
        runCatching { retCam.release() }
      }
    }

  /**
   * Concatenates multiple recorded Teleprompter scene takes sequentially into one MP4 cleanly.
   */
  suspend fun concatenateSceneTakes(
    context: Context,
    takeUriStrings: List<String>,
    title: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      if (takeUriStrings.isEmpty()) return@withContext null
      if (takeUriStrings.size == 1) {
        val tmp = AutomationOutputStorage.copyUriToTempFile(context, takeUriStrings.first(), "scene1", "mp4")
          ?: return@withContext null
        val out = AutomationOutputStorage.persistVideoOutput(context, tmp, "${AutomationOutputStorage.sanitizeFileName(title, "teleprompter")}.mp4", "video/mp4", saveFolderUriString)
        tmp.delete()
        return@withContext out
      }

      val tempDir = File(context.cacheDir, "capture_tmp").apply { mkdirs() }
      val mergedFile = File(tempDir, "merged_scenes_${System.currentTimeMillis()}.mp4")
      var muxer: MediaMuxer? = null

      try {
        muxer = MediaMuxer(mergedFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val firstExt = MediaExtractor()
        firstExt.setDataSource(context, takeUriStrings.first().toUri(), null)
        var vFmt: MediaFormat? = null
        var aFmt: MediaFormat? = null
        for (t in 0 until firstExt.trackCount) {
          val f = firstExt.getTrackFormat(t)
          val m = f.getString(MediaFormat.KEY_MIME) ?: continue
          if (m.startsWith("video/") && vFmt == null) vFmt = f
          else if (m.startsWith("audio/") && aFmt == null) aFmt = f
        }
        firstExt.release()
        if (vFmt == null) return@withContext null

        val dstV = muxer.addTrack(vFmt)
        val dstA = aFmt?.let { muxer.addTrack(it) } ?: -1
        muxer.start()

        val buf = ByteBuffer.allocateDirect(2 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var videoPtsOffset = 0L
        var audioPtsOffset = 0L

        takeUriStrings.forEachIndexed { idx, uriStr ->
          onProgress(((idx * 90) / takeUriStrings.size).coerceIn(5, 90), "دمج المشهد ${idx + 1}/${takeUriStrings.size}...")
          val ext = MediaExtractor()
          try {
            ext.setDataSource(context, uriStr.toUri(), null)
            var srcV = -1
            var srcA = -1
            for (i in 0 until ext.trackCount) {
              val m = ext.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
              if (m.startsWith("video/") && srcV < 0) srcV = i
              else if (m.startsWith("audio/") && srcA < 0) srcA = i
            }
            var maxV = 0L
            var maxA = 0L
            if (srcV >= 0) {
              ext.selectTrack(srcV)
              while (true) {
                val sz = ext.readSampleData(buf, 0)
                if (sz < 0) break
                val pts = ext.sampleTime.coerceAtLeast(0L)
                info.offset = 0; info.size = sz
                info.presentationTimeUs = videoPtsOffset + pts
                info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
                muxer.writeSampleData(dstV, buf, info)
                maxV = max(maxV, pts)
                if (!ext.advance()) break
              }
              ext.unselectTrack(srcV)
            }
            if (srcA >= 0 && dstA >= 0) {
              ext.selectTrack(srcA)
              ext.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
              while (true) {
                val sz = ext.readSampleData(buf, 0)
                if (sz < 0) break
                val pts = ext.sampleTime.coerceAtLeast(0L)
                info.offset = 0; info.size = sz
                info.presentationTimeUs = audioPtsOffset + pts
                info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
                muxer.writeSampleData(dstA, buf, info)
                maxA = max(maxA, pts)
                if (!ext.advance()) break
              }
            }
            val step = max(maxV, maxA) + 33_333L
            videoPtsOffset += step
            audioPtsOffset += step
          } finally {
            runCatching { ext.release() }
          }
        }

        runCatching { muxer.stop(); muxer.release() }
        muxer = null
        val safeName = AutomationOutputStorage.sanitizeFileName(title, "teleprompter_scenes")
        onProgress(100, "تم دمج ${takeUriStrings.size} مشاهد بنجاح")
        AutomationOutputStorage.persistVideoOutput(context, mergedFile, "${safeName}_merged.mp4", "video/mp4", saveFolderUriString)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { muxer?.stop(); muxer?.release() }
        mergedFile.delete()
      }
    }

  private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF) {
    val s = max(dst.width() / bmp.width.coerceAtLeast(1), dst.height() / bmp.height.coerceAtLeast(1))
    val dw = bmp.width * s
    val dh = bmp.height * s
    val l = dst.centerX() - dw / 2f
    val t = dst.centerY() - dh / 2f
    canvas.save()
    canvas.clipRect(dst)
    canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), Paint(Paint.FILTER_BITMAP_FLAG))
    canvas.restore()
  }
}

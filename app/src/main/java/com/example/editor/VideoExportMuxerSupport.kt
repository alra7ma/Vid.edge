package com.example.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Low-level Transformer runner, lossless MediaMuxer fast-trim, reverse/boomerang encoder,
 * and output persistence helpers for [VideoTransformerEngine].
 */
@OptIn(UnstableApi::class)
internal object VideoExportMuxerSupport {

  suspend fun runTransformerSingleFile(
    context: Context,
    composition: Composition,
    outputFile: File,
    onProgress: (Int) -> Unit,
  ): Boolean =
    withContext(Dispatchers.Main) {
      val deferred = CompletableDeferred<Boolean>()
      val transformer =
        Transformer.Builder(context)
          .addListener(
            object : Transformer.Listener {
              override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                deferred.complete(true)
              }

              override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException,
              ) {
                deferred.complete(false)
              }
            }
          )
          .build()

      transformer.start(composition, outputFile.absolutePath)

      val holder = ProgressHolder()
      val poller =
        launch {
          while (!deferred.isCompleted && isActive) {
            val state = transformer.getProgress(holder)
            if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
              onProgress(holder.progress.coerceIn(0, 99))
            }
            delay(200L)
          }
        }

      val result = deferred.await()
      poller.cancel()
      result
    }

  suspend fun exportLosslessFastTrim(
    context: Context,
    project: TimelineProjectState,
    outFile: File,
    onProgress: (Int, String) -> Unit,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val mainClips = project.clips.filter { it.trackType == TrackType.MAIN_VIDEO }.sortedBy { it.timelineStartMs }
      if (mainClips.isEmpty()) return@withContext false

      var muxer: MediaMuxer? = null
      try {
        val firstExtractor = MediaExtractor()
        firstExtractor.setDataSource(context, mainClips.first().sourceUri.toUri(), null)

        var firstVideoIdx = -1
        var firstAudioIdx = -1
        var videoFormat: MediaFormat? = null
        var audioFormat: MediaFormat? = null

        for (i in 0 until firstExtractor.trackCount) {
          val fmt = firstExtractor.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
          if (firstVideoIdx < 0 && mime.startsWith("video/")) {
            firstVideoIdx = i
            videoFormat = fmt
          } else if (firstAudioIdx < 0 && mime.startsWith("audio/")) {
            firstAudioIdx = i
            audioFormat = fmt
          }
        }
        firstExtractor.release()
        if (videoFormat == null) return@withContext false

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val muxVideoTrack = muxer.addTrack(videoFormat)
        val muxAudioTrack = if (audioFormat != null) muxer.addTrack(audioFormat) else -1
        muxer.start()

        val buffer = ByteBuffer.allocateDirect(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var videoPtsOffsetUs = 0L
        var audioPtsOffsetUs = 0L

        for ((clipIdx, clip) in mainClips.withIndex()) {
          val extractor = MediaExtractor()
          try {
            extractor.setDataSource(context, clip.sourceUri.toUri(), null)
            var vIdx = -1
            var aIdx = -1
            for (i in 0 until extractor.trackCount) {
              val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
              if (vIdx < 0 && mime.startsWith("video/")) vIdx = i
              else if (aIdx < 0 && mime.startsWith("audio/")) aIdx = i
            }
            if (vIdx < 0) return@withContext false

            val startUs = clip.trimStartMs.coerceAtLeast(0L) * 1000L
            val endUs = clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L) * 1000L

            var maxClipVideoDurUs = 0L
            extractor.selectTrack(vIdx)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var firstSampleV = -1L
            while (true) {
              val size = extractor.readSampleData(buffer, 0)
              if (size < 0) break
              val pts = extractor.sampleTime
              if (pts > endUs) break
              if (pts >= startUs || (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                if (firstSampleV < 0L) firstSampleV = pts
                val relPts = (pts - firstSampleV).coerceAtLeast(0L)
                maxClipVideoDurUs = maxOf(maxClipVideoDurUs, relPts)
                info.offset = 0
                info.size = size
                info.presentationTimeUs = videoPtsOffsetUs + relPts
                info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                muxer.writeSampleData(muxVideoTrack, buffer, info)
              }
              extractor.advance()
            }
            extractor.unselectTrack(vIdx)

            var maxClipAudioDurUs = 0L
            if (aIdx >= 0 && muxAudioTrack >= 0) {
              extractor.selectTrack(aIdx)
              extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
              var firstSampleA = -1L
              while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val pts = extractor.sampleTime
                if (pts > endUs) break
                if (pts >= startUs) {
                  if (firstSampleA < 0L) firstSampleA = pts
                  val relPts = (pts - firstSampleA).coerceAtLeast(0L)
                  maxClipAudioDurUs = maxOf(maxClipAudioDurUs, relPts)
                  info.offset = 0
                  info.size = size
                  info.presentationTimeUs = audioPtsOffsetUs + relPts
                  info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                  muxer.writeSampleData(muxAudioTrack, buffer, info)
                }
                extractor.advance()
              }
            }

            val advanceUs = maxOf(maxClipVideoDurUs + 33_333L, 100_000L)
            videoPtsOffsetUs += advanceUs
            audioPtsOffsetUs += maxOf(maxClipAudioDurUs + 21_333L, advanceUs)

            val pct = 15 + ((clipIdx + 1) * 75) / mainClips.size
            onProgress(pct, "قص سريع بدون إعادة ترميز (${clipIdx + 1}/${mainClips.size})...")
          } finally {
            runCatching { extractor.release() }
          }
        }
        true
      } catch (_: Exception) {
        false
      } finally {
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
      }
    }

  suspend fun buildReversedOrBoomerangMp4(
    context: Context,
    clip: TimelineClip,
    boomerang: Boolean,
    onProgress: (Int) -> Unit = {},
  ): File? =
    withContext(Dispatchers.IO) {
      val revDir = File(context.cacheDir, "reversed_clips").apply { mkdirs() }
      val outFile = File(revDir, "rev_${clip.id.take(12)}_${if (boomerang) "boom" else "rev"}.mp4")
      val retriever = MediaMetadataRetriever()
      var encoder: MediaCodec? = null
      var muxer: MediaMuxer? = null

      try {
        retriever.setDataSource(context, clip.activePlaybackUri.toUri())
        val rawW =
          (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            ?: clip.sourceWidth).coerceAtLeast(320)
        val rawH =
          (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            ?: clip.sourceHeight).coerceAtLeast(240)

        val scale = if (maxOf(rawW, rawH) > 1280) 1280f / maxOf(rawW, rawH).toFloat() else 1f
        val encW = (((rawW * scale).roundToInt()) and 0xFFFE).coerceIn(320, 1280)
        val encH = (((rawH * scale).roundToInt()) and 0xFFFE).coerceIn(240, 1280)

        val fps = 24
        val startMs = clip.trimStartMs.coerceAtLeast(0L)
        val endMs = clip.trimEndMs.coerceAtLeast(startMs + 400L)
        val spanMs = (endMs - startMs).coerceAtMost(20_000L)
        val frameCount = ((spanMs / 1000.0) * fps).roundToInt().coerceIn(8, 240)
        val stepUs = (spanMs * 1000L) / frameCount

        val timestampsUs =
          if (boomerang) {
            val fwd = (0 until frameCount).map { i -> startMs * 1000L + i * stepUs }
            val bwd = fwd.reversed().drop(1)
            fwd + bwd
          } else {
            ((frameCount - 1) downTo 0).map { i -> startMs * 1000L + i * stepUs }
          }

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
          setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
          setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
          setInteger(MediaFormat.KEY_FRAME_RATE, fps)
          setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        fun drainEncoder(endOfStream: Boolean) {
          if (endOfStream) encoder.signalEndOfInputStream()
          var eosWait = 0
          while (true) {
            val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            when {
              outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                if (!endOfStream || ++eosWait >= 120) break
              }
              outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                if (!muxerStarted) {
                  trackIndex = muxer.addTrack(encoder.outputFormat)
                  muxer.start()
                  muxerStarted = true
                }
              }
              outIdx >= 0 -> {
                eosWait = 0
                val outBuf = encoder.getOutputBuffer(outIdx)
                if (outBuf != null && bufferInfo.size > 0 && muxerStarted) {
                  if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    outBuf.position(bufferInfo.offset)
                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                  }
                }
                encoder.releaseOutputBuffer(outIdx, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
              }
              else -> if (!endOfStream || ++eosWait >= 120) break
            }
          }
        }

        val dstRect = Rect(0, 0, encW, encH)
        for ((idx, srcUs) in timestampsUs.withIndex()) {
          val bmp: Bitmap? =
            retriever.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          if (bmp != null) {
            val canvas: Canvas = inputSurface.lockCanvas(null)
            try {
              canvas.drawBitmap(bmp, null, dstRect, null)
            } finally {
              inputSurface.unlockCanvasAndPost(canvas)
            }
            bmp.recycle()
          }
          drainEncoder(false)
          if (idx % 4 == 0) {
            onProgress(((idx + 1) * 100) / timestampsUs.size.coerceAtLeast(1))
          }
        }
        drainEncoder(true)
        onProgress(100)
        if (outFile.exists() && outFile.length() > 0L) outFile else null
      } catch (_: Exception) {
        outFile.delete()
        null
      } finally {
        runCatching { retriever.release() }
        runCatching {
          encoder?.stop()
          encoder?.release()
        }
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
      }
    }

  suspend fun persistOutputFile(
    context: Context,
    sourceTempFile: File,
    fileName: String,
    saveFolderUriString: String?,
  ): VideoExportResult? {
    val persisted =
      com.example.editor.automation.AutomationOutputStorage.persistVideoOutput(
        context = context,
        sourceTempFile = sourceTempFile,
        fileName = fileName,
        mimeType = "video/mp4",
        saveFolderUriString = saveFolderUriString,
        keepCacheCopy = false,
        outputSubfolder = "المونتاج",
      ) ?: return null
    return VideoExportResult(
      outputUriString = persisted.outputUriString,
      displayName = persisted.displayName,
      sizeBytes = persisted.sizeBytes,
    )
  }
}

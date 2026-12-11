package com.example.editor.automation

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.editor.AspectRatioPreset
import com.example.editor.audio.AndroidAudioCodecBridge
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Folder-wide Auto Highlight Reel analyzer & Media3 Transformer compiler:
 * - Scans SAF DocumentTree folders for videos
 * - Scores candidate highlight timestamps by visual contrast, color richness & frame-to-frame motion delta
 * - Aligns highlight cuts to musical beat peaks when audio is attached
 * - Composites & exports finished Highlight Reel MP4
 */
@OptIn(UnstableApi::class)
object HighlightAndFolderReelEngine {

  suspend fun scanFolderForVideos(
    context: Context,
    folderTreeUri: Uri,
    maxVideos: Int = 24,
  ): List<Pair<String, String>> =
    withContext(Dispatchers.IO) {
      val root = runCatching { DocumentFile.fromTreeUri(context, folderTreeUri) }.getOrNull() ?: return@withContext emptyList()
      val videos = mutableListOf<Pair<String, String>>()
      fun walk(dir: DocumentFile, depth: Int) {
        if (depth > 2 || videos.size >= maxVideos) return
        for (child in dir.listFiles()) {
          if (videos.size >= maxVideos) break
          if (child.isDirectory) {
            walk(child, depth + 1)
          } else if (child.isFile) {
            val mime = child.type.orEmpty()
            val name = child.name.orEmpty()
            val isVid =
              mime.startsWith("video/") ||
                name.endsWith(".mp4", true) ||
                name.endsWith(".mov", true) ||
                name.endsWith(".mkv", true) ||
                name.endsWith(".webm", true)
            if (isVid) {
              videos += child.uri.toString() to name.ifBlank { "video_${videos.size + 1}.mp4" }
            }
          }
        }
      }
      walk(root, 0)
      videos
    }

  suspend fun analyzeHighlightCandidates(
    context: Context,
    videoUris: List<Pair<String, String>>,
    segmentMs: Long = 2200L,
    targetTotalSec: Int = 20,
    onProgress: (Int, String) -> Unit = { _, _ -> },
  ): List<HighlightCandidateClip> =
    withContext(Dispatchers.IO) {
      if (videoUris.isEmpty()) return@withContext emptyList()
      val maxClipsNeeded = ((targetTotalSec * 1000L) / segmentMs.coerceAtLeast(1000L)).toInt().coerceIn(2, 16)
      val candidates = mutableListOf<HighlightCandidateClip>()

      videoUris.forEachIndexed { idx, (uriStr, name) ->
        onProgress(((idx + 1) * 100) / videoUris.size, "تحليل أبرز اللقطات (${idx + 1}/${videoUris.size})...")
        val retriever = MediaMetadataRetriever()
        try {
          retriever.setDataSource(context, uriStr.toUri())
          val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
          if (durMs >= 1000L) {
            val samplePoints = listOf(0.18f, 0.42f, 0.68f, 0.85f)
            var bestTimeMs = (durMs * 0.25f).toLong()
            var bestScore = -1f
            var prevBmp: Bitmap? = null

            for (frac in samplePoints) {
              val tMs = (durMs * frac).toLong().coerceIn(0L, max(0L, durMs - 500L))
              val raw = retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
              if (raw != null) {
                val scaled = Bitmap.createScaledBitmap(raw, 48, 48, true)
                if (scaled !== raw) raw.recycle()
                val score = scoreBitmapInterest(scaled, prevBmp)
                if (score > bestScore) {
                  bestScore = score
                  bestTimeMs = tMs
                }
                prevBmp?.recycle()
                prevBmp = scaled
              }
            }
            prevBmp?.recycle()

            val halfSeg = segmentMs / 2L
            val startMs = (bestTimeMs - halfSeg).coerceIn(0L, max(0L, durMs - segmentMs))
            val endMs = min(durMs, startMs + segmentMs.coerceAtLeast(1200L))
            if (endMs > startMs + 400L) {
              candidates +=
                HighlightCandidateClip(
                  sourceUriString = uriStr,
                  displayName = name,
                  totalDurationMs = durMs,
                  highlightStartMs = startMs,
                  highlightEndMs = endMs,
                  visualScore = bestScore.coerceAtLeast(0.1f),
                )
            }
          }
        } catch (_: Exception) {
        } finally {
          runCatching { retriever.release() }
        }
      }

      candidates.sortedByDescending { it.visualScore }.take(maxClipsNeeded)
    }

  private fun scoreBitmapInterest(current: Bitmap, previous: Bitmap?): Float {
    val w = current.width
    val h = current.height
    val pixels = IntArray(w * h)
    current.getPixels(pixels, 0, w, 0, 0, w, h)

    var sumL = 0f
    var sumEdge = 0f
    var sumSat = 0f
    for (y in 0 until h) {
      for (x in 0 until w) {
        val c = pixels[y * w + x]
        val r = ((c ushr 16) and 0xFF) / 255f
        val g = ((c ushr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        val luma = 0.299f * r + 0.587f * g + 0.114f * b
        sumL += luma
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        sumSat += (maxC - minC)
        if (x > 0) {
          val pc = pixels[y * w + (x - 1)]
          val pr = ((pc ushr 16) and 0xFF) / 255f
          val pg = ((pc ushr 8) and 0xFF) / 255f
          val pb = (pc and 0xFF) / 255f
          val pl = 0.299f * pr + 0.587f * pg + 0.114f * pb
          sumEdge += abs(luma - pl)
        }
      }
    }

    var motion = 0f
    if (previous != null && previous.width == w && previous.height == h) {
      val prevPx = IntArray(w * h)
      previous.getPixels(prevPx, 0, w, 0, 0, w, h)
      var diffSum = 0f
      for (i in pixels.indices) {
        val c1 = pixels[i]
        val c2 = prevPx[i]
        diffSum +=
          (abs(((c1 ushr 16) and 0xFF) - ((c2 ushr 16) and 0xFF)) +
            abs(((c1 ushr 8) and 0xFF) - ((c2 ushr 8) and 0xFF)) +
            abs((c1 and 0xFF) - (c2 and 0xFF))) / (255f * 3f)
      }
      motion = diffSum / pixels.size
    }

    val avgLuma = sumL / pixels.size
    val exposurePenalty = if (avgLuma < 0.08f || avgLuma > 0.94f) 0.45f else 1.0f
    val sharpness = sumEdge / pixels.size
    val color = sumSat / pixels.size
    return ((sharpness * 2.4f) + (color * 1.1f) + (motion * 1.8f)) * exposurePenalty
  }

  suspend fun exportAutoHighlightReel(
    context: Context,
    candidates: List<HighlightCandidateClip>,
    config: HighlightReelConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? {
    if (candidates.isEmpty()) return null
    onProgress(5, "تهيئة مقاطع الملخص التلقائي...")

    // Optional Beat Sync adjustment on clip segment durations
    var beatDurations: List<Long>? = null
    if (config.audioUriString.isNotBlank() && config.beatSyncWithAudio) {
      val pcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, config.audioUriString.toUri(), 44100, maxSeconds = 120)
      if (pcm != null) {
        val analysis = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(pcm)
        beatDurations =
          AutomationMathAndAnalysisEngine.computeBeatSyncedSlideDurations(
            slideCount = candidates.size,
            beatsMs = analysis.beatTimestampsMs,
            fallbackSlideMs = config.clipSegmentMs,
            minSlideMs = 900L,
            maxSlideMs = 3600L,
          )
      }
    }

    val ratio =
      if (config.aspectRatio == AspectRatioPreset.FREE) 9f / 16f
      else config.aspectRatio.widthRatio / config.aspectRatio.heightRatio.coerceAtLeast(0.1f)

    val videoEffects =
      listOf<Effect>(
        Presentation.createForAspectRatio(ratio, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
        Presentation.createForHeight(1080),
      )

    val hasCustomAudio = config.audioUriString.isNotBlank()
    val mainItems =
      candidates.mapIndexed { idx, clip ->
        val desiredDur = beatDurations?.getOrNull(idx) ?: (clip.highlightEndMs - clip.highlightStartMs)
        val endMs = min(clip.totalDurationMs, clip.highlightStartMs + desiredDur.coerceAtLeast(600L))
        val mediaItem =
          MediaItem.Builder()
            .setUri(clip.sourceUriString.toUri())
            .setClippingConfiguration(
              MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.highlightStartMs)
                .setEndPositionMs(endMs.coerceAtLeast(clip.highlightStartMs + 400L))
                .build()
            )
            .build()
        EditedMediaItem.Builder(mediaItem)
          .setRemoveAudio(hasCustomAudio)
          .setEffects(Effects(emptyList(), videoEffects))
          .build()
      }

    val sequences = mutableListOf(EditedMediaItemSequence(mainItems))
    val totalReelDurMs =
      candidates.mapIndexed { idx, clip ->
        val desired = beatDurations?.getOrNull(idx) ?: (clip.highlightEndMs - clip.highlightStartMs)
        min(clip.totalDurationMs, clip.highlightStartMs + desired) - clip.highlightStartMs
      }.sum().coerceAtLeast(2000L)

    if (hasCustomAudio) {
      val audioItem =
        MediaItem.Builder()
          .setUri(config.audioUriString.toUri())
          .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
              .setStartPositionMs(0L)
              .setEndPositionMs(totalReelDurMs)
              .build()
          )
          .build()
      sequences +=
        EditedMediaItemSequence(
          listOf(
            EditedMediaItem.Builder(audioItem)
              .setRemoveVideo(true)
              .build()
          )
        )
    }

    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val outFile = File(tempDir, "highlight_${System.currentTimeMillis()}.mp4")
    val composition = Composition.Builder(sequences).build()

    val ok =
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
        transformer.start(composition, outFile.absolutePath)
        val holder = ProgressHolder()
        val poller =
          launch {
            while (!deferred.isCompleted && isActive) {
              if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                onProgress(10 + (holder.progress * 85) / 100, "دمج وتصدير الملخص التلقائي (${holder.progress}%)...")
              }
              delay(220L)
            }
          }
        val res = deferred.await()
        poller.cancel()
        res
      }

    return try {
      if (!ok || !outFile.exists() || outFile.length() == 0L) null
      else {
        val name = "${AutomationOutputStorage.sanitizeFileName(config.title, "highlight_reel")}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, name, "video/mp4", saveFolderUriString)
        onProgress(100, "تم إنتاج الملخص التلقائي بنجاح")
        persisted
      }
    } finally {
      outFile.delete()
    }
  }
}

package com.example.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.net.toUri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * On-device Local Computer Vision Engine powered by Google ML Kit:
 * 1. Face Detection & Clustering across frames (for Auto Privacy Blur with user face exclusion)
 * 2. Object Detection & Tracking across frames (for attaching Blur / Arrow / Label to moving objects)
 * 3. Smart Face-Centered Auto Reframe (16:9 -> 9:16 horizontal pan track)
 * 4. Best Smiling Frame Picker (returns top smiling timestamps & high-res JPEG captures)
 */
object MlKitVisionEngine {

  private suspend fun <T> Task<T>.awaitResult(): T =
    suspendCancellableCoroutine { cont ->
      addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
      }
      addOnFailureListener { exc ->
        if (cont.isActive) cont.resumeWithException(exc)
      }
      addOnCanceledListener {
        cont.cancel()
      }
    }

  suspend fun scanFacesAcrossClip(
    context: Context,
    clip: TimelineClip,
    sampleCount: Int = 14,
  ): List<TrackedFaceCluster> =
    withContext(Dispatchers.IO) {
      if (clip.isProceduralGenerator) return@withContext emptyList()
      val options =
        FaceDetectorOptions.Builder()
          .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
          .enableTracking()
          .build()
      val detector = FaceDetection.getClient(options)
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, clip.activePlaybackUri.toUri())
        val startMs = clip.trimStartMs.coerceAtLeast(0L)
        val endMs = clip.trimEndMs.coerceAtLeast(startMs + 400L)
        val span = (endMs - startMs).coerceAtLeast(400L)
        val steps = if (clip.isFreezeFrame) 1 else sampleCount.coerceIn(4, 24)

        val clusters = mutableListOf<MutableCluster>()
        for (i in 0 until steps) {
          val localMs =
            if (steps == 1) 0L
            else (span * i) / (steps - 1).coerceAtLeast(1)
          val srcUs = (startMs + localMs) * 1000L
          val bmp = retriever.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val w = bmp.width.coerceAtLeast(1).toFloat()
          val h = bmp.height.coerceAtLeast(1).toFloat()
          val image = InputImage.fromBitmap(bmp, 0)
          val faces = runCatching { detector.process(image).awaitResult() }.getOrDefault(emptyList())
          bmp.recycle()

          for (face in faces) {
            val box = face.boundingBox
            val cx = (box.exactCenterX() / w).coerceIn(0f, 1f)
            val cy = (box.exactCenterY() / h).coerceIn(0f, 1f)
            val wn = (box.width() / w).coerceIn(0.04f, 0.75f)
            val hn = (box.height() / h).coerceIn(0.04f, 0.75f)
            val sample = TimedNormalizedBox(localMs, cx, cy, wn, hn)

            val trackId = face.trackingId
            val existing =
              clusters.firstOrNull { c ->
                (trackId != null && c.mlKitTrackingId == trackId) ||
                  hypot((c.lastCenterX - cx).toDouble(), (c.lastCenterY - cy).toDouble()) < 0.16
              }
            if (existing != null) {
              existing.detections += sample
              existing.lastCenterX = cx
              existing.lastCenterY = cy
            } else {
              clusters +=
                MutableCluster(
                  clusterId = clusters.size + 1,
                  mlKitTrackingId = trackId,
                  lastCenterX = cx,
                  lastCenterY = cy,
                  sampleWidth = wn,
                  sampleHeight = hn,
                  detections = mutableListOf(sample),
                )
            }
          }
        }

        clusters.map { c ->
          val first = c.detections.first()
          TrackedFaceCluster(
            clusterId = c.clusterId,
            labelAr = "وجه #${c.clusterId}",
            sampleCenterX = first.centerX,
            sampleCenterY = first.centerY,
            sampleWidthNorm = c.sampleWidth,
            sampleHeightNorm = c.sampleHeight,
            excludedFromBlur = false,
            detections = c.detections.sortedBy { it.timeMs },
          )
        }
      } catch (_: Exception) {
        emptyList()
      } finally {
        runCatching { detector.close() }
        runCatching { retriever.release() }
      }
    }

  suspend fun trackObjectsAcrossClip(
    context: Context,
    clip: TimelineClip,
    sampleCount: Int = 14,
  ): List<TrackedObjectPath> =
    withContext(Dispatchers.IO) {
      if (clip.isProceduralGenerator || clip.isFreezeFrame) return@withContext emptyList()
      val options =
        ObjectDetectorOptions.Builder()
          .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
          .enableMultipleObjects()
          .enableClassification()
          .build()
      val detector = ObjectDetection.getClient(options)
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, clip.activePlaybackUri.toUri())
        val startMs = clip.trimStartMs.coerceAtLeast(0L)
        val endMs = clip.trimEndMs.coerceAtLeast(startMs + 400L)
        val span = (endMs - startMs).coerceAtLeast(400L)
        val steps = sampleCount.coerceIn(5, 24)

        val tracks = mutableMapOf<Int, MutableObjectTrack>()
        var syntheticId = 100

        for (i in 0 until steps) {
          val localMs = (span * i) / (steps - 1).coerceAtLeast(1)
          val bmp = retriever.getFrameAtTime((startMs + localMs) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: continue
          val w = bmp.width.coerceAtLeast(1).toFloat()
          val h = bmp.height.coerceAtLeast(1).toFloat()
          val image = InputImage.fromBitmap(bmp, 0)
          val objs = runCatching { detector.process(image).awaitResult() }.getOrDefault(emptyList())
          bmp.recycle()

          for (obj in objs) {
            val box = obj.boundingBox
            val cx = (box.exactCenterX() / w).coerceIn(0f, 1f)
            val cy = (box.exactCenterY() / h).coerceIn(0f, 1f)
            val wn = (box.width() / w).coerceIn(0.05f, 0.85f)
            val hn = (box.height() / h).coerceIn(0.05f, 0.85f)
            val sample = TimedNormalizedBox(localMs, cx, cy, wn, hn)

            val rawId = obj.trackingId ?: syntheticId++
            val labelText =
              obj.labels.firstOrNull()?.text?.takeIf { it.isNotBlank() }?.let { translateObjectCategory(it) }
                ?: "جسم #${tracks.size + 1}"
            val entry =
              tracks.getOrPut(rawId) {
                MutableObjectTrack(rawId, labelText, mutableListOf())
              }
            entry.samples += sample
          }
        }

        tracks.values
          .filter { it.samples.isNotEmpty() }
          .take(4)
          .mapIndexed { idx, t ->
            TrackedObjectPath(
              trackingId = t.id,
              labelAr = t.labelAr,
              attachMode = if (idx == 0) ObjectAttachMode.ARROW_TAG else ObjectAttachMode.TEXT_LABEL,
              customLabelText = t.labelAr,
              samples = t.samples.sortedBy { it.timeMs },
            )
          }
      } catch (_: Exception) {
        emptyList()
      } finally {
        runCatching { detector.close() }
        runCatching { retriever.release() }
      }
    }

  suspend fun analyzeAutoReframeCenters(
    context: Context,
    clip: TimelineClip,
    sampleCount: Int = 14,
  ): AutoReframeConfig {
    val faces =
      if (clip.attributes.trackedFaces.isNotEmpty()) clip.attributes.trackedFaces
      else scanFacesAcrossClip(context, clip, sampleCount)
    if (faces.isEmpty()) {
      return AutoReframeConfig(
        enabled = true,
        samples = listOf(ReframeSample(0L, 0.5f)),
      )
    }

    // Group detections across all faces by timestamp bucket and pick largest/dominant speaker face
    val primaryCluster = faces.maxByOrNull { it.detections.size } ?: faces.first()
    val reframeSamples =
      primaryCluster.detections
        .sortedBy { it.timeMs }
        .map { d -> ReframeSample(timeMs = d.timeMs, centerXNorm = d.centerX.coerceIn(0.18f, 0.82f)) }
    return AutoReframeConfig(
      enabled = true,
      samples = reframeSamples,
    )
  }

  suspend fun findBestSmilingFrames(
    context: Context,
    clip: TimelineClip,
    sampleCount: Int = 12,
  ): List<SmilingFrameCandidate> =
    withContext(Dispatchers.IO) {
      if (clip.isProceduralGenerator || clip.isFreezeFrame) return@withContext emptyList()
      val options =
        FaceDetectorOptions.Builder()
          .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
          .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
          .build()
      val detector = FaceDetection.getClient(options)
      val retriever = MediaMetadataRetriever()
      val outDir = File(context.cacheDir, "smile_picks").apply { mkdirs() }
      try {
        retriever.setDataSource(context, clip.activePlaybackUri.toUri())
        val startMs = clip.trimStartMs.coerceAtLeast(0L)
        val endMs = clip.trimEndMs.coerceAtLeast(startMs + 400L)
        val span = (endMs - startMs).coerceAtLeast(400L)
        val steps = sampleCount.coerceIn(6, 20)

        data class ScoredFrame(val tsMs: Long, val score: Float, val bmp: Bitmap)
        val scored = mutableListOf<ScoredFrame>()

        for (i in 0 until steps) {
          val localMs = (span * i) / (steps - 1).coerceAtLeast(1)
          val srcMs = startMs + localMs
          val bmp = retriever.getFrameAtTime(srcMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val image = InputImage.fromBitmap(bmp, 0)
          val faces = runCatching { detector.process(image).awaitResult() }.getOrDefault(emptyList())
          val maxSmile =
            faces.mapNotNull { f ->
              val sm = f.smilingProbability ?: return@mapNotNull null
              val eyeBonus = ((f.leftEyeOpenProbability ?: 0.8f) + (f.rightEyeOpenProbability ?: 0.8f)) * 0.1f
              val areaBonus =
                ((f.boundingBox.width() * f.boundingBox.height()).toFloat() /
                  (bmp.width * bmp.height).coerceAtLeast(1)).coerceIn(0f, 0.25f)
              sm + eyeBonus + areaBonus
            }.maxOrNull()

          if (maxSmile != null) {
            scored += ScoredFrame(srcMs, maxSmile.coerceIn(0f, 1.3f), bmp)
          } else {
            bmp.recycle()
          }
        }

        val top = scored.sortedByDescending { it.score }.take(3)
        val topSet = top.toSet()
        scored.filterNot { it in topSet }.forEach { it.bmp.recycle() }

        top.mapIndexedNotNull { idx, item ->
          val file = File(outDir, "smile_${clip.id.take(10)}_${idx}_${item.tsMs}.jpg")
          val saved =
            runCatching {
              file.outputStream().use { out ->
                item.bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
              }
              true
            }.getOrDefault(false)
          item.bmp.recycle()
          if (saved && file.exists()) {
            SmilingFrameCandidate(
              timestampMs = item.tsMs,
              smileScore = (item.score.coerceIn(0f, 1f)),
              previewUriString = Uri.fromFile(file).toString(),
            )
          } else {
            null
          }
        }
      } catch (_: Exception) {
        emptyList()
      } finally {
        runCatching { detector.close() }
        runCatching { retriever.release() }
      }
    }

  private fun translateObjectCategory(raw: String): String =
    when (raw.lowercase()) {
      "fashion good" -> "ملابس/إكسسوار"
      "home good" -> "عنصر منزلي"
      "food" -> "طعام/منتج"
      "place" -> "موقع/مبنى"
      "plant" -> "نبات"
      else -> raw
    }

  private data class MutableCluster(
    val clusterId: Int,
    val mlKitTrackingId: Int?,
    var lastCenterX: Float,
    var lastCenterY: Float,
    val sampleWidth: Float,
    val sampleHeight: Float,
    val detections: MutableList<TimedNormalizedBox>,
  )

  private data class MutableObjectTrack(
    val id: Int,
    val labelAr: String,
    val samples: MutableList<TimedNormalizedBox>,
  )
}

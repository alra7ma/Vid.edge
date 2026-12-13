package com.example.editor.doctor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import androidx.core.net.toUri
import com.example.editor.AspectRatioPreset
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.CompressionConfig
import com.example.editor.automation.CompressionPlatformPreset
import com.example.editor.automation.MoovPlacementStatus
import com.example.editor.automation.Mp4FastStartRelocator
import com.example.editor.automation.PersistedAutomationOutput
import com.example.editor.automation.SmartCompressionAndPackagingEngine
import com.example.editor.automation.VideoCodecChoice
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android engine for Phase (9/14):
 * - Deep Media Health & Integrity Inspector (codecs, FPS, SHA-256, metadata tags, MP4 atom checks)
 * - Container Repair (MediaMuxer + Fast-Start moov)
 * - Platform Auto-Fix (one-tap target conforming)
 * - Visual Frame Diff Heatmap & PSNR/SSIM evaluation
 * - Lossless Metadata Stripper (with before/after SHA-256 verification)
 * - Lossless Live Audio Sync Fine-Tuner (-2000ms .. +2000ms PTS shift)
 */
object VideoDoctorAnalysisEngine {

  suspend fun inspectMediaHealth(context: Context, uriString: String): MediaHealthReport =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, uriString)
      val uri = uriString.toUri()

      var videoMime = ""
      var audioMime = ""
      var sampleRate = 0
      var channels = 0
      var extractedFps = 0f

      val ext = MediaExtractor()
      runCatching {
        ext.setDataSource(context, uri, null)
        for (i in 0 until ext.trackCount) {
          val fmt = ext.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
          if (mime.startsWith("video/") && videoMime.isEmpty()) {
            videoMime = mime
            if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
              extractedFps = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                .getOrElse { runCatching { fmt.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
            }
          } else if (mime.startsWith("audio/") && audioMime.isEmpty()) {
            audioMime = mime
            if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
          }
        }
      }.also { runCatching { ext.release() } }

      var bitrateBps = 0L
      val tags = linkedMapOf<String, String>()
      val retriever = MediaMetadataRetriever()
      runCatching {
        retriever.setDataSource(context, uri)
        bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
        if (extractedFps <= 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
          if (frames != null && probe.durationMs > 0L) {
            extractedFps = ((frames * 1000.0) / probe.durationMs.toDouble()).toFloat()
          }
        }
        fun addTag(label: String, key: Int) {
          retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }?.let { tags[label] = it }
        }
        addTag("الموقع الجغرافي (GPS)", MediaMetadataRetriever.METADATA_KEY_LOCATION)
        addTag("تاريخ الإنشاء", MediaMetadataRetriever.METADATA_KEY_DATE)
        addTag("العنوان", MediaMetadataRetriever.METADATA_KEY_TITLE)
        addTag("المؤلف / الفنان", MediaMetadataRetriever.METADATA_KEY_ARTIST)
        addTag("الكاتب / المُنشئ", MediaMetadataRetriever.METADATA_KEY_WRITER)
        addTag("الألبوم", MediaMetadataRetriever.METADATA_KEY_ALBUM)
      }.also { runCatching { retriever.release() } }

      if (bitrateBps <= 0L && probe.sizeBytes > 0L && probe.durationMs > 0L) {
        bitrateBps = ((probe.sizeBytes * 8L * 1000L) / probe.durationMs).coerceAtLeast(0L)
      }

      val sha256 = computeSha256(context, uriString)
      val tmpCopy = AutomationOutputStorage.copyUriToTempFile(context, uriString, "doc_chk", "mp4")
      val (moovPlacement, healthy, notes) =
        if (tmpCopy != null) {
          val mp = Mp4FastStartRelocator.inspectMoovPlacement(tmpCopy)
          val (ok, list) = VideoDoctorComplianceAndDiffMath.inspectMp4Structure(tmpCopy)
          tmpCopy.delete()
          Triple(mp, ok, list)
        } else {
          Triple(MoovPlacementStatus.NOT_MP4, false, listOf("تعذر فحص ذرات الملف محلياً"))
        }

      val fmtExt = probe.displayName.substringAfterLast('.', "mp4").uppercase()
      MediaHealthReport(
        uriString = uriString,
        displayName = probe.displayName,
        containerFormat = fmtExt,
        width = probe.width,
        height = probe.height,
        rotationDegrees = probe.rotationDegrees,
        fps = (extractedFps.takeIf { it in 1f..240f } ?: 30f),
        durationMs = probe.durationMs,
        sizeBytes = probe.sizeBytes,
        totalBitrateBps = bitrateBps,
        videoCodecMime = videoMime.ifBlank { "video/avc" },
        audioCodecMime = audioMime,
        audioSampleRateHz = sampleRate,
        audioChannelCount = channels,
        sha256Hex = sha256,
        moovPlacement = moovPlacement,
        isContainerHealthy = healthy,
        integrityNotes = notes,
        metadataTags = tags,
      )
    }

  suspend fun repairMediaContainer(
    context: Context,
    sourceUriString: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val tempDir = File(context.cacheDir, "doctor_tmp").apply { mkdirs() }
      val remuxRaw = File(tempDir, "repair_raw_${System.currentTimeMillis()}.mp4")
      val fastOut = File(tempDir, "repair_fast_${System.currentTimeMillis()}.mp4")
      var tempSrc: File? = null

      try {
        onProgress(20, "إعادة تغليف المسارات وإصلاح جدول التوقيت عبر MediaMuxer...")
        val remuxOk = remuxTracksMonotonic(context, sourceUriString, remuxRaw, probe.rotationDegrees)
        val readyFile =
          if (remuxOk && remuxRaw.exists() && remuxRaw.length() > 0L) {
            onProgress(70, "نقل ذرة moov للبداية (Fast-Start)...")
            if (Mp4FastStartRelocator.relocateMoovBeforeMdat(remuxRaw, fastOut)) fastOut else remuxRaw
          } else {
            tempSrc = AutomationOutputStorage.copyUriToTempFile(context, sourceUriString, "repair_in", "mp4")
            if (tempSrc != null && runFfmpegRepair(context, tempSrc, fastOut)) fastOut else null
          }
        if (readyFile == null || !readyFile.exists() || readyFile.length() == 0L) return@withContext null

        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "repaired")
        onProgress(95, "حفظ الملف المُصلح...")
        AutomationOutputStorage.persistVideoOutput(context, readyFile, "${base}_repaired.mp4", "video/mp4", saveFolderUriString)
      } finally {
        remuxRaw.delete()
        fastOut.delete()
        tempSrc?.delete()
      }
    }

  suspend fun autoFixForPlatform(
    context: Context,
    report: MediaHealthReport,
    platform: PlatformTarget,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? {
    val durSec = (report.durationMs / 1000.0).coerceAtLeast(1.0)
    val safeTargetMb =
      when {
        platform == PlatformTarget.WHATSAPP -> 14.5
        report.sizeMb > platform.maxSizeMb -> (platform.maxSizeMb * 0.90)
        else -> null
      }
    val bitrateKbps =
      if (safeTargetMb != null) {
        (((safeTargetMb * 8.0 * 1024.0) / durSec) - 128.0).roundToInt().coerceIn(450, platform.maxVideoBitrateKbps)
      } else {
        platform.maxVideoBitrateKbps.coerceAtMost(6000)
      }
    val targetCfg =
      CompressionConfig(
        preset = CompressionPlatformPreset.CUSTOM,
        codec = VideoCodecChoice.H264,
        targetHeightPx = platform.recommendedHeightPx,
        videoBitrateKbps = bitrateKbps,
        audioBitrateKbps = 128,
        targetFileSizeMb = safeTargetMb,
      )
    return if (platform.preferredVertical && !report.isVertical) {
      SmartCompressionAndPackagingEngine.exportMultiAspectBatch(
        context = context,
        sourceUriString = report.uriString,
        titleBase = "${AutomationOutputStorage.sanitizeFileName(report.displayName.substringBeforeLast('.'), "clip")}_${platform.name.lowercase()}",
        ratios = listOf(AspectRatioPreset.RATIO_9_16),
        saveFolderUriString = saveFolderUriString,
        onProgress = onProgress,
      ).firstOrNull()
    } else {
      SmartCompressionAndPackagingEngine.compressVideo(
        context = context,
        sourceUriString = report.uriString,
        config = targetCfg,
        saveFolderUriString = saveFolderUriString,
        onProgress = onProgress,
      )
    }
  }

  suspend fun computeVisualDiffAtTimestamp(
    context: Context,
    uriA: String,
    uriB: String,
    timestampMs: Long,
  ): VisualDiffResult? =
    withContext(Dispatchers.IO) {
      val retA = MediaMetadataRetriever()
      val retB = MediaMetadataRetriever()
      try {
        retA.setDataSource(context, uriA.toUri())
        retB.setDataSource(context, uriB.toUri())
        val us = timestampMs.coerceAtLeast(0L) * 1000L
        val rawA = retA.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@withContext null
        val rawB = retB.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: run {
          rawA.recycle(); return@withContext null
        }

        val targetW = min(640, min(rawA.width, rawB.width)).coerceAtLeast(64)
        val targetH = ((targetW.toFloat() / rawA.width.coerceAtLeast(1)) * rawA.height).roundToInt().coerceIn(64, 640)
        val bmpA = Bitmap.createScaledBitmap(rawA, targetW, targetH, true)
        val bmpB = Bitmap.createScaledBitmap(rawB, targetW, targetH, true)
        if (bmpA !== rawA) rawA.recycle()
        if (bmpB !== rawB) rawB.recycle()

        val pixA = IntArray(targetW * targetH)
        val pixB = IntArray(targetW * targetH)
        bmpA.getPixels(pixA, 0, targetW, 0, 0, targetW, targetH)
        bmpB.getPixels(pixB, 0, targetW, 0, 0, targetW, targetH)

        val metrics = VideoDoctorComplianceAndDiffMath.computeRgbArraysPsnrAndSsim(pixA, pixB, targetW, targetH)
        val heatPixels = IntArray(pixA.size)
        for (i in pixA.indices) {
          val a = pixA[i]; val b = pixB[i]
          val d = (abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))) / 3
          val boost = (d * 4).coerceIn(0, 255)
          heatPixels[i] =
            if (d <= 4) Color.rgb(12, 18, 30)
            else Color.rgb(boost, (255 - boost) / 2, 40)
        }
        val heatBmp = Bitmap.createBitmap(heatPixels, targetW, targetH, Bitmap.Config.ARGB_8888)
        VisualDiffResult(timestampMs, bmpA, bmpB, heatBmp, metrics)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { retA.release() }
        runCatching { retB.release() }
      }
    }

  suspend fun stripMetadataLossless(
    context: Context,
    sourceUriString: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val tempDir = File(context.cacheDir, "doctor_tmp").apply { mkdirs() }
      val rawOut = File(tempDir, "strip_raw_${System.currentTimeMillis()}.mp4")
      val cleanOut = File(tempDir, "strip_fast_${System.currentTimeMillis()}.mp4")

      try {
        onProgress(25, "إزالة بيانات GPS والكاميرا والوسوم عبر MediaMuxer بدون إعادة ترميز...")
        // Copy only elementary video & audio streams cleanly (drops udta, meta, gps, creation metadata)
        val ok = remuxTracksMonotonic(context, sourceUriString, rawOut, probe.rotationDegrees)
        if (!ok || !rawOut.exists() || rawOut.length() == 0L) return@withContext null

        onProgress(75, "تنظيف وتنظيم ذرات الملف...")
        val finalFile = if (Mp4FastStartRelocator.relocateMoovBeforeMdat(rawOut, cleanOut)) cleanOut else rawOut
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "clean")
        val persisted = AutomationOutputStorage.persistVideoOutput(context, finalFile, "${base}_no_metadata.mp4", "video/mp4", saveFolderUriString)
        onProgress(100, "تم مسح جميع البيانات الوصفية الحساسة بنجاح")
        persisted
      } finally {
        rawOut.delete()
        cleanOut.delete()
      }
    }

  suspend fun applyAudioSyncOffsetLossless(
    context: Context,
    sourceUriString: String,
    audioOffsetMs: Long,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val tempDir = File(context.cacheDir, "doctor_tmp").apply { mkdirs() }
      val outFile = File(tempDir, "sync_${System.currentTimeMillis()}.mp4")
      val ext = MediaExtractor()
      var muxer: MediaMuxer? = null

      try {
        onProgress(15, "تطبيق إزاحة الصوت (${audioOffsetMs}ms) بدون إعادة ترميز الفيديو...")
        ext.setDataSource(context, sourceUriString.toUri(), null)
        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        if (probe.rotationDegrees in listOf(90, 180, 270)) muxer.setOrientationHint(probe.rotationDegrees)

        var videoSrc = -1
        var audioSrc = -1
        var videoDst = -1
        var audioDst = -1
        var maxBuf = 1024 * 1024

        for (i in 0 until ext.trackCount) {
          val fmt = ext.getTrackFormat(i)
          val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
          if (mime.startsWith("video/") && videoSrc < 0) {
            videoSrc = i
            videoDst = muxer.addTrack(fmt)
            if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxBuf = max(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
          } else if (mime.startsWith("audio/") && audioSrc < 0) {
            audioSrc = i
            audioDst = muxer.addTrack(fmt)
          }
        }
        if (videoDst < 0 || audioDst < 0) return@withContext null

        muxer.start()
        val buf = ByteBuffer.allocateDirect(maxBuf)
        val info = MediaCodec.BufferInfo()
        val offsetUs = audioOffsetMs * 1000L

        ext.selectTrack(videoSrc)
        var lastVideoPts = -1L
        while (true) {
          val sz = ext.readSampleData(buf, 0)
          if (sz < 0) break
          val pts = ext.sampleTime.coerceAtLeast(0L)
          if (pts >= lastVideoPts) {
            info.offset = 0; info.size = sz
            info.presentationTimeUs = pts
            info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
            muxer.writeSampleData(videoDst, buf, info)
            lastVideoPts = pts
          }
          if (!ext.advance()) break
        }
        ext.unselectTrack(videoSrc)

        onProgress(65, "مزامنة حزم الصوت وإعادة التغليف...")
        ext.selectTrack(audioSrc)
        ext.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        var lastAudioPts = -1L
        while (true) {
          val sz = ext.readSampleData(buf, 0)
          if (sz < 0) break
          val shiftedPts = ext.sampleTime + offsetUs
          if (shiftedPts >= 0L && shiftedPts > lastAudioPts) {
            info.offset = 0; info.size = sz
            info.presentationTimeUs = shiftedPts
            info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
            muxer.writeSampleData(audioDst, buf, info)
            lastAudioPts = shiftedPts
          }
          if (!ext.advance()) break
        }

        runCatching { muxer?.stop(); muxer?.release() }
        muxer = null

        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "synced")
        onProgress(95, "حفظ الفيديو المزامَن...")
        AutomationOutputStorage.persistVideoOutput(context, outFile, "${base}_synced_${audioOffsetMs}ms.mp4", "video/mp4", saveFolderUriString)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { ext.release() }
        runCatching { muxer?.stop(); muxer?.release() }
        outFile.delete()
      }
    }

  private fun remuxTracksMonotonic(
    context: Context,
    sourceUriString: String,
    outFile: File,
    rotationDegrees: Int,
  ): Boolean {
    val ext = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      ext.setDataSource(context, sourceUriString.toUri(), null)
      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      if (rotationDegrees in listOf(90, 180, 270)) muxer.setOrientationHint(rotationDegrees)

      val map = mutableMapOf<Int, Int>()
      val lastPts = mutableMapOf<Int, Long>()
      var maxBuf = 1024 * 1024

      for (i in 0 until ext.trackCount) {
        val fmt = ext.getTrackFormat(i)
        val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
          ext.selectTrack(i)
          map[i] = muxer.addTrack(fmt)
          lastPts[i] = -1L
          if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxBuf = max(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
        }
      }
      if (map.isEmpty()) return false
      muxer.start()

      val buf = ByteBuffer.allocateDirect(maxBuf)
      val info = MediaCodec.BufferInfo()
      while (true) {
        val sz = ext.readSampleData(buf, 0)
        if (sz < 0) break
        val srcIdx = ext.sampleTrackIndex
        val dstIdx = map[srcIdx]
        val pts = ext.sampleTime.coerceAtLeast(0L)
        if (dstIdx != null && pts >= (lastPts[srcIdx] ?: -1L)) {
          info.offset = 0; info.size = sz
          info.presentationTimeUs = pts
          info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
          muxer.writeSampleData(dstIdx, buf, info)
          lastPts[srcIdx] = pts
        }
        if (!ext.advance()) break
      }
      runCatching { muxer?.stop(); muxer?.release() }
      muxer = null
      outFile.exists() && outFile.length() > 0L
    } catch (_: Exception) {
      false
    } finally {
      runCatching { ext.release() }
      runCatching { muxer?.stop(); muxer?.release() }
    }
  }

  private fun runFfmpegRepair(context: Context, src: File, dst: File): Boolean {
    return runCatching {
      val candidates = listOf(
        File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
        File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
        File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
      )
      val bin = candidates.firstOrNull { it.exists() && it.canExecute() } ?: return@runCatching false
      val pb = ProcessBuilder(bin.absolutePath, "-y", "-err_detect", "ignore_err", "-i", src.absolutePath, "-c", "copy", "-movflags", "+faststart", dst.absolutePath)
      val ld = listOf(
        File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath,
        File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath,
        context.applicationInfo.nativeLibraryDir,
      ).joinToString(":")
      pb.environment()["LD_LIBRARY_PATH"] = ld
      pb.redirectErrorStream(true)
      val p = pb.start()
      p.inputStream.bufferedReader().readText()
      p.waitFor() == 0 && dst.exists() && dst.length() > 0L
    }.getOrDefault(false)
  }

  fun computeSha256(context: Context, uriString: String): String =
    runCatching {
      val digest = MessageDigest.getInstance("SHA-256")
      context.contentResolver.openInputStream(uriString.toUri())?.use { input ->
        val buf = ByteArray(64 * 1024)
        var read = input.read(buf)
        while (read > 0) {
          digest.update(buf, 0, read)
          read = input.read(buf)
        }
      } ?: return@runCatching ""
      digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
}

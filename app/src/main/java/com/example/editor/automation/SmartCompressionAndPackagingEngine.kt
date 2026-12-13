package com.example.editor.automation

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.download.YoutubeDlExtractorService
import com.example.editor.AspectRatioPreset
import com.example.editor.VideoChapter
import com.example.editor.audio.AndroidAudioCodecBridge
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Smart Compression, Multi-Aspect Batch Export, Batch Intro/Outro Stamping,
 * Multi-Mode Splitting, and Lossless MediaMuxer / ISO-BMFF Tools for Phase (8/14).
 */
@OptIn(UnstableApi::class)
object SmartCompressionAndPackagingEngine {

  // ---------------------------------------------------------------------------
  // 1. SMART VIDEO COMPRESSOR (H.264 / HEVC + CUSTOM TARGET SIZE MB)
  // ---------------------------------------------------------------------------

  suspend fun compressVideo(
    context: Context,
    sourceUriString: String,
    config: CompressionConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? {
    val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
    val plan =
      AutomationMathAndAnalysisEngine.calculateCompressionPlan(
        durationMs = probe.durationMs,
        sourceWidth = probe.width,
        sourceHeight = probe.height,
        sourceSizeBytes = probe.sizeBytes,
        config = config,
      )

    onProgress(5, "تهيئة ضغط ${config.codec.name} إلى ${plan.effectiveHeightPx}p...")
    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val outFile = File(tempDir, "compressed_${System.currentTimeMillis()}.mp4")

    val encoderFactory =
      DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(
          VideoEncoderSettings.Builder()
            .setBitrate(plan.videoBitrateBps)
            .build()
        )
        .setEnableFallback(true)
        .build()

    val mediaItem = MediaItem.fromUri(sourceUriString.toUri())
    val editedItem =
      EditedMediaItem.Builder(mediaItem)
        .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(plan.effectiveHeightPx))))
        .build()
    val composition = Composition.Builder(listOf(EditedMediaItemSequence(listOf(editedItem)))).build()

    val ok =
      runTransformer(
        context = context,
        composition = composition,
        outFile = outFile,
        videoMimeType = config.codec.mimeType,
        encoderFactory = encoderFactory,
      ) { pct ->
        onProgress(8 + (pct * 88) / 100, "جارٍ الضغط الذكي (${pct}%)...")
      }

    return try {
      if (!ok || !outFile.exists() || outFile.length() == 0L) null
      else {
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "compressed")
        val suffix = if (config.codec == VideoCodecChoice.HEVC) "hevc_${plan.effectiveHeightPx}p" else "h264_${plan.effectiveHeightPx}p"
        val fileName = "${base}_${suffix}_${System.currentTimeMillis()}.mp4"
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)
        onProgress(100, "اكتمل الضغط الذكي")
        persisted
      }
    } finally {
      outFile.delete()
    }
  }

  // ---------------------------------------------------------------------------
  // 2. MULTI-ASPECT BATCH EXPORT (16:9 + 9:16 + 1:1)
  // ---------------------------------------------------------------------------

  suspend fun exportMultiAspectBatch(
    context: Context,
    sourceUriString: String,
    titleBase: String,
    ratios: List<AspectRatioPreset>,
    targetHeightPx: Int = 1080,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): List<PersistedAutomationOutput> {
    val activeRatios = ratios.filter { it != AspectRatioPreset.FREE }.ifEmpty {
      listOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1)
    }
    val outputs = mutableListOf<PersistedAutomationOutput>()
    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val safeBase = AutomationOutputStorage.sanitizeFileName(titleBase, "videhatak")

    activeRatios.forEachIndexed { idx, preset ->
      val ratioVal = preset.widthRatio / preset.heightRatio.coerceAtLeast(0.1f)
      val outFile = File(tempDir, "aspect_${preset.name}_${System.currentTimeMillis()}.mp4")
      val item =
        EditedMediaItem.Builder(MediaItem.fromUri(sourceUriString.toUri()))
          .setEffects(
            Effects(
              emptyList(),
              listOf(
                Presentation.createForAspectRatio(ratioVal, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                Presentation.createForHeight(targetHeightPx.coerceIn(480, 1080)),
              ),
            )
          )
          .build()
      val comp = Composition.Builder(listOf(EditedMediaItemSequence(listOf(item)))).build()
      val ok =
        runTransformer(context, comp, outFile) { pct ->
          val overall = ((idx * 100 + pct) / activeRatios.size).coerceIn(1, 99)
          onProgress(overall, "تصدير مقاس ${preset.ratioTag} (${idx + 1}/${activeRatios.size})...")
        }
      if (ok && outFile.exists() && outFile.length() > 0L) {
        val fileName = "${safeBase}_${preset.ratioTag.replace(':', 'x')}.mp4"
        AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)?.let {
          outputs += it
        }
      }
      outFile.delete()
    }
    onProgress(100, "اكتمل تصدير ${outputs.size} مقاسات مختلفة")
    return outputs
  }

  // ---------------------------------------------------------------------------
  // 3. BATCH INTRO / OUTRO STAMPING
  // ---------------------------------------------------------------------------

  suspend fun stampBatchIntroOutro(
    context: Context,
    introUri: String?,
    outroUri: String?,
    targetVideoUris: List<String>,
    targetHeightPx: Int = 1080,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): List<PersistedAutomationOutput> {
    if (targetVideoUris.isEmpty() || (introUri.isNullOrBlank() && outroUri.isNullOrBlank())) return emptyList()
    val outputs = mutableListOf<PersistedAutomationOutput>()
    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val normEffect = listOf<Effect>(Presentation.createForHeight(targetHeightPx.coerceIn(480, 1080)))

    targetVideoUris.forEachIndexed { idx, mainUri ->
      val probe = AutomationOutputStorage.probeMediaUri(context, mainUri)
      val seqItems = mutableListOf<EditedMediaItem>()
      if (!introUri.isNullOrBlank()) {
        seqItems += EditedMediaItem.Builder(MediaItem.fromUri(introUri.toUri())).setEffects(Effects(emptyList(), normEffect)).build()
      }
      seqItems += EditedMediaItem.Builder(MediaItem.fromUri(mainUri.toUri())).setEffects(Effects(emptyList(), normEffect)).build()
      if (!outroUri.isNullOrBlank()) {
        seqItems += EditedMediaItem.Builder(MediaItem.fromUri(outroUri.toUri())).setEffects(Effects(emptyList(), normEffect)).build()
      }

      val outFile = File(tempDir, "stamped_${idx}_${System.currentTimeMillis()}.mp4")
      val comp = Composition.Builder(listOf(EditedMediaItemSequence(seqItems))).build()
      val ok =
        runTransformer(context, comp, outFile) { pct ->
          val overall = ((idx * 100 + pct) / targetVideoUris.size).coerceIn(1, 99)
          onProgress(overall, "ختم المقدمة/الخاتمة (${idx + 1}/${targetVideoUris.size})...")
        }
      if (ok && outFile.exists() && outFile.length() > 0L) {
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "stamped")
        val fileName = "${base}_branded_${idx + 1}.mp4"
        AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)?.let {
          outputs += it
        }
      }
      outFile.delete()
    }
    onProgress(100, "اكتمل ختم ${outputs.size} فيديو")
    return outputs
  }

  // ---------------------------------------------------------------------------
  // 4. MULTI-MODE VIDEO SPLITTER (LOSSLESS MEDIAMUXER + FALLBACK)
  // ---------------------------------------------------------------------------

  suspend fun splitVideo(
    context: Context,
    sourceUriString: String,
    mode: VideoSplitMode,
    paramValue: Int,
    chapters: List<VideoChapter> = emptyList(),
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): List<PersistedAutomationOutput> {
    val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
    val segments =
      AutomationMathAndAnalysisEngine.planSplitSegments(
        totalDurationMs = probe.durationMs,
        totalFileBytes = probe.sizeBytes,
        mode = mode,
        paramValue = paramValue,
        chapters = chapters,
      )
    if (segments.isEmpty()) return emptyList()

    val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
    val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "split")
    val outputs = mutableListOf<PersistedAutomationOutput>()

    segments.forEachIndexed { idx, seg ->
      onProgress(((idx * 100) / segments.size).coerceIn(2, 95), "تقسيم الجزء ${idx + 1}/${segments.size} (${seg.label})...")
      val outFile = File(tempDir, "${base}_part${seg.index}.mp4")
      var ok = losslessTrimRangeToMp4(context, sourceUriString, seg.startMs, seg.endMs, outFile)
      if (!ok || !outFile.exists() || outFile.length() < 4096L) {
        outFile.delete()
        val item =
          EditedMediaItem.Builder(
            MediaItem.Builder()
              .setUri(sourceUriString.toUri())
              .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                  .setStartPositionMs(seg.startMs)
                  .setEndPositionMs(seg.endMs)
                  .build()
              )
              .build()
          ).build()
        ok = runTransformer(context, Composition.Builder(listOf(EditedMediaItemSequence(listOf(item)))).build(), outFile)
      }
      if (ok && outFile.exists() && outFile.length() > 0L) {
        val segSafe = AutomationOutputStorage.sanitizeFileName(seg.label, "part_${seg.index}")
        val fileName = "${base}_${seg.index}_${segSafe}.mp4"
        AutomationOutputStorage.persistVideoOutput(context, outFile, fileName, "video/mp4", saveFolderUriString)?.let {
          outputs += it
        }
      }
      outFile.delete()
    }

    onProgress(100, "تم تقسيم الفيديو إلى ${outputs.size} ملفات")
    return outputs
  }

  // ---------------------------------------------------------------------------
  // 5. LOSSLESS TOOLS (REMUX MP4/MKV/MOV, AUDIO REPLACE, ROTATION, FAST-START)
  // ---------------------------------------------------------------------------

  suspend fun losslessRemuxContainer(
    context: Context,
    sourceUriString: String,
    targetFormat: LosslessContainerFormat,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val outFile = File(tempDir, "remux_${System.currentTimeMillis()}.${targetFormat.extension}")
      var tempSrc: File? = null

      try {
        onProgress(15, "نسخ حزم الفيديو والصوت بدون إعادة ترميز إلى ${targetFormat.extension.uppercase()}...")
        val ok =
          if (targetFormat == LosslessContainerFormat.MP4) {
            losslessRemuxViaMediaMuxer(context, sourceUriString, outFile, probe.rotationDegrees)
          } else {
            tempSrc = AutomationOutputStorage.copyUriToTempFile(context, sourceUriString, "remux_in", "mp4")
            if (tempSrc != null) {
              runBundledFfmpegCopy(context, tempSrc, outFile, targetFormat)
            } else false
          }

        if (!ok || !outFile.exists() || outFile.length() == 0L) return@withContext null
        onProgress(90, "حفظ الحاوية الجديدة...")
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "remuxed")
        val mime =
          when (targetFormat) {
            LosslessContainerFormat.MP4 -> "video/mp4"
            LosslessContainerFormat.MOV -> "video/quicktime"
            LosslessContainerFormat.MKV -> "video/x-matroska"
          }
        val persisted =
          AutomationOutputStorage.persistVideoOutput(
            context = context,
            sourceTempFile = outFile,
            fileName = "${base}_lossless.${targetFormat.extension}",
            mimeType = mime,
            saveFolderUriString = saveFolderUriString,
          )
        onProgress(100, "تم تغيير الحاوية بدون فقدان جودة")
        persisted
      } finally {
        tempSrc?.delete()
        outFile.delete()
      }
    }

  suspend fun losslessReplaceAudio(
    context: Context,
    videoUriString: String,
    audioUriString: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, videoUriString)
      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val tempAac = File(tempDir, "rep_audio_${System.currentTimeMillis()}.m4a")
      val outFile = File(tempDir, "rep_out_${System.currentTimeMillis()}.mp4")

      val vExt = MediaExtractor()
      val aExt = MediaExtractor()
      var muxer: MediaMuxer? = null

      try {
        onProgress(15, "قراءة مسار الفيديو الأصلي (بدون إعادة ترميز)...")
        vExt.setDataSource(context, videoUriString.toUri(), null)
        aExt.setDataSource(context, audioUriString.toUri(), null)

        var vIdx = -1
        var vFmt: MediaFormat? = null
        for (i in 0 until vExt.trackCount) {
          val fmt = vExt.getTrackFormat(i)
          if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
            vIdx = i; vFmt = fmt; break
          }
        }
        if (vIdx < 0 || vFmt == null) return@withContext null

        var aIdx = -1
        var aFmt: MediaFormat? = null
        for (i in 0 until aExt.trackCount) {
          val fmt = aExt.getTrackFormat(i)
          if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
            aIdx = i; aFmt = fmt; break
          }
        }
        if (aIdx < 0 || aFmt == null) return@withContext null

        val aMime = aFmt.getString(MediaFormat.KEY_MIME).orEmpty()
        var directAudioExtractor: MediaExtractor? = null
        var directAudioTrack = -1
        var directAudioFmt: MediaFormat? = null

        if (aMime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
          directAudioExtractor = aExt
          directAudioTrack = aIdx
          directAudioFmt = aFmt
        } else {
          onProgress(35, "تحويل الصوت البديل إلى AAC مع إبقاء الفيديو بدون أي ترميز...")
          val pcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(context, audioUriString.toUri(), 44100, maxSeconds = 600)
          if (pcm != null && AndroidAudioCodecBridge.encodePcmToAacM4a(pcm, 128, tempAac)) {
            val aacExt = MediaExtractor()
            aacExt.setDataSource(tempAac.absolutePath)
            for (i in 0 until aacExt.trackCount) {
              val f = aacExt.getTrackFormat(i)
              if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                directAudioExtractor = aacExt
                directAudioTrack = i
                directAudioFmt = f
                break
              }
            }
          }
        }

        if (directAudioExtractor == null || directAudioFmt == null || directAudioTrack < 0) return@withContext null

        onProgress(65, "تغليف الفيديو الأصلي + الصوت الجديد عبر MediaMuxer...")
        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        if (probe.rotationDegrees in listOf(90, 180, 270)) {
          muxer.setOrientationHint(probe.rotationDegrees)
        }
        val mv = muxer.addTrack(vFmt)
        val ma = muxer.addTrack(directAudioFmt)
        muxer.start()

        val buf = ByteBuffer.allocateDirect(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        val videoMaxUs = probe.durationMs * 1000L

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

        directAudioExtractor.selectTrack(directAudioTrack)
        while (true) {
          val sz = directAudioExtractor.readSampleData(buf, 0)
          if (sz < 0) break
          val pts = directAudioExtractor.sampleTime
          if (videoMaxUs > 0L && pts > videoMaxUs) break
          info.offset = 0; info.size = sz
          info.presentationTimeUs = pts
          info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(directAudioExtractor.sampleFlags)
          muxer.writeSampleData(ma, buf, info)
          if (!directAudioExtractor.advance()) break
        }

        if (directAudioExtractor !== aExt) runCatching { directAudioExtractor.release() }
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
        muxer = null

        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "audio_swap")
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, "${base}_new_audio.mp4", "video/mp4", saveFolderUriString)
        onProgress(100, "تم استبدال الصوت بدون إعادة ترميز الفيديو")
        persisted
      } catch (_: Exception) {
        null
      } finally {
        runCatching { vExt.release() }
        runCatching { aExt.release() }
        runCatching { muxer?.stop(); muxer?.release() }
        tempAac.delete()
        outFile.delete()
      }
    }

  suspend fun losslessFixRotation(
    context: Context,
    videoUriString: String,
    rotationDegrees: Int,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val cleanRot = ((rotationDegrees % 360) + 360) % 360
      val allowedRot = if (cleanRot in listOf(0, 90, 180, 270)) cleanRot else 0
      val probe = AutomationOutputStorage.probeMediaUri(context, videoUriString)
      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val outFile = File(tempDir, "rot_${allowedRot}_${System.currentTimeMillis()}.mp4")
      try {
        onProgress(25, "تصحيح مصفوفة التدوير إلى ${allowedRot}° عبر MediaMuxer بدون ترميز...")
        val ok = losslessRemuxViaMediaMuxer(context, videoUriString, outFile, allowedRot)
        if (!ok || !outFile.exists() || outFile.length() == 0L) return@withContext null
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "rotated")
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, "${base}_rot${allowedRot}.mp4", "video/mp4", saveFolderUriString)
        onProgress(100, "تم إصلاح التدوير (${allowedRot}°) بدون فقدان جودة")
        persisted
      } finally {
        outFile.delete()
      }
    }

  suspend fun losslessApplyFastStart(
    context: Context,
    videoUriString: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): Pair<PersistedAutomationOutput?, MoovPlacementStatus> =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, videoUriString)
      val srcTmp = AutomationOutputStorage.copyUriToTempFile(context, videoUriString, "fs_in", "mp4")
        ?: return@withContext (null to MoovPlacementStatus.NOT_MP4)
      val tempDir = File(context.cacheDir, "automation_tmp").apply { mkdirs() }
      val outFile = File(tempDir, "faststart_${System.currentTimeMillis()}.mp4")

      try {
        val status = Mp4FastStartRelocator.inspectMoovPlacement(srcTmp)
        onProgress(35, "فحص ذرة moov: ${status.labelAr}...")
        if (status == MoovPlacementStatus.NOT_MP4) {
          return@withContext (null to status)
        }
        val ok = Mp4FastStartRelocator.relocateMoovBeforeMdat(srcTmp, outFile)
        if (!ok || !outFile.exists()) return@withContext (null to status)
        onProgress(90, "حفظ نسخة البث الفوري...")
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "video")
        val persisted = AutomationOutputStorage.persistVideoOutput(context, outFile, "${base}_faststart.mp4", "video/mp4", saveFolderUriString)
        onProgress(100, "اكتملت تهيئة Fast-Start")
        persisted to status
      } finally {
        srcTmp.delete()
        outFile.delete()
      }
    }

  // ---------------------------------------------------------------------------
  // INTERNAL HELPERS
  // ---------------------------------------------------------------------------

  private fun losslessRemuxViaMediaMuxer(
    context: Context,
    sourceUriString: String,
    outFile: File,
    orientationHintDeg: Int,
  ): Boolean {
    val ext = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      ext.setDataSource(context, sourceUriString.toUri(), null)
      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      if (orientationHintDeg in listOf(0, 90, 180, 270)) {
        muxer.setOrientationHint(orientationHintDeg)
      }

      val trackMap = mutableMapOf<Int, Int>()
      for (i in 0 until ext.trackCount) {
        val fmt = ext.getTrackFormat(i)
        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
          runCatching {
            val dst = muxer.addTrack(fmt)
            trackMap[i] = dst
          }
        }
      }
      if (trackMap.isEmpty()) return false
      muxer.start()

      val buf = ByteBuffer.allocateDirect(1024 * 1024)
      val info = MediaCodec.BufferInfo()
      for ((srcTrack, dstTrack) in trackMap) {
        ext.selectTrack(srcTrack)
        while (true) {
          val sz = ext.readSampleData(buf, 0)
          if (sz < 0) break
          info.offset = 0; info.size = sz
          info.presentationTimeUs = ext.sampleTime
          info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
          muxer.writeSampleData(dstTrack, buf, info)
          if (!ext.advance()) break
        }
        ext.unselectTrack(srcTrack)
      }
      true
    } catch (_: Exception) {
      false
    } finally {
      runCatching { ext.release() }
      runCatching { muxer?.stop(); muxer?.release() }
    }
  }

  private fun losslessTrimRangeToMp4(
    context: Context,
    sourceUriString: String,
    startMs: Long,
    endMs: Long,
    outFile: File,
  ): Boolean {
    val ext = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      ext.setDataSource(context, sourceUriString.toUri(), null)
      muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

      var vSrc = -1
      var aSrc = -1
      var vDst = -1
      var aDst = -1
      for (i in 0 until ext.trackCount) {
        val fmt = ext.getTrackFormat(i)
        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
        if (vSrc < 0 && mime.startsWith("video/")) {
          vSrc = i; vDst = muxer.addTrack(fmt)
          val rot = if (fmt.containsKey(MediaFormat.KEY_ROTATION)) fmt.getInteger(MediaFormat.KEY_ROTATION) else 0
          if (rot in listOf(90, 180, 270)) muxer.setOrientationHint(rot)
        } else if (aSrc < 0 && mime.startsWith("audio/")) {
          aSrc = i; aDst = muxer.addTrack(fmt)
        }
      }
      if (vSrc < 0) return false
      muxer.start()

      val startUs = startMs.coerceAtLeast(0L) * 1000L
      val endUs = endMs.coerceAtLeast(startMs + 250L) * 1000L
      val buf = ByteBuffer.allocateDirect(1024 * 1024)
      val info = MediaCodec.BufferInfo()

      ext.selectTrack(vSrc)
      ext.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
      var firstPtsV = -1L
      while (true) {
        val sz = ext.readSampleData(buf, 0)
        if (sz < 0) break
        val pts = ext.sampleTime
        if (pts > endUs) break
        if (firstPtsV < 0L) firstPtsV = pts
        info.offset = 0; info.size = sz
        info.presentationTimeUs = (pts - firstPtsV).coerceAtLeast(0L)
        info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
        muxer.writeSampleData(vDst, buf, info)
        if (!ext.advance()) break
      }
      ext.unselectTrack(vSrc)

      if (aSrc >= 0 && aDst >= 0) {
        ext.selectTrack(aSrc)
        ext.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        var firstPtsA = -1L
        while (true) {
          val sz = ext.readSampleData(buf, 0)
          if (sz < 0) break
          val pts = ext.sampleTime
          if (pts > endUs) break
          if (pts >= startUs) {
            if (firstPtsA < 0L) firstPtsA = pts
            info.offset = 0; info.size = sz
            info.presentationTimeUs = (pts - firstPtsA).coerceAtLeast(0L)
            info.flags = com.example.editor.mapExtractorFlagsToCodecFlags(ext.sampleFlags)
            muxer.writeSampleData(aDst, buf, info)
          }
          if (!ext.advance()) break
        }
      }
      outFile.exists() && outFile.length() > 0L
    } catch (_: Exception) {
      false
    } finally {
      runCatching { ext.release() }
      runCatching { muxer?.stop(); muxer?.release() }
    }
  }

  private fun runBundledFfmpegCopy(
    context: Context,
    srcFile: File,
    outFile: File,
    format: LosslessContainerFormat,
  ): Boolean {
    YoutubeDlExtractorService.ensureInitialized(context)
    val bin =
      listOf(
        File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
        File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
        File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
      ).firstOrNull { it.exists() && it.canExecute() } ?: return false

    return runCatching {
      val cmd = mutableListOf(bin.absolutePath, "-y", "-i", srcFile.absolutePath, "-c", "copy")
      if (format == LosslessContainerFormat.MOV) {
        cmd += listOf("-f", "mov")
      } else if (format == LosslessContainerFormat.MKV) {
        cmd += listOf("-f", "matroska")
      }
      cmd += outFile.absolutePath
      val pb = ProcessBuilder(cmd)
      val libDir1 = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath
      val libDir2 = context.applicationInfo.nativeLibraryDir
      pb.environment()["LD_LIBRARY_PATH"] = "$libDir1:$libDir2"
      pb.redirectErrorStream(true)
      val proc = pb.start()
      proc.inputStream.bufferedReader().readText()
      proc.waitFor() == 0 && outFile.exists() && outFile.length() > 0L
    }.getOrDefault(false)
  }

  private suspend fun runTransformer(
    context: Context,
    composition: Composition,
    outFile: File,
    videoMimeType: String? = null,
    encoderFactory: DefaultEncoderFactory? = null,
    onProgress: (Int) -> Unit = {},
  ): Boolean =
    withContext(Dispatchers.Main) {
      val deferred = CompletableDeferred<Boolean>()
      val builder =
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
      if (!videoMimeType.isNullOrBlank()) {
        builder.setVideoMimeType(videoMimeType)
      }
      if (encoderFactory != null) {
        builder.setEncoderFactory(encoderFactory)
      }
      val transformer = builder.build()
      transformer.start(composition, outFile.absolutePath)

      val holder = ProgressHolder()
      val poller =
        launch {
          while (!deferred.isCompleted && isActive) {
            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
              onProgress(holder.progress.coerceIn(0, 99))
            }
            delay(220L)
          }
        }
      val result = deferred.await()
      poller.cancel()
      result
    }
}

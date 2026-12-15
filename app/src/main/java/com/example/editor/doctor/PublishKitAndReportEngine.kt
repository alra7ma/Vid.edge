package com.example.editor.doctor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import androidx.core.net.toUri
import com.example.domain.util.Formatters
import com.example.editor.EditorSubtitleCue
import com.example.editor.SubtitleEditorEngine
import com.example.editor.VideoChapter
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates Social Publish Kits (Video + Cover + Chapters + .srt in one folder),
 * Multi-page Arabic PDF Summary Reports (PdfDocument), and Self-Contained HTML5 Albums.
 */
object PublishKitAndReportEngine {

  suspend fun generateSocialPublishKit(
    context: Context,
    sourceUriString: String,
    kitTitle: String,
    coverBitmap: Bitmap?,
    chapters: List<VideoChapter>,
    srtOverride: String,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PublishKitResult? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val safeBase = AutomationOutputStorage.sanitizeFileName(kitTitle.ifBlank { probe.displayName.substringBeforeLast('.') }, "publish_kit")
      val kitFolderName = "PublishKit_${safeBase}_${System.currentTimeMillis()}"
      val safFolder = OcrAndFrameSheetEngine.resolveOrCreateSubfolder(context, saveFolderUriString, kitFolderName)
      val localDir =
        if (safFolder == null) {
          File(context.getExternalFilesDir(null) ?: context.filesDir, "PublishKits/$kitFolderName").apply { mkdirs() }
        } else null

      onProgress(15, "تجهيز الغلاف والفصول وملف .srt...")
      val effectiveChapters =
        chapters.ifEmpty {
          listOf(
            VideoChapter("c1", 0L, "المقدمة"),
            VideoChapter("c2", (probe.durationMs / 3L).coerceAtLeast(1000L), "الفصل الرئيسي"),
            VideoChapter("c3", ((probe.durationMs * 2L) / 3L).coerceAtLeast(2000L), "الخلاصة والخاتمة"),
          )
        }
      val chaptersText = buildString {
        appendLine("عنوان النشر: $kitTitle")
        appendLine("الأبعاد: ${probe.width}x${probe.height} • المدة: ${AutomationOutputStorage.formatClock(probe.durationMs)}")
        appendLine()
        appendLine("=== الفصول (YouTube / TikTok Chapters) ===")
        appendLine(SubtitleEditorEngine.formatYouTubeChapters(effectiveChapters))
      }

      val srtText =
        srtOverride.trim().ifEmpty {
          SubtitleEditorEngine.exportToSrtText(
            effectiveChapters.mapIndexed { idx, ch ->
              val end = effectiveChapters.getOrNull(idx + 1)?.startMs ?: probe.durationMs
              EditorSubtitleCue(
                id = "s_${idx + 1}",
                startMs = ch.startMs,
                endMs = end.coerceAtLeast(ch.startMs + 800L),
                text = ch.title,
              )
            }
          )
        }

      var coverToSave = coverBitmap
      var recycledCover = false
      if (coverToSave == null) {
        val ret = MediaMetadataRetriever()
        runCatching {
          ret.setDataSource(context, sourceUriString.toUri())
          coverToSave = ret.getFrameAtTime((probe.durationMs / 3L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          recycledCover = coverToSave != null
        }.also { runCatching { ret.release() } }
      }

      var totalBytes = 0L
      onProgress(40, "نسخ الفيديو داخل حزمة النشر...")
      val videoRes =
        copyStreamToKit(
          context,
          sourceUriString.toUri(),
          "${safeBase}_video.mp4",
          "video/mp4",
          safFolder,
          localDir,
        )
      totalBytes += videoRes.first

      onProgress(65, "حفظ الغلاف cover.jpg...")
      val coverBmp = coverToSave
      val coverRes =
        if (coverBmp != null) {
          val bytes = ByteArrayOutputStream().use { bos ->
            coverBmp.compress(Bitmap.CompressFormat.JPEG, 92, bos)
            bos.toByteArray()
          }
          if (recycledCover) coverBmp.recycle()
          writeBytesToKit(context, bytes, "${safeBase}_cover.jpg", "image/jpeg", safFolder, localDir)
        } else {
          0L to ""
        }
      totalBytes += coverRes.first

      onProgress(85, "حفظ chapters.txt و subtitles.srt...")
      val chaptersRes = writeBytesToKit(context, chaptersText.toByteArray(Charsets.UTF_8), "chapters.txt", "text/plain", safFolder, localDir)
      val srtRes = writeBytesToKit(context, srtText.toByteArray(Charsets.UTF_8), "subtitles.srt", "application/x-subrip", safFolder, localDir)
      totalBytes += chaptersRes.first + srtRes.first

      onProgress(100, "اكتملت حزمة النشر بنجاح")
      PublishKitResult(
        kitFolderName = safFolder?.name ?: kitFolderName,
        kitFolderUriString = safFolder?.uri?.toString() ?: localDir?.let { Uri.fromFile(it).toString() }.orEmpty(),
        videoUriString = videoRes.second,
        coverUriString = coverRes.second,
        chaptersUriString = chaptersRes.second,
        srtUriString = srtRes.second,
        totalSizeBytes = totalBytes,
      )
    }

  suspend fun exportSummaryPdf(
    context: Context,
    health: MediaHealthReport,
    compliance: PlatformComplianceReport?,
    ocrResult: FrameOcrResult?,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      onProgress(15, "توليد صفحات التقرير PDF...")
      val doc = PdfDocument()
      val pageW = 595
      val pageH = 842
      val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
      val c = page.canvas

      c.drawColor(0xFF0E1320.toInt())
      val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5B95C.toInt(); textSize = 20f; isFakeBoldText = true }
      val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF38BDF8.toInt(); textSize = 14f; isFakeBoldText = true }
      val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11.5f }

      var y = 36f
      fun drawRtlParagraph(txt: String, paint: TextPaint, width: Int = pageW - 64) {
        val layout =
          StaticLayout.Builder.obtain(txt, 0, txt.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
        c.save()
        c.translate(32f, y)
        layout.draw(c)
        c.restore()
        y += layout.height + 10f
      }

      drawRtlParagraph("تقرير طبيب الفيديو — تطبيق فيديوهاتك", titlePaint)
      drawRtlParagraph("الملف: ${health.displayName}", bodyPaint)
      drawRtlParagraph(
        "الأبعاد: ${health.effectiveWidth}×${health.effectiveHeight} • FPS: ${health.fps.toInt()} • المدة: ${AutomationOutputStorage.formatClock(health.durationMs)} • الحجم: ${Formatters.formatBytes(health.sizeBytes)}",
        bodyPaint,
      )
      drawRtlParagraph("الترميز: ${health.videoCodecMime} / ${health.audioCodecMime.ifBlank { "بدون صوت" }} • ${health.moovPlacement.labelAr}", bodyPaint)
      drawRtlParagraph("SHA-256: ${health.sha256Hex}", bodyPaint)

      if (compliance != null) {
        y += 6f
        drawRtlParagraph("توافق ${compliance.platform.labelAr}: ${compliance.scorePercent}% (${if (compliance.isReadyToUpload) "جاهز للنشر" else "يحتاج إصلاح"})", headPaint)
        compliance.checks.take(5).forEach { chk ->
          drawRtlParagraph("• [${chk.severity.name}] ${chk.titleAr}: ${chk.detailsAr}", bodyPaint)
        }
      }

      if (ocrResult != null && ocrResult.fullText.isNotBlank()) {
        y += 6f
        drawRtlParagraph("النص المستخرج عبر ML Kit OCR:", headPaint)
        drawRtlParagraph(ocrResult.fullText.take(400), bodyPaint)
      }

      onProgress(65, "استخراج لقطات المعاينة لصفحة التقرير...")
      val ret = MediaMetadataRetriever()
      runCatching {
        ret.setDataSource(context, health.uriString.toUri())
        val thumbW = 166
        val thumbH = 96
        val startY = maxOf(y + 8f, 480f).coerceAtMost(pageH - thumbH * 2f - 40f)
        for (i in 0 until 6) {
          val tsMs = (health.durationMs * (i + 0.5) / 6.0).toLong()
          val frame = ret.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val col = i % 3
          val row = i / 3
          val x = 32f + col * (thumbW + 16f)
          val fy = startY + row * (thumbH + 14f)
          c.drawBitmap(frame, null, RectF(x, fy, x + thumbW, fy + thumbH), null)
          frame.recycle()
        }
      }.also { runCatching { ret.release() } }

      doc.finishPage(page)
      val base = AutomationOutputStorage.sanitizeFileName(health.displayName.substringBeforeLast('.'), "report")
      val tmpPdf = File(context.cacheDir, "${base}_report_${System.currentTimeMillis()}.pdf")
      return@withContext try {
        tmpPdf.outputStream().use { doc.writeTo(it) }
        onProgress(95, "حفظ ملف PDF...")
        OcrAndFrameSheetEngine.persistImageOrDoc(context, tmpPdf, "${base}_doctor_report.pdf", "application/pdf", saveFolderUriString)
      } finally {
        doc.close()
        tmpPdf.delete()
      }
    }

  suspend fun exportSelfContainedHtml5Album(
    context: Context,
    health: MediaHealthReport,
    compliance: PlatformComplianceReport?,
    ocrResult: FrameOcrResult?,
    frameCount: Int = 9,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val ret = MediaMetadataRetriever()
      val base64Frames = mutableListOf<Pair<String, String>>()
      try {
        ret.setDataSource(context, health.uriString.toUri())
        val count = frameCount.coerceIn(4, 16)
        for (i in 0 until count) {
          onProgress(((i * 80) / count).coerceIn(5, 80), "تضمين اللقطة ${i + 1}/$count في ألبوم HTML5...")
          val tsMs = (health.durationMs * (i + 0.5) / count).toLong()
          val raw = ret.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val scaled = Bitmap.createScaledBitmap(raw, 480, (480 * raw.height / raw.width.coerceAtLeast(1)).coerceIn(180, 640), true)
          if (scaled !== raw) raw.recycle()
          val b64 = ByteArrayOutputStream().use { bos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, bos)
            Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
          }
          scaled.recycle()
          base64Frames += AutomationOutputStorage.formatClock(tsMs) to b64
        }
      } finally {
        runCatching { ret.release() }
      }

      val html = buildString {
        appendLine("<!DOCTYPE html>")
        appendLine("<html lang=\"ar\" dir=\"rtl\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        appendLine("<title>${escapeHtml(health.displayName)} — فيديوهاتك</title>")
        appendLine("<style>body{background:#090d16;color:#f1f5f9;font-family:system-ui,-apple-system,sans-serif;margin:0;padding:20px}h1{color:#e5b95c}.card{background:#121928;border:1px solid #26314a;border-radius:14px;padding:16px;margin-bottom:16px}.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:12px}.frame{background:#0f172a;border-radius:10px;overflow:hidden;border:1px solid #334155}.frame img{width:100%;display:block}.cap{padding:8px;font-size:13px;color:#e5b95c;direction:ltr;text-align:center}code{color:#38bdf8;word-break:break-all}</style></head><body>")
        appendLine("<h1>ألبوم تحليل الفيديو — فيديوهاتك</h1>")
        appendLine("<div class=\"card\"><strong>${escapeHtml(health.displayName)}</strong><br>")
        appendLine("الأبعاد: ${health.effectiveWidth}×${health.effectiveHeight} | FPS: ${health.fps.toInt()} | الحجم: ${Formatters.formatBytes(health.sizeBytes)} | الترميز: ${escapeHtml(health.videoCodecMime)}<br>")
        appendLine("<code>SHA-256: ${health.sha256Hex}</code></div>")
        if (compliance != null) {
          appendLine("<div class=\"card\"><strong>توافق ${escapeHtml(compliance.platform.labelAr)}: ${compliance.scorePercent}%</strong><p>${escapeHtml(compliance.safeZoneHintAr)}</p></div>")
        }
        if (ocrResult != null && ocrResult.fullText.isNotBlank()) {
          appendLine("<div class=\"card\"><strong>النص المستخرج (OCR):</strong><pre>${escapeHtml(ocrResult.fullText)}</pre></div>")
        }
        appendLine("<div class=\"grid\">")
        base64Frames.forEach { (stamp, b64) ->
          appendLine("<div class=\"frame\"><img src=\"data:image/jpeg;base64,$b64\"><div class=\"cap\">$stamp</div></div>")
        }
        appendLine("</div></body></html>")
      }

      val base = AutomationOutputStorage.sanitizeFileName(health.displayName.substringBeforeLast('.'), "album")
      val tmpHtml = File(context.cacheDir, "${base}_album_${System.currentTimeMillis()}.html")
      return@withContext try {
        tmpHtml.writeText(html, Charsets.UTF_8)
        onProgress(100, "تم تصدير ألبوم HTML5 الذاتي الاحتواء")
        OcrAndFrameSheetEngine.persistImageOrDoc(context, tmpHtml, "${base}_html5_album.html", "text/html", saveFolderUriString)
      } finally {
        tmpHtml.delete()
      }
    }

  private fun copyStreamToKit(
    context: Context,
    srcUri: Uri,
    fileName: String,
    mime: String,
    safFolder: androidx.documentfile.provider.DocumentFile?,
    localDir: File?,
  ): Pair<Long, String> {
    if (safFolder != null) {
      val doc = safFolder.createFile(mime, fileName)
      if (doc != null) {
        val len =
          runCatching {
            var copied = 0L
            context.contentResolver.openInputStream(srcUri)?.use { inp ->
              context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                copied = inp.copyTo(out)
              }
            }
            copied
          }.getOrDefault(0L)
        if (len > 0L) return len to doc.uri.toString()
      }
    }
    val dir = localDir ?: File(context.getExternalFilesDir(null) ?: context.filesDir, "PublishKits").apply { mkdirs() }
    val dst = File(dir, fileName)
    context.contentResolver.openInputStream(srcUri)?.use { inp -> dst.outputStream().use { inp.copyTo(it) } }
    return dst.length() to Uri.fromFile(dst).toString()
  }

  private fun writeBytesToKit(
    context: Context,
    bytes: ByteArray,
    fileName: String,
    mime: String,
    safFolder: androidx.documentfile.provider.DocumentFile?,
    localDir: File?,
  ): Pair<Long, String> {
    if (safFolder != null) {
      val doc = safFolder.createFile(mime, fileName)
      if (doc != null) {
        val ok =
          runCatching {
            context.contentResolver.openOutputStream(doc.uri)?.use { it.write(bytes) }
            true
          }.getOrDefault(false)
        if (ok) return bytes.size.toLong() to doc.uri.toString()
      }
    }
    val dir = localDir ?: File(context.getExternalFilesDir(null) ?: context.filesDir, "PublishKits").apply { mkdirs() }
    val dst = File(dir, fileName)
    dst.writeBytes(bytes)
    return dst.length() to Uri.fromFile(dst).toString()
  }

  private fun escapeHtml(raw: String): String =
    raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

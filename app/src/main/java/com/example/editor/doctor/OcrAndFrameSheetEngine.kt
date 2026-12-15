package com.example.editor.doctor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Google ML Kit Frame OCR, Sequential Frame Exporter, Contact Sheet, and Sprite Sheet + WebVTT engine.
 */
object OcrAndFrameSheetEngine {

  suspend fun extractFrameOcr(
    context: Context,
    uriString: String,
    timestampMs: Long,
  ): FrameOcrResult? =
    withContext(Dispatchers.IO) {
      val ret = MediaMetadataRetriever()
      val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
      try {
        ret.setDataSource(context, uriString.toUri())
        val bmp = ret.getFrameAtTime(timestampMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          ?: return@withContext null
        val w = bmp.width.coerceAtLeast(1).toFloat()
        val h = bmp.height.coerceAtLeast(1).toFloat()
        val input = InputImage.fromBitmap(bmp, 0)
        val result =
          suspendCancellableCoroutine { cont ->
            recognizer.process(input)
              .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
              .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
          }
        bmp.recycle()
        val blocks =
          result.textBlocks.mapNotNull { blk ->
            val box = blk.boundingBox ?: return@mapNotNull null
            FrameOcrBlock(
              text = blk.text.trim(),
              leftNorm = (box.left / w).coerceIn(0f, 1f),
              topNorm = (box.top / h).coerceIn(0f, 1f),
              rightNorm = (box.right / w).coerceIn(0f, 1f),
              bottomNorm = (box.bottom / h).coerceIn(0f, 1f),
            )
          }
        FrameOcrResult(
          timestampMs = timestampMs,
          fullText = result.text.trim(),
          blocks = blocks,
        )
      } catch (_: Exception) {
        null
      } finally {
        runCatching { recognizer.close() }
        runCatching { ret.release() }
      }
    }

  suspend fun exportSequentialFrames(
    context: Context,
    uriString: String,
    intervalSec: Float,
    maxFrames: Int = 30,
    asPng: Boolean = false,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): FrameExportBundleResult? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, uriString)
      val stepMs = (intervalSec.coerceIn(0.5f, 60f) * 1000f).toLong()
      val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "frames")
      val ext = if (asPng) "png" else "jpg"
      val mime = if (asPng) "image/png" else "image/jpeg"
      val fmt = if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG

      val timestamps = mutableListOf<Long>()
      var t = 0L
      while (t < probe.durationMs && timestamps.size < maxFrames.coerceIn(2, 60)) {
        timestamps += t
        t += stepMs
      }
      if (timestamps.isEmpty()) timestamps += 0L

      val folderName = "${base}_frames_${System.currentTimeMillis()}"
      val safFolder = resolveOrCreateSubfolder(context, saveFolderUriString, folderName)
      val localDir =
        if (safFolder == null) {
          File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir, "Videhatak/$folderName").apply { mkdirs() }
        } else null

      val ret = MediaMetadataRetriever()
      var count = 0
      var totalBytes = 0L
      var firstUri = ""

      try {
        ret.setDataSource(context, uriString.toUri())
        timestamps.forEachIndexed { idx, tsMs ->
          onProgress(((idx * 100) / timestamps.size).coerceIn(5, 95), "استخراج اللقطة ${idx + 1}/${timestamps.size}...")
          val bmp = ret.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@forEachIndexed
          val fileName = String.format(Locale.ENGLISH, "%s_%03d_%02ds.%s", base, idx + 1, (tsMs / 1000L), ext)
          val bytes = writeBitmapToFolder(context, bmp, fmt, if (asPng) 100 else 92, fileName, mime, safFolder, localDir)
          bmp.recycle()
          if (bytes.first > 0L) {
            count++
            totalBytes += bytes.first
            if (firstUri.isEmpty()) firstUri = bytes.second
          }
        }
        onProgress(100, "تم استخراج $count لقطة بنجاح")
        if (count == 0) null
        else FrameExportBundleResult(count, safFolder?.name ?: folderName, firstUri, totalBytes)
      } finally {
        runCatching { ret.release() }
      }
    }

  suspend fun generateContactSheet(
    context: Context,
    uriString: String,
    cols: Int,
    rows: Int,
    health: MediaHealthReport?,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, uriString)
      val c = cols.coerceIn(2, 6)
      val r = rows.coerceIn(2, 6)
      val total = c * r
      val tileW = 320
      val tileH = 180
      val pad = 12
      val headerH = 92
      val sheetW = pad + c * (tileW + pad)
      val sheetH = headerH + r * (tileH + pad) + pad

      val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(sheet)
      canvas.drawColor(0xFF0A0F1D.toInt())

      val titlePaint =
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
          color = 0xFFE5B95C.toInt()
          textSize = 26f
          isFakeBoldText = true
        }
      val metaPaint =
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
          color = 0xFFCBD5E1.toInt()
          textSize = 18f
        }
      val tsBgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xB8000000.toInt() }
      val tsPaint =
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
          color = android.graphics.Color.WHITE
          textSize = 16f
          isFakeBoldText = true
        }
      val borderPaint =
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
          color = 0x55E5B95C
          style = android.graphics.Paint.Style.STROKE
          strokeWidth = 2f
        }

      canvas.drawText(probe.displayName.take(46), pad.toFloat(), 36f, titlePaint)
      val infoStr =
        "${probe.width}x${probe.height} • ${AutomationOutputStorage.formatClock(probe.durationMs)} • ${
          health?.sha256Hex?.take(12)?.let { "SHA256:$it" } ?: ""
        }"
      canvas.drawText(infoStr, pad.toFloat(), 66f, metaPaint)

      val ret = MediaMetadataRetriever()
      val tmpFile = File(context.cacheDir, "contact_${System.currentTimeMillis()}.jpg")
      try {
        ret.setDataSource(context, uriString.toUri())
        for (i in 0 until total) {
          onProgress(((i * 90) / total).coerceIn(5, 90), "توليد مصغرة ${i + 1}/$total...")
          val tsMs = (probe.durationMs * (i + 0.5) / total).toLong().coerceIn(0L, probe.durationMs)
          val frame = ret.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          val col = i % c
          val row = i / c
          val left = pad + col * (tileW + pad)
          val top = headerH + row * (tileH + pad)
          val rect = android.graphics.RectF(left.toFloat(), top.toFloat(), (left + tileW).toFloat(), (top + tileH).toFloat())
          if (frame != null) {
            canvas.drawBitmap(frame, null, rect, null)
            frame.recycle()
          }
          canvas.drawRect(rect, borderPaint)
          val stamp = AutomationOutputStorage.formatClock(tsMs)
          canvas.drawRoundRect(
            android.graphics.RectF(left + 6f, top + tileH - 28f, left + 68f, top + tileH - 6f),
            6f,
            6f,
            tsBgPaint,
          )
          canvas.drawText(stamp, left + 12f, top + tileH - 11f, tsPaint)
        }
        tmpFile.outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "contact")
        val persisted = persistImageOrDoc(context, tmpFile, "${base}_contact_${c}x${r}.jpg", "image/jpeg", saveFolderUriString)
        onProgress(100, "تم إنتاج ورقة المعاينة (${c}x${r})")
        persisted
      } finally {
        sheet.recycle()
        tmpFile.delete()
        runCatching { ret.release() }
      }
    }

  suspend fun generateSpriteSheetAndVtt(
    context: Context,
    uriString: String,
    cols: Int = 5,
    rows: Int = 4,
    tileW: Int = 192,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): SpriteSheetResult? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, uriString)
      val c = cols.coerceIn(2, 8)
      val r = rows.coerceIn(2, 8)
      val tileH = ((tileW * probe.height.toFloat()) / probe.width.coerceAtLeast(1)).roundToInt().coerceIn(80, 240)
      val total = c * r
      val sheet = Bitmap.createBitmap(c * tileW, r * tileH, Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(sheet)
      val vtt = StringBuilder("WEBVTT\n\n")
      val ret = MediaMetadataRetriever()
      val base = AutomationOutputStorage.sanitizeFileName(probe.displayName.substringBeforeLast('.'), "sprite")
      val spriteName = "${base}_sprite_${c}x${r}.jpg"
      val vttName = "${base}_sprites.vtt"
      val tmpImg = File(context.cacheDir, spriteName)
      val tmpVtt = File(context.cacheDir, vttName)

      try {
        ret.setDataSource(context, uriString.toUri())
        for (i in 0 until total) {
          onProgress(((i * 85) / total).coerceIn(5, 85), "تجهيز Sprite ${i + 1}/$total...")
          val sMs = (probe.durationMs * i) / total
          val eMs = (probe.durationMs * (i + 1)) / total
          val frame = ret.getFrameAtTime(((sMs + eMs) / 2L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          val x = (i % c) * tileW
          val y = (i / c) * tileH
          if (frame != null) {
            canvas.drawBitmap(frame, null, android.graphics.Rect(x, y, x + tileW, y + tileH), null)
            frame.recycle()
          }
          vtt.append("${i + 1}\n")
          vtt.append("${formatVttClock(sMs)} --> ${formatVttClock(eMs)}\n")
          vtt.append("$spriteName#xywh=$x,$y,$tileW,$tileH\n\n")
        }
        tmpImg.outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        tmpVtt.writeText(vtt.toString(), Charsets.UTF_8)

        val imgOut = persistImageOrDoc(context, tmpImg, spriteName, "image/jpeg", saveFolderUriString) ?: return@withContext null
        val vttOut = persistImageOrDoc(context, tmpVtt, vttName, "text/vtt", saveFolderUriString)
        onProgress(100, "تم تصدير Sprite Sheet + WebVTT بنجاح")
        SpriteSheetResult(
          imageUriString = imgOut.outputUriString,
          vttUriString = vttOut?.outputUriString ?: "",
          displayName = imgOut.displayName,
          cols = c,
          rows = r,
          tileWidthPx = tileW,
          tileHeightPx = tileH,
          sizeBytes = imgOut.sizeBytes,
        )
      } finally {
        sheet.recycle()
        tmpImg.delete()
        tmpVtt.delete()
        runCatching { ret.release() }
      }
    }

  internal fun resolveOrCreateSubfolder(context: Context, saveFolderUriString: String?, name: String): DocumentFile? {
    if (saveFolderUriString.isNullOrBlank()) return null
    val root = runCatching { DocumentFile.fromTreeUri(context, saveFolderUriString.toUri()) }.getOrNull() ?: return null
    return root.findFile(name)?.takeIf { it.isDirectory } ?: runCatching { root.createDirectory(name) }.getOrNull()
  }

  private fun writeBitmapToFolder(
    context: Context,
    bmp: Bitmap,
    format: Bitmap.CompressFormat,
    quality: Int,
    fileName: String,
    mime: String,
    safFolder: DocumentFile?,
    localDir: File?,
  ): Pair<Long, String> {
    if (safFolder != null) {
      val doc = safFolder.createFile(mime, fileName)
      if (doc != null) {
        val len =
          runCatching {
            val bytes = java.io.ByteArrayOutputStream().use { bos ->
              bmp.compress(format, quality, bos)
              bos.toByteArray()
            }
            context.contentResolver.openOutputStream(doc.uri)?.use { it.write(bytes) }
            bytes.size.toLong()
          }.getOrDefault(0L)
        if (len > 0L) return len to doc.uri.toString()
      }
    }
    val dir = localDir ?: File(context.getExternalFilesDir(null) ?: context.filesDir, "exports").apply { mkdirs() }
    val outFile = File(dir, fileName)
    outFile.outputStream().use { bmp.compress(format, quality, it) }
    return outFile.length() to Uri.fromFile(outFile).toString()
  }

  internal fun persistImageOrDoc(
    context: Context,
    src: File,
    fileName: String,
    mimeType: String,
    saveFolderUriString: String?,
  ): PersistedAutomationOutput? {
    if (!src.exists() || src.length() == 0L) return null
    val isImage = mimeType.startsWith("image/")
    val subfolder = if (isImage) "الصور_والملصقات" else "التقارير_والنصوص"

    if (!saveFolderUriString.isNullOrBlank()) {
      val root = runCatching { DocumentFile.fromTreeUri(context, saveFolderUriString.toUri()) }.getOrNull()
      val targetDir =
        root?.let { r ->
          r.findFile(subfolder)?.takeIf { it.isDirectory }
            ?: runCatching { r.createDirectory(subfolder) }.getOrNull()
            ?: r
        }
      targetDir?.findFile(fileName)?.delete()
      val doc = targetDir?.createFile(mimeType, fileName)
      if (doc != null) {
        val ok =
          runCatching {
            context.contentResolver.openOutputStream(doc.uri)?.use { out ->
              src.inputStream().use { it.copyTo(out) }
            }
            true
          }.getOrDefault(false)
        if (ok) {
          return PersistedAutomationOutput(doc.uri.toString(), doc.name ?: fileName, src.length(), mimeType)
        }
      }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val tableUri =
        if (isImage) MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Downloads.EXTERNAL_CONTENT_URI
      val relRoot =
        if (isImage) Environment.DIRECTORY_PICTURES
        else Environment.DIRECTORY_DOWNLOADS
      val values =
        ContentValues().apply {
          put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
          put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
          put(MediaStore.MediaColumns.RELATIVE_PATH, "$relRoot/فيديوهاتك edge/$subfolder")
          put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
      val mediaUri = runCatching { context.contentResolver.insert(tableUri, values) }.getOrNull()
      if (mediaUri != null) {
        val ok =
          runCatching {
            context.contentResolver.openOutputStream(mediaUri)?.use { out ->
              src.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(mediaUri, values, null, null)
            true
          }.getOrDefault(false)
        if (ok) {
          return PersistedAutomationOutput(mediaUri.toString(), fileName, src.length(), mimeType)
        }
      }
    }

    val exportsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "exports/$subfolder").apply { mkdirs() }
    val dst = File(exportsDir, fileName)
    src.copyTo(dst, overwrite = true)
    return PersistedAutomationOutput(Uri.fromFile(dst).toString(), dst.name, dst.length(), mimeType, dst.absolutePath)
  }

  private fun formatVttClock(ms: Long): String {
    val total = ms.coerceAtLeast(0L)
    val h = total / 3_600_000L
    val m = (total % 3_600_000L) / 60_000L
    val s = (total % 60_000L) / 1000L
    val mmm = total % 1000L
    return String.format(Locale.ENGLISH, "%02d:%02d:%02d.%03d", h, m, s, mmm)
  }
}

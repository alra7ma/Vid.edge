package com.example.network

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.domain.util.Formatters
import com.example.domain.util.StoragePreflightGuard
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Embedded HTTP/1.1 Wi-Fi Studio Portal & Media Streamer.
 * Supports:
 * - RTL Arabic web control panel (GET /)
 * - Byte-range video streaming & downloading for PCs and DLNA Smart TVs (GET /media/{id})
 * - Uploading videos from PC straight into phone storage + Room index (POST /upload?name=...)
 * - Remote Download Queue submission from PC browser (POST /api/queue-download)
 */
class LocalWifiHttpServer(
  private val context: Context,
  private val mediaRepository: MediaRepository,
  private val studioDao: StudioDao,
  private val mediaDao: MediaAndSystemDao,
  private val settingsRepository: SettingsRepository,
) {
  private var serverSocket: ServerSocket? = null
  private var acceptJob: Job? = null
  private val secureRandom = SecureRandom()
  private val connectionPermits = Semaphore(MAX_CONCURRENT_CLIENTS)

  @Volatile var activePort: Int = 0
    private set

  @Volatile var activeToken: String = ""
    private set

  val isRunning: Boolean
    get() = serverSocket?.isClosed == false

  fun start(scope: CoroutineScope, preferredPort: Int = 8787): Int {
    if (isRunning && activePort > 0) return activePort
    val tokenBytes = ByteArray(16).also { secureRandom.nextBytes(it) }
    activeToken = tokenBytes.joinToString("") { "%02x".format(it) }

    val socket =
      runCatching { ServerSocket(preferredPort) }
        .getOrElse { ServerSocket(0) }
    serverSocket = socket
    activePort = socket.localPort

    acceptJob =
      scope.launch(Dispatchers.IO) {
        while (isActive && !socket.isClosed) {
          val client = runCatching { socket.accept() }.getOrNull() ?: break
          if (!connectionPermits.tryAcquire()) {
            runCatching { client.close() }
            continue
          }
          launch(Dispatchers.IO) {
            try {
              handleClient(client)
            } catch (ce: CancellationException) {
              throw ce
            } catch (_: Exception) {
              // Ignore malformed/aborted client connection
            } finally {
              connectionPermits.release()
            }
          }
        }
      }
    return activePort
  }

  fun stop() {
    acceptJob?.cancel()
    acceptJob = null
    runCatching { serverSocket?.close() }
    serverSocket = null
    activePort = 0
    activeToken = ""
  }

  private suspend fun handleClient(socket: Socket) {
    socket.use { client ->
      client.soTimeout = 30_000
      val input = BufferedInputStream(client.getInputStream())
      val output = client.getOutputStream()

      val requestLine = readLineAscii(input) ?: return
      val parts = requestLine.split(" ")
      if (parts.size < 2) return
      val method = parts[0].uppercase()
      val rawTarget = parts[1]

      val headers = mutableMapOf<String, String>()
      var headerCount = 0
      while (headerCount < 64) {
        val line = readLineAscii(input) ?: break
        if (line.isEmpty()) break
        headerCount++
        val colon = line.indexOf(':')
        if (colon > 0) {
          val k = line.substring(0, colon).trim().lowercase()
          val v = line.substring(colon + 1).trim()
          headers[k] = v
        }
      }

      val path = rawTarget.substringBefore('?')
      val query = rawTarget.substringAfter('?', "")
      val expectedToken = activeToken
      val providedToken = parseQueryParam(query, "token") ?: headers["x-videhatak-token"]
      if (!isTokenValid(providedToken, expectedToken)) {
        sendTextResponse(
          output,
          401,
          "application/json; charset=utf-8",
          """{"ok":false,"error":"Unauthorized"}""",
        )
        return
      }

      when {
        method == "GET" && path == "/" -> {
          val media = mediaRepository.allMediaFlow.first()
          val projects = studioDao.observeProjects().first()
          val downloads = studioDao.observeDownloadRecords().first()
          val html = buildPortalHtml(media, projects.size, downloads, expectedToken)
          sendTextResponse(output, 200, "text/html; charset=utf-8", html)
        }

        method == "GET" && path == "/api/status" -> {
          val media = mediaRepository.allMediaFlow.first()
          val downloads = studioDao.observeDownloadRecords().first()
          val json =
            JSONObject().apply {
              put("mediaCount", media.size)
              put(
                "downloads",
                JSONArray().apply {
                  downloads.take(20).forEach { dl ->
                    put(
                      JSONObject().apply {
                        put("id", dl.id)
                        put("title", dl.title)
                        put("url", dl.sourceUrl)
                        put("status", dl.status)
                        put("quality", dl.qualityLabel)
                      }
                    )
                  }
                },
              )
            }
          sendTextResponse(output, 200, "application/json; charset=utf-8", json.toString())
        }

        method == "GET" && path.startsWith("/media/") -> {
          val id = path.removePrefix("/media/").substringBefore('/').toLongOrNull()
          val asset =
            if (id != null) mediaRepository.allMediaFlow.first().firstOrNull { it.id == id }
            else null
          if (asset == null) {
            sendTextResponse(output, 404, "text/plain; charset=utf-8", "Not Found")
          } else {
            streamMediaAsset(output, asset, headers["range"])
          }
        }

        method == "POST" && path == "/upload" -> {
          val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
          val fileNameParam = parseQueryParam(query, "name") ?: "pc_upload_${System.currentTimeMillis()}.mp4"
          handleUpload(input, output, fileNameParam, contentLength)
        }

        method == "POST" && path == "/api/queue-download" -> {
          val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 65536) ?: 0
          val bodyBytes = readFixedBytes(input, contentLength)
          val bodyText = String(bodyBytes, StandardCharsets.UTF_8)
          handleRemoteQueueSubmission(output, bodyText)
        }

        else -> {
          sendTextResponse(output, 404, "text/plain; charset=utf-8", "Route not found")
        }
      }
    }
  }

  private suspend fun handleUpload(
    input: InputStream,
    output: OutputStream,
    rawFileName: String,
    contentLength: Long,
  ) {
    if (contentLength <= 0L) {
      sendTextResponse(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"empty body"}""")
      return
    }
    if (contentLength > MAX_UPLOAD_BYTES) {
      sendTextResponse(output, 413, "application/json; charset=utf-8", """{"ok":false,"error":"payload too large"}""")
      return
    }
    val preflight = StoragePreflightGuard.checkStorageForTask(context, contentLength)
    if (!preflight.hasEnoughSpace) {
      sendTextResponse(output, 413, "application/json; charset=utf-8", """{"ok":false,"error":"insufficient storage"}""")
      return
    }

    val safeName = sanitizeUploadFileName(rawFileName)
    val saveFolder = settingsRepository.settingsFlow.first().saveFolderUri
    val tempFile = File(context.cacheDir, "wifi_up_${System.currentTimeMillis()}_$safeName")

    var remaining = contentLength
    val buffer = ByteArray(64 * 1024)
    try {
      tempFile.outputStream().use { out ->
        while (remaining > 0L) {
          val toRead = minOf(buffer.size.toLong(), remaining).toInt()
          val read = input.read(buffer, 0, toRead)
          if (read <= 0) break
          out.write(buffer, 0, read)
          remaining -= read
        }
      }
      if (remaining > 0L || !tempFile.exists() || tempFile.length() == 0L) {
        tempFile.delete()
        sendTextResponse(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"incomplete upload"}""")
        return
      }

      val finalUri: Uri =
        if (!saveFolder.isNullOrBlank()) {
          val tree = runCatching { DocumentFile.fromTreeUri(context, saveFolder.toUri()) }.getOrNull()
          val doc = tree?.createFile("video/mp4", safeName)
          if (doc != null) {
            runCatching {
              context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                tempFile.inputStream().use { it.copyTo(out) }
              }
            }
            tempFile.delete()
            doc.uri
          } else {
            moveToAppUploads(tempFile, safeName)
          }
        } else {
          moveToAppUploads(tempFile, safeName)
        }

      mediaRepository.importPickedVideos(listOf(finalUri))
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "WIFI",
          title = "استقبال فيديو عبر Wi-Fi",
          details = safeName,
          status = "SUCCESS",
          bytesProcessed = contentLength,
        )
      )
      val responseJson = JSONObject().put("ok", true).put("name", safeName).toString()
      sendTextResponse(output, 200, "application/json; charset=utf-8", responseJson)
    } catch (ce: CancellationException) {
      tempFile.delete()
      throw ce
    } catch (e: Exception) {
      tempFile.delete()
      throw e
    }
  }

  private fun moveToAppUploads(tempFile: File, safeName: String): Uri {
    val uploadsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "wifi_uploads").apply { mkdirs() }
    val dest = File(uploadsDir, safeName)
    val uploadsCanonical = uploadsDir.canonicalPath
    val destCanonical = dest.canonicalPath
    require(destCanonical.startsWith(uploadsCanonical + File.separator)) {
      "Invalid destination path outside uploads directory"
    }
    tempFile.copyTo(dest, overwrite = true)
    tempFile.delete()
    return Uri.fromFile(dest)
  }

  private suspend fun handleRemoteQueueSubmission(output: OutputStream, bodyText: String) {
    val json = runCatching { JSONObject(bodyText) }.getOrNull()
    val url = json?.optString("url")?.trim().orEmpty()
    val title = json?.optString("title")?.trim().orEmpty().ifEmpty { url.take(42) }
    val quality = json?.optString("quality")?.trim().orEmpty().ifEmpty { "1080p" }

    if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
      sendTextResponse(
        output,
        400,
        "application/json; charset=utf-8",
        """{"ok":false,"error":"Invalid URL"}""",
      )
      return
    }

    val recId =
      studioDao.insertDownloadRecord(
        DownloadRecordEntity(
          sourceUrl = url,
          canonicalUrl = url,
          title = title,
          platform = "REMOTE_WIFI",
          qualityLabel = quality,
          format = "MP4",
          status = "QUEUED",
        )
      )
    val settings = settingsRepository.settingsFlow.first()
    val workId = com.example.download.DownloadWorkCoordinator.enqueueDownload(context, recId, settings)
    studioDao.updateDownloadWorkId(recId, workId.toString())
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "WIFI",
        title = "إضافة رابط عن بُعد لطابور التنزيل",
        details = "$title ($quality)",
        status = "SUCCESS",
      )
    )
    sendTextResponse(output, 200, "application/json; charset=utf-8", """{"ok":true}""")
  }

  private fun streamMediaAsset(output: OutputStream, asset: MediaAsset, rangeHeader: String?) {
    val uri = asset.uriString.toUri()
    val totalLength =
      if (asset.sizeBytes > 0L) asset.sizeBytes
      else {
        runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L }
          .getOrDefault(0L)
      }

    val mime = asset.mimeType.ifBlank { "video/mp4" }

    if (rangeHeader != null && rangeHeader.startsWith("bytes=") && totalLength > 0L) {
      val spec = rangeHeader.removePrefix("bytes=").split("-")
      val start = spec.getOrNull(0)?.toLongOrNull()?.coerceIn(0L, totalLength - 1) ?: 0L
      val end =
        spec.getOrNull(1)?.toLongOrNull()?.coerceIn(start, totalLength - 1) ?: (totalLength - 1)
      val chunkLen = (end - start) + 1L

      val header =
        "HTTP/1.1 206 Partial Content\r\n" +
          "Content-Type: $mime\r\n" +
          "Accept-Ranges: bytes\r\n" +
          "Content-Range: bytes $start-$end/$totalLength\r\n" +
          "Content-Length: $chunkLen\r\n" +
          "Connection: close\r\n\r\n"
      output.write(header.toByteArray(StandardCharsets.US_ASCII))

      context.contentResolver.openInputStream(uri)?.use { stream ->
        skipFully(stream, start)
        copyLimited(stream, output, chunkLen)
      }
      output.flush()
    } else {
      val lenHeader = if (totalLength > 0L) "Content-Length: $totalLength\r\n" else ""
      val header =
        "HTTP/1.1 200 OK\r\n" +
          "Content-Type: $mime\r\n" +
          "Accept-Ranges: bytes\r\n" +
          lenHeader +
          "Connection: close\r\n\r\n"
      output.write(header.toByteArray(StandardCharsets.US_ASCII))
      context.contentResolver.openInputStream(uri)?.use { stream ->
        stream.copyTo(output, 64 * 1024)
      }
      output.flush()
    }
  }

  private fun skipFully(stream: InputStream, bytesToSkip: Long) {
    var remaining = bytesToSkip
    val discard = ByteArray(16 * 1024)
    while (remaining > 0L) {
      val skipped = stream.skip(remaining)
      if (skipped > 0L) {
        remaining -= skipped
      } else {
        val read = stream.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
        if (read <= 0) break
        remaining -= read
      }
    }
  }

  private fun copyLimited(input: InputStream, output: OutputStream, bytesToCopy: Long) {
    var remaining = bytesToCopy
    val buffer = ByteArray(64 * 1024)
    while (remaining > 0L) {
      val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
      if (read <= 0) break
      output.write(buffer, 0, read)
      remaining -= read
    }
  }

  private fun sendTextResponse(
    output: OutputStream,
    code: Int,
    contentType: String,
    body: String,
  ) {
    val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
    val reason =
      when (code) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        413 -> "Payload Too Large"
        else -> "Not Found"
      }
    val headers =
      "HTTP/1.1 $code $reason\r\n" +
        "Content-Type: $contentType\r\n" +
        "Content-Length: ${bodyBytes.size}\r\n" +
        "Connection: close\r\n\r\n"
    output.write(headers.toByteArray(StandardCharsets.US_ASCII))
    output.write(bodyBytes)
    output.flush()
  }

  private fun readLineAscii(input: InputStream): String? {
    val bos = ByteArrayOutputStream()
    var b = input.read()
    if (b == -1) return null
    while (b != -1) {
      if (b == '\n'.code) break
      if (b != '\r'.code && bos.size() < 8192) bos.write(b)
      b = input.read()
    }
    return bos.toString(StandardCharsets.US_ASCII.name())
  }

  private fun readFixedBytes(input: InputStream, count: Int): ByteArray {
    val data = ByteArray(count)
    var readTotal = 0
    while (readTotal < count) {
      val r = input.read(data, readTotal, count - readTotal)
      if (r <= 0) break
      readTotal += r
    }
    return if (readTotal == count) data else data.copyOf(readTotal)
  }

  private fun parseQueryParam(query: String, key: String): String? {
    if (query.isBlank()) return null
    for (pair in query.split('&')) {
      val idx = pair.indexOf('=')
      if (idx > 0 && pair.substring(0, idx) == key) {
        return runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()
      }
    }
    return null
  }

  private fun buildPortalHtml(
    media: List<MediaAsset>,
    projectsCount: Int,
    downloads: List<com.example.data.local.db.entity.DownloadRecordEntity>,
    token: String,
  ): String {
    val safeToken = escapeHtml(token)
    val mediaRows =
      if (media.isEmpty()) {
        "<p style='color:#94a3b8'>لا توجد فيديوهات مفهرسة على الهاتف حالياً.</p>"
      } else {
        media.joinToString("\n") { item ->
          """
          <div class='card'>
            <div class='row'>
              <div>
                <strong>${escapeHtml(item.displayName)}</strong>
                <div class='meta'>${item.resolutionLabel} · ${Formatters.formatBytes(item.sizeBytes)} · ${Formatters.formatDuration(item.durationMs)}</div>
              </div>
              <a class='btn' href='/media/${item.id}?token=$safeToken' download='${escapeHtml(item.displayName)}'>تنزيل</a>
            </div>
            <video controls preload='none' src='/media/${item.id}?token=$safeToken'></video>
          </div>
          """.trimIndent()
        }
      }

    val queueRows =
      if (downloads.isEmpty()) {
        "<p style='color:#94a3b8'>طابور التنزيلات عن بُعد فارغ.</p>"
      } else {
        downloads.take(10).joinToString("\n") { dl ->
          "<div class='qitem'><span>${escapeHtml(dl.title)} (${escapeHtml(dl.qualityLabel)})</span><span class='badge'>${escapeHtml(dl.status)}</span></div>"
        }
      }

    return """
      <!doctype html>
      <html lang="ar" dir="rtl">
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width,initial-scale=1" />
        <title>بوابة فيديوهاتك اللاسلكية</title>
        <style>
          body{font-family:system-ui,-apple-system,sans-serif;background:#090d16;color:#f1f5f9;margin:0;padding:24px;}
          .wrap{max-width:920px;margin:0 auto;display:grid;gap:18px;}
          .hero{background:#111827;border:1px solid #2b3954;border-radius:16px;padding:20px;}
          h1{margin:0 0 6px;color:#e5b95c;font-size:24px;}
          .card{background:#172033;border:1px solid #2b3954;border-radius:14px;padding:16px;margin-bottom:10px;}
          .row{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:10px;}
          .meta{color:#94a3b8;font-size:13px;direction:ltr;unicode-bidi:isolate;text-align:right;}
          video{width:100%;max-height:280px;border-radius:10px;background:#000;}
          .btn{background:#e5b95c;color:#1d1500;padding:8px 16px;border-radius:10px;text-decoration:none;font-weight:700;border:none;cursor:pointer;}
          input,select{width:100%;box-sizing:border-box;padding:10px;border-radius:10px;border:1px solid #2b3954;background:#090d16;color:#fff;margin-bottom:10px;}
          .qitem{display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid #233048;}
          .badge{background:#0e344a;color:#38bdf8;padding:3px 10px;border-radius:999px;font-size:12px;}
        </style>
      </head>
      <body>
        <div class="wrap">
          <div class="hero">
            <h1>بوابة فيديوهاتك عبر Wi-Fi</h1>
            <p>مشاركة وتنزيل الفيديوهات (${media.size})، المشاريع ($projectsCount)، والتحكم بطابور التحميل عن بُعد.</p>
          </div>
          <div class="card">
            <h3>رفع فيديو من الكمبيوتر إلى الهاتف</h3>
            <input type="file" id="upFile" accept="video/*" />
            <button class="btn" onclick="uploadVideo()">بدء الرفع اللاسلكي</button>
            <p id="upStatus"></p>
          </div>
          <div class="card">
            <h3>إرسال رابط تحميل عن بُعد إلى الهاتف (Remote Download Queue)</h3>
            <input type="url" id="dlUrl" placeholder="https://example.com/video.mp4" dir="ltr" />
            <input type="text" id="dlTitle" placeholder="عنوان الفيديو (اختياري)" />
            <select id="dlQuality"><option value="1080p">1080p</option><option value="4K">4K</option><option value="720p">720p</option></select>
            <button class="btn" onclick="queueDownload()">إرسال لطابور الهاتف</button>
            <p id="dlStatus"></p>
            <div style="margin-top:12px;">$queueRows</div>
          </div>
          <div>
            <h3>الفيديوهات المتاحة على الهاتف</h3>
            $mediaRows
          </div>
        </div>
        <script>
          const portalToken = ${JSONObject.quote(token)};
          async function uploadVideo() {
            const f = document.getElementById('upFile').files[0];
            if (!f) { alert('اختر ملف فيديو أولاً'); return; }
            const st = document.getElementById('upStatus');
            st.textContent = 'جارٍ الرفع...';
            const res = await fetch('/upload?name=' + encodeURIComponent(f.name) + '&token=' + encodeURIComponent(portalToken), { method: 'POST', body: f });
            st.textContent = res.ok ? 'تم الرفع وفهرسة الفيديو على الهاتف!' : 'فشل الرفع';
            if (res.ok) setTimeout(() => location.reload(), 900);
          }
          async function queueDownload() {
            const url = document.getElementById('dlUrl').value.trim();
            const title = document.getElementById('dlTitle').value.trim();
            const quality = document.getElementById('dlQuality').value;
            const st = document.getElementById('dlStatus');
            const res = await fetch('/api/queue-download?token=' + encodeURIComponent(portalToken), {
              method: 'POST',
              headers: {'Content-Type': 'application/json'},
              body: JSON.stringify({ url, title, quality })
            });
            st.textContent = res.ok ? 'تمت إضافة الرابط لطابور الهاتف!' : 'تحقق من صحة الرابط';
            if (res.ok) setTimeout(() => location.reload(), 800);
          }
        </script>
      </body>
      </html>
    """.trimIndent()
  }

  private fun escapeHtml(text: String): String =
    text
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#39;")

  companion object {
    private const val MAX_CONCURRENT_CLIENTS = 12
    private const val MAX_UPLOAD_BYTES = 2L * 1024L * 1024L * 1024L

    internal fun isTokenValid(providedToken: String?, expectedToken: String): Boolean {
      if (providedToken.isNullOrBlank() || expectedToken.isBlank()) return false
      return MessageDigest.isEqual(
        providedToken.toByteArray(StandardCharsets.UTF_8),
        expectedToken.toByteArray(StandardCharsets.UTF_8),
      )
    }

    internal fun sanitizeUploadFileName(rawFileName: String): String {
      val baseName = rawFileName.substringAfterLast('/').substringAfterLast('\\')
      val cleaned =
        baseName
          .replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF-]"), "_")
          .replace(Regex("\\.{2,}"), ".")
          .trim('.', ' ', '_')
          .take(120)
      return if (cleaned.isBlank() || cleaned.none { it.isLetterOrDigit() }) {
        "upload_${System.currentTimeMillis()}.mp4"
      } else {
        cleaned
      }
    }
  }
}

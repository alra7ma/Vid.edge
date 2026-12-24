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
import com.example.domain.util.StoragePreflightGuard
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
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

      val requestLine = LocalWifiPortalSupport.readLineAscii(input) ?: return
      val parts = requestLine.split(" ")
      if (parts.size < 2) return
      val method = parts[0].uppercase()
      val rawTarget = parts[1]

      val headers = mutableMapOf<String, String>()
      var headerCount = 0
      while (headerCount < 64) {
        val line = LocalWifiPortalSupport.readLineAscii(input) ?: break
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
      val providedToken = LocalWifiPortalSupport.parseQueryParam(query, "token") ?: headers["x-videhatak-token"]
      if (!isTokenValid(providedToken, expectedToken)) {
        LocalWifiPortalSupport.sendTextResponse(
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
          val html = LocalWifiPortalSupport.buildPortalHtml(media, projects.size, downloads, expectedToken)
          LocalWifiPortalSupport.sendTextResponse(output, 200, "text/html; charset=utf-8", html)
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
          LocalWifiPortalSupport.sendTextResponse(output, 200, "application/json; charset=utf-8", json.toString())
        }

        method == "GET" && path.startsWith("/media/") -> {
          val id = path.removePrefix("/media/").substringBefore('/').toLongOrNull()
          val asset =
            if (id != null) mediaRepository.allMediaFlow.first().firstOrNull { it.id == id }
            else null
          if (asset == null) {
            LocalWifiPortalSupport.sendTextResponse(output, 404, "text/plain; charset=utf-8", "Not Found")
          } else {
            streamMediaAsset(output, asset, headers["range"])
          }
        }

        method == "POST" && path == "/upload" -> {
          val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
          val fileNameParam = LocalWifiPortalSupport.parseQueryParam(query, "name") ?: "pc_upload_${System.currentTimeMillis()}.mp4"
          handleUpload(input, output, fileNameParam, contentLength)
        }

        method == "POST" && path == "/api/queue-download" -> {
          val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 65536) ?: 0
          val bodyBytes = LocalWifiPortalSupport.readFixedBytes(input, contentLength)
          val bodyText = String(bodyBytes, StandardCharsets.UTF_8)
          handleRemoteQueueSubmission(output, bodyText)
        }

        else -> {
          LocalWifiPortalSupport.sendTextResponse(output, 404, "text/plain; charset=utf-8", "Route not found")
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
      LocalWifiPortalSupport.sendTextResponse(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"empty body"}""")
      return
    }
    if (contentLength > MAX_UPLOAD_BYTES) {
      LocalWifiPortalSupport.sendTextResponse(output, 413, "application/json; charset=utf-8", """{"ok":false,"error":"payload too large"}""")
      return
    }
    val preflight = StoragePreflightGuard.checkStorageForTask(context, contentLength)
    if (!preflight.hasEnoughSpace) {
      LocalWifiPortalSupport.sendTextResponse(output, 413, "application/json; charset=utf-8", """{"ok":false,"error":"insufficient storage"}""")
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
        LocalWifiPortalSupport.sendTextResponse(output, 400, "application/json; charset=utf-8", """{"ok":false,"error":"incomplete upload"}""")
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
      LocalWifiPortalSupport.sendTextResponse(output, 200, "application/json; charset=utf-8", responseJson)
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
      LocalWifiPortalSupport.sendTextResponse(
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
    LocalWifiPortalSupport.sendTextResponse(output, 200, "application/json; charset=utf-8", """{"ok":true}""")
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
        LocalWifiPortalSupport.skipFully(stream, start)
        LocalWifiPortalSupport.copyLimited(stream, output, chunkLen)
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

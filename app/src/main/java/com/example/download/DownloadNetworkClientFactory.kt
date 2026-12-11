package com.example.download

import com.example.domain.model.AppSettings
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps

data class DownloadNetworkConfig(
  val proxyHost: String = "",
  val proxyPort: Int = 0,
  val dnsOverHttpsEnabled: Boolean = false,
  val userAgent: String = "",
  val referer: String = "",
  val cookieHeader: String = "",
  val speedLimitKbps: Int = 0,
) {
  companion object {
    const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun fromSettings(settings: AppSettings, cookieHeader: String = ""): DownloadNetworkConfig =
      DownloadNetworkConfig(
        proxyHost = settings.proxyHost,
        proxyPort = settings.proxyPort,
        dnsOverHttpsEnabled = settings.dnsOverHttpsEnabled,
        userAgent = settings.customUserAgent.ifBlank { DEFAULT_USER_AGENT },
        referer = settings.customReferer,
        cookieHeader = cookieHeader,
        speedLimitKbps = settings.speedLimitKbps,
      )
  }
}

data class DirectProbeResult(
  val finalUrl: String,
  val contentLength: Long,
  val supportsByteRange: Boolean,
  val mimeType: String,
  val suggestedFileName: String,
)

data class ByteRangeDownloadResult(
  val file: File,
  val bytesDownloaded: Long,
  val totalExpectedBytes: Long,
  val integrityVerified: Boolean,
  val resumedFromBytes: Long,
)

/**
 * OkHttp network client builder & utilities supporting:
 * - Proxy (HTTP) & DNS-over-HTTPS (Cloudflare DoH)
 * - Custom User-Agent, Referer, Cookie headers
 * - Automatic short-link unshortening / redirect expansion
 * - Byte-Range resumable direct downloads with speed throttling and size integrity checks
 * - Pure URL extraction from video descriptions & .txt batch files
 */
object DownloadNetworkClientFactory {

  private val urlExtractorRegex =
    Regex("""https?://[^\s<>"'\)\]]+""", RegexOption.IGNORE_CASE)

  fun buildClient(config: DownloadNetworkConfig): OkHttpClient {
    val builder =
      OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)

    if (config.proxyHost.isNotBlank() && config.proxyPort in 1..65535) {
      builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(config.proxyHost, config.proxyPort)))
    }

    if (config.dnsOverHttpsEnabled) {
      val bootstrap =
        OkHttpClient.Builder()
          .connectTimeout(10, TimeUnit.SECONDS)
          .readTimeout(10, TimeUnit.SECONDS)
          .build()
      val doh =
        DnsOverHttps.Builder()
          .client(bootstrap)
          .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
          .bootstrapDnsHosts(
            InetAddress.getByName("1.1.1.1"),
            InetAddress.getByName("1.0.0.1"),
          )
          .build()
      builder.dns(doh)
    }

    builder.addInterceptor { chain ->
      val reqBuilder = chain.request().newBuilder()
      val ua = config.userAgent.ifBlank { DownloadNetworkConfig.DEFAULT_USER_AGENT }
      reqBuilder.header("User-Agent", ua)
      if (config.referer.isNotBlank()) {
        reqBuilder.header("Referer", config.referer)
      }
      if (config.cookieHeader.isNotBlank()) {
        reqBuilder.header("Cookie", config.cookieHeader)
      }
      chain.proceed(reqBuilder.build())
    }

    return builder.build()
  }

  suspend fun resolveExpandedUrl(url: String, config: DownloadNetworkConfig): String =
    withContext(Dispatchers.IO) {
      val trimmed = url.trim()
      if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return@withContext trimmed

      val client = buildClient(config)
      runCatching {
        val headReq = Request.Builder().url(trimmed).head().build()
        client.newCall(headReq).execute().use { resp ->
          return@withContext resp.request.url.toString()
        }
      }.getOrElse {
        runCatching {
          val getReq =
            Request.Builder()
              .url(trimmed)
              .header("Range", "bytes=0-0")
              .get()
              .build()
          client.newCall(getReq).execute().use { resp ->
            resp.request.url.toString()
          }
        }.getOrDefault(trimmed)
      }
    }

  suspend fun probeDirectUrl(url: String, config: DownloadNetworkConfig): DirectProbeResult =
    withContext(Dispatchers.IO) {
      val client = buildClient(config)
      val headRes =
        runCatching {
          val req = Request.Builder().url(url).head().build()
          client.newCall(req).execute().use { resp ->
            val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            val mime = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
            val disposition = resp.header("Content-Disposition").orEmpty()
            val finalUrl = resp.request.url.toString()
            DirectProbeResult(
              finalUrl = finalUrl,
              contentLength = len,
              supportsByteRange = acceptRanges,
              mimeType = mime,
              suggestedFileName = extractFileName(disposition, finalUrl),
            )
          }
        }.getOrNull()

      if (headRes != null && (headRes.contentLength > 0L || headRes.mimeType.isNotEmpty())) {
        return@withContext headRes
      }

      runCatching {
        val req = Request.Builder().url(url).header("Range", "bytes=0-1").get().build()
        client.newCall(req).execute().use { resp ->
          val contentRange = resp.header("Content-Range").orEmpty()
          val totalFromRange = contentRange.substringAfter('/', "").toLongOrNull() ?: -1L
          val len =
            if (totalFromRange > 0L) totalFromRange
            else resp.header("Content-Length")?.toLongOrNull() ?: -1L
          val mime = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
          val finalUrl = resp.request.url.toString()
          DirectProbeResult(
            finalUrl = finalUrl,
            contentLength = len,
            supportsByteRange = resp.code == 206 || contentRange.isNotEmpty(),
            mimeType = mime,
            suggestedFileName = extractFileName(resp.header("Content-Disposition").orEmpty(), finalUrl),
          )
        }
      }.getOrElse {
        DirectProbeResult(
          finalUrl = url,
          contentLength = -1L,
          supportsByteRange = false,
          mimeType = "",
          suggestedFileName = extractFileName("", url),
        )
      }
    }

  suspend fun downloadDirectWithByteRangeResume(
    url: String,
    partFile: File,
    finalFile: File,
    config: DownloadNetworkConfig,
    onProgress: suspend (downloaded: Long, total: Long, speedBytesPerSec: Long) -> Unit,
  ): ByteRangeDownloadResult =
    withContext(Dispatchers.IO) {
      val client = buildClient(config)
      val existingBytes = if (partFile.exists()) partFile.length() else 0L

      val reqBuilder = Request.Builder().url(url).get()
      if (existingBytes > 0L) {
        reqBuilder.header("Range", "bytes=$existingBytes-")
      }

      client.newCall(reqBuilder.build()).execute().use { response ->
        if (!response.isSuccessful && response.code != 206) {
          throw IllegalStateException("HTTP ${response.code}: تعذر تنزيل الملف")
        }

        val isPartial = response.code == 206 && existingBytes > 0L
        val resumedOffset = if (isPartial) existingBytes else 0L
        if (!isPartial && partFile.exists()) {
          partFile.delete()
        }

        val body = response.body ?: throw IllegalStateException("استجابة فارغة من الخادم")
        val contentRangeTotal =
          response.header("Content-Range")?.substringAfter('/', "")?.toLongOrNull() ?: -1L
        val bodyLen = body.contentLength()
        val expectedTotal =
          when {
            contentRangeTotal > 0L -> contentRangeTotal
            bodyLen > 0L && isPartial -> resumedOffset + bodyLen
            bodyLen > 0L -> bodyLen
            else -> -1L
          }

        var downloaded = resumedOffset
        val buffer = ByteArray(32 * 1024)
        var windowBytes = 0L
        var windowStartMs = System.currentTimeMillis()
        var lastReportMs = windowStartMs

        val limitBytesPerSec =
          if (config.speedLimitKbps > 0) config.speedLimitKbps.toLong() * 1024L else 0L

        body.byteStream().use { input ->
          FileOutputStream(partFile, isPartial).use { output ->
            while (true) {
              coroutineContext.ensureActive()
              val read = input.read(buffer)
              if (read == -1) break
              output.write(buffer, 0, read)
              downloaded += read
              windowBytes += read

              val now = System.currentTimeMillis()
              val elapsedMs = (now - windowStartMs).coerceAtLeast(1L)

              // Speed limiting throttle
              if (limitBytesPerSec > 0L) {
                val expectedElapsedMs = (windowBytes * 1000L) / limitBytesPerSec
                if (expectedElapsedMs > elapsedMs) {
                  val sleepMs = (expectedElapsedMs - elapsedMs).coerceAtMost(500L)
                  try {
                    delay(sleepMs)
                  } catch (ce: CancellationException) {
                    throw ce
                  }
                }
              }

              if (now - lastReportMs >= 450L) {
                val sec = ((now - windowStartMs).coerceAtLeast(1L)) / 1000.0
                val speed = (windowBytes / sec).toLong()
                onProgress(downloaded, expectedTotal, speed)
                lastReportMs = now
                if (now - windowStartMs >= 2000L) {
                  windowBytes = 0L
                  windowStartMs = now
                }
              }
            }
            output.flush()
          }
        }

        val actualSize = partFile.length()
        val integrityOk = expectedTotal <= 0L || actualSize == expectedTotal
        if (!integrityOk) {
          throw IllegalStateException(
            "عدم تطابق حجم الملف ($actualSize من $expectedTotal بايت)"
          )
        }

        partFile.copyTo(finalFile, overwrite = true)
        partFile.delete()
        onProgress(actualSize, if (expectedTotal > 0L) expectedTotal else actualSize, 0L)

        ByteRangeDownloadResult(
          file = finalFile,
          bytesDownloaded = actualSize,
          totalExpectedBytes = if (expectedTotal > 0L) expectedTotal else actualSize,
          integrityVerified = integrityOk,
          resumedFromBytes = resumedOffset,
        )
      }
    }

  fun extractLinksFromDescription(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    return urlExtractorRegex
      .findAll(text)
      .map { it.value.trimEnd('.', ',', '،', ';', '؛', ')', ']', '»', '«') }
      .distinct()
      .toList()
  }

  fun parseBatchUrlsFromText(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    return text
      .lines()
      .map { it.trim() }
      .filter { it.isNotEmpty() && !it.startsWith("#") }
      .flatMap { line ->
        val found =
          urlExtractorRegex
            .findAll(line)
            .map { it.value.trimEnd('.', ',', '،', ';', '؛', ')', ']') }
            .toList()
        if (found.isNotEmpty()) found
        else if (line.startsWith("http://") || line.startsWith("https://")) listOf(line)
        else emptyList()
      }
      .distinct()
  }

  private fun extractFileName(contentDisposition: String, url: String): String {
    val dispMatch =
      Regex("""filename\*?=(?:UTF-8''|")?([^";\r\n]+)""", RegexOption.IGNORE_CASE)
        .find(contentDisposition)
    if (dispMatch != null) {
      return dispMatch.groupValues[1].trim().trim('"')
    }
    val pathSegment = url.substringBefore('?').substringAfterLast('/').trim()
    return if (pathSegment.contains('.') && pathSegment.length <= 120) pathSegment
    else "videhatak_${System.currentTimeMillis()}.mp4"
  }
}

package com.example.download

import java.io.File
import java.io.FileOutputStream
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request

data class HlsVariant(
  val url: String,
  val bandwidth: Long,
  val resolution: String,
)

data class HlsSegment(
  val url: String,
  val durationSec: Double,
  val keyUri: String?,
  val ivHex: String?,
  val mediaSequence: Long,
)

data class HlsPlaylistParsed(
  val isMaster: Boolean,
  val variants: List<HlsVariant>,
  val segments: List<HlsSegment>,
  val initMapUri: String?,
)

/**
 * Pure-Kotlin HLS (M3U8) parser + AES-128 Cipher decryptor + segment downloader & muxer.
 */
object HlsM3u8Downloader {

  fun parseM3u8(playlistUrl: String, content: String): HlsPlaylistParsed {
    val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF") }

    if (isMaster) {
      val variants = mutableListOf<HlsVariant>()
      var pendingBandwidth = 0L
      var pendingResolution = ""
      for (line in lines) {
        if (line.startsWith("#EXT-X-STREAM-INF")) {
          pendingBandwidth =
            Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
          pendingResolution =
            Regex("""RESOLUTION=([0-9x]+)""").find(line)?.groupValues?.get(1) ?: ""
        } else if (!line.startsWith("#")) {
          variants.add(
            HlsVariant(
              url = resolveUrl(playlistUrl, line),
              bandwidth = pendingBandwidth,
              resolution = pendingResolution,
            )
          )
          pendingBandwidth = 0L
          pendingResolution = ""
        }
      }
      return HlsPlaylistParsed(
        isMaster = true,
        variants = variants.sortedByDescending { it.bandwidth },
        segments = emptyList(),
        initMapUri = null,
      )
    }

    var seqBase = 0L
    var currentKeyUri: String? = null
    var currentIvHex: String? = null
    var initMapUri: String? = null
    var pendingDuration = 0.0
    var segIndex = 0L
    val segments = mutableListOf<HlsSegment>()

    for (line in lines) {
      when {
        line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
          seqBase = line.substringAfter(':').toLongOrNull() ?: 0L
        }
        line.startsWith("#EXT-X-MAP:") -> {
          val mapUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
          if (!mapUri.isNullOrBlank()) {
            initMapUri = resolveUrl(playlistUrl, mapUri)
          }
        }
        line.startsWith("#EXT-X-KEY:") -> {
          val method = Regex("""METHOD=([^,\s]+)""").find(line)?.groupValues?.get(1).orEmpty()
          if (method.equals("NONE", ignoreCase = true)) {
            currentKeyUri = null
            currentIvHex = null
          } else if (method.equals("AES-128", ignoreCase = true)) {
            val uriRaw = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
            currentKeyUri = if (!uriRaw.isNullOrBlank()) resolveUrl(playlistUrl, uriRaw) else null
            currentIvHex = Regex("""IV=0[xX]([0-9a-fA-F]+)""").find(line)?.groupValues?.get(1)
          }
        }
        line.startsWith("#EXTINF:") -> {
          pendingDuration = line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
        }
        !line.startsWith("#") -> {
          segments.add(
            HlsSegment(
              url = resolveUrl(playlistUrl, line),
              durationSec = pendingDuration,
              keyUri = currentKeyUri,
              ivHex = currentIvHex,
              mediaSequence = seqBase + segIndex,
            )
          )
          segIndex++
          pendingDuration = 0.0
        }
      }
    }

    return HlsPlaylistParsed(
      isMaster = false,
      variants = emptyList(),
      segments = segments,
      initMapUri = initMapUri,
    )
  }

  fun decryptAes128Segment(
    encryptedBytes: ByteArray,
    keyBytes: ByteArray,
    mediaSequence: Long,
    explicitIvHex: String? = null,
  ): ByteArray {
    val iv = buildIvBytes(mediaSequence, explicitIvHex)
    val keySpec = SecretKeySpec(keyBytes, "AES")
    val ivSpec = IvParameterSpec(iv)
    return runCatching {
      val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
      cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
      cipher.doFinal(encryptedBytes)
    }.getOrElse {
      val cipher = Cipher.getInstance("AES/CBC/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
      cipher.doFinal(encryptedBytes)
    }
  }

  suspend fun downloadHlsStreamToFile(
    playlistUrl: String,
    workDir: File,
    outputMergedFile: File,
    config: DownloadNetworkConfig,
    preferredQuality: String,
    onProgress: suspend (percent: Int, bytesDownloaded: Long) -> Unit,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val client = DownloadNetworkClientFactory.buildClient(config)
      val rootText = fetchText(client, playlistUrl) ?: return@withContext false
      val rootParsed = parseM3u8(playlistUrl, rootText)

      val mediaPlaylistUrl =
        if (rootParsed.isMaster && rootParsed.variants.isNotEmpty()) {
          selectBestVariant(rootParsed.variants, preferredQuality).url
        } else {
          playlistUrl
        }

      val mediaParsed =
        if (mediaPlaylistUrl == playlistUrl) rootParsed
        else {
          val subText = fetchText(client, mediaPlaylistUrl) ?: return@withContext false
          parseM3u8(mediaPlaylistUrl, subText)
        }

      val segments = mediaParsed.segments
      if (segments.isEmpty()) return@withContext false

      workDir.mkdirs()
      val keyCache = mutableMapOf<String, ByteArray>()
      var totalBytes = 0L

      val rawTs = File(workDir, "hls_joined.ts")
      FileOutputStream(rawTs).use { mergedOut ->
        // Write fMP4 init segment if present
        mediaParsed.initMapUri?.let { initUri ->
          val initBytes = fetchBytes(client, initUri)
          if (initBytes != null) {
            mergedOut.write(initBytes)
            totalBytes += initBytes.size
          }
        }

        segments.forEachIndexed { idx, seg ->
          coroutineContext.ensureActive()
          var bytes = fetchBytes(client, seg.url) ?: throw IllegalStateException("فشل تحميل الجزء #${idx + 1}")
          val keyUri = seg.keyUri
          if (!keyUri.isNullOrBlank()) {
            val key =
              keyCache[keyUri]
                ?: fetchBytes(client, keyUri)?.also { keyCache[keyUri] = it }
                ?: throw IllegalStateException("تعذر جلب مفتاح فك تشفير AES-128")
            bytes = decryptAes128Segment(bytes, key, seg.mediaSequence, seg.ivHex)
          }
          mergedOut.write(bytes)
          totalBytes += bytes.size
          val pct = (((idx + 1).toFloat() / segments.size.toFloat()) * 90f).toInt().coerceIn(1, 90)
          onProgress(pct, totalBytes)
        }
        mergedOut.flush()
      }

      // Copy directly to output container (playable by Media3 & Android muxers); if extractor can remux fMP4, use it cleanly
      val remuxed = DashLocalMuxerEngine.muxVideoAndAudioToMp4(rawTs, rawTs, outputMergedFile)
      if (!remuxed || !outputMergedFile.exists() || outputMergedFile.length() == 0L) {
        rawTs.copyTo(outputMergedFile, overwrite = true)
      }
      rawTs.delete()
      onProgress(100, outputMergedFile.length())
      true
    }

  private fun selectBestVariant(variants: List<HlsVariant>, preferredQuality: String): HlsVariant {
    val targetH =
      when {
        preferredQuality.contains("2160") || preferredQuality.contains("4K", true) -> 2160
        preferredQuality.contains("1080") -> 1080
        preferredQuality.contains("720") -> 720
        preferredQuality.contains("480") -> 480
        else -> 1080
      }
    val matching =
      variants.firstOrNull { variant ->
        val h = variant.resolution.substringAfter('x', "0").toIntOrNull() ?: 0
        h in 1..targetH
      }
    return matching ?: variants.first()
  }

  private fun buildIvBytes(mediaSequence: Long, explicitIvHex: String?): ByteArray {
    if (!explicitIvHex.isNullOrBlank()) {
      val padded = explicitIvHex.padStart(32, '0').takeLast(32)
      return ByteArray(16) { i ->
        padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
      }
    }
    val iv = ByteArray(16)
    var seq = mediaSequence
    for (i in 15 downTo 8) {
      iv[i] = (seq and 0xFFL).toByte()
      seq = seq ushr 8
    }
    return iv
  }

  private fun fetchText(client: okhttp3.OkHttpClient, url: String): String? {
    return runCatching {
      val req = Request.Builder().url(url).get().build()
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) null else resp.body?.string()
      }
    }.getOrNull()
  }

  private fun fetchBytes(client: okhttp3.OkHttpClient, url: String): ByteArray? {
    return try {
      val req = Request.Builder().url(url).get().build()
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) null else resp.body?.bytes()
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Exception) {
      null
    }
  }

  private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
    if (relativeOrAbsolute.startsWith("http://") || relativeOrAbsolute.startsWith("https://")) {
      return relativeOrAbsolute
    }
    return URL(URL(baseUrl), relativeOrAbsolute).toString()
  }
}

package com.example.download

import android.content.Context
import android.net.Uri
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Unified Media Extractor & Downloader backed by youtubedl-android (yt-dlp + FFmpeg)
 * with OkHttp redirect unshortening, direct stream fallback, HLS/RTSP recording,
 * Editor-Ready format selection, chapter extraction, and VTT->SRT batch subtitles.
 */
object YoutubeDlExtractorService {

  private const val TAG = "VidehatakDlEngine"

  @Volatile private var engineInitialized = false

  fun ensureInitialized(context: Context): Boolean {
    if (engineInitialized) return true
    synchronized(this) {
      if (engineInitialized) return true
      return runCatching {
        YoutubeDL.getInstance().init(context.applicationContext)
        FFmpeg.getInstance().init(context.applicationContext)
        engineInitialized = true
        true
      }.onFailure { err ->
        Log.w(TAG, "YoutubeDL/FFmpeg init notice: ${err.message}")
      }.getOrDefault(false)
    }
  }

  suspend fun fetchMediaDetails(
    context: Context,
    rawUrl: String,
    networkConfig: DownloadNetworkConfig,
  ): ExtractedMediaDetails =
    withContext(Dispatchers.IO) {
      val expandedUrl = DownloadNetworkClientFactory.resolveExpandedUrl(rawUrl, networkConfig)
      val lower = expandedUrl.lowercase(Locale.ENGLISH)

      // Fast direct stream check (.mp4, .mkv, .webm, .m4a, .mp3, .m3u8, .mpd, rtsp://)
      val isDirectFile =
        lower.startsWith("rtsp://") ||
          listOf(".mp4", ".m4v", ".mov", ".mkv", ".webm", ".m4a", ".mp3", ".opus", ".m3u8", ".mpd")
            .any { ext -> lower.substringBefore('?').endsWith(ext) }

      if (!isDirectFile && ensureInitialized(context)) {
        val ytdlJson = runYtdlpJsonDump(expandedUrl, networkConfig)
        if (ytdlJson != null) {
          return@withContext parseYtdlpJson(rawUrl, expandedUrl, ytdlJson)
        }
      }

      // Direct HTTP probe fallback or RTSP/HLS stream info
      val probe =
        if (lower.startsWith("rtsp://")) {
          DirectProbeResult(
            finalUrl = expandedUrl,
            contentLength = -1L,
            supportsByteRange = false,
            mimeType = "application/x-rtsp",
            suggestedFileName = "live_stream_${System.currentTimeMillis()}.mp4",
          )
        } else {
          DownloadNetworkClientFactory.probeDirectUrl(expandedUrl, networkConfig)
        }

      val inferredExt =
        probe.suggestedFileName.substringAfterLast('.', "mp4").lowercase(Locale.ENGLISH)
      val isHls = lower.contains(".m3u8") || probe.mimeType.contains("mpegurl", ignoreCase = true)
      val isLive = lower.startsWith("rtsp://") || isHls
      val hostLabel =
        runCatching { Uri.parse(expandedUrl).host.orEmpty().removePrefix("www.") }.getOrDefault("Web")

      val directFormats =
        listOf(
          ExtractedFormatOption(
            formatId = "direct_best",
            label =
              if (isHls) "بث HLS / M3U8 (دمج محلي إلى MP4)"
              else if (lower.startsWith("rtsp://")) "بث مباشر RTSP -> MP4"
              else "ملف مباشر (${inferredExt.uppercase(Locale.ENGLISH)})",
            ext = if (inferredExt in listOf("m3u8", "mpd")) "mp4" else inferredExt,
            resolution = if (isLive) "Live" else "أصلي",
            height = 1080,
            vcodec = if (inferredExt == "mp4" || isHls) "h264" else "auto",
            acodec = "aac",
            sizeBytes = probe.contentLength.coerceAtLeast(0L),
            isVideoOnly = false,
            isAudioOnly = inferredExt in listOf("m4a", "mp3", "opus"),
            isEditorReady = inferredExt == "mp4" || isHls,
            directUrl = probe.finalUrl,
          )
        )

      ExtractedMediaDetails(
        originalUrl = rawUrl,
        expandedUrl = probe.finalUrl,
        title = probe.suggestedFileName.substringBeforeLast('.').ifBlank { "فيديو عبر الرابط" },
        uploader = hostLabel,
        platform = inferPlatformName(probe.finalUrl),
        thumbnailUrl = "",
        durationSec = 0L,
        description = "",
        descriptionLinks = emptyList(),
        formats = directFormats,
        chapters = emptyList(),
        subtitleTracks = emptyList(),
        isPlaylist = false,
        playlistTitle = "",
        playlistEntries = emptyList(),
        isLiveStream = isLive,
      )
    }

  private fun runYtdlpJsonDump(url: String, config: DownloadNetworkConfig): JsonObject? {
    return runCatching {
      val req =
        YoutubeDLRequest(url).apply {
          addOption("--dump-single-json")
          addOption("--flat-playlist")
          addOption("--no-warnings")
          addOption("--ignore-errors")
          applyNetworkOptions(this, config)
        }
      val resp = YoutubeDL.getInstance().execute(req)
      val out = resp.out.trim()
      if (out.startsWith("{")) Json.parseToJsonElement(out).jsonObject else null
    }.getOrNull()
  }

  private fun JsonObject.str(key: String): String =
    runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()

  private fun JsonObject.lng(key: String, def: Long = 0L): Long =
    runCatching { this[key]?.jsonPrimitive?.longOrNull }.getOrNull() ?: def

  private fun JsonObject.intVal(key: String, def: Int = 0): Int =
    runCatching { this[key]?.jsonPrimitive?.intOrNull }.getOrNull() ?: def

  private fun JsonObject.dblVal(key: String, def: Double = 0.0): Double =
    runCatching { this[key]?.jsonPrimitive?.doubleOrNull }.getOrNull() ?: def

  private fun JsonObject.boolVal(key: String, def: Boolean = false): Boolean =
    runCatching { this[key]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: def

  private fun JsonObject.arr(key: String): JsonArray? =
    runCatching { this[key]?.jsonArray }.getOrNull()

  private fun JsonObject.obj(key: String): JsonObject? =
    runCatching { this[key]?.jsonObject }.getOrNull()

  fun parseYtdlpJson(
    originalUrl: String,
    expandedUrl: String,
    rawJson: String,
  ): ExtractedMediaDetails =
    parseYtdlpJson(originalUrl, expandedUrl, Json.parseToJsonElement(rawJson).jsonObject)

  fun parseYtdlpJson(
    originalUrl: String,
    expandedUrl: String,
    root: JsonObject,
  ): ExtractedMediaDetails {
    val entriesJson = root.arr("entries")
    if (!entriesJson.isNullOrEmpty()) {
      val entries = mutableListOf<ExtractedPlaylistEntry>()
      for (i in entriesJson.indices) {
        val obj = runCatching { entriesJson[i].jsonObject }.getOrNull() ?: continue
        val entryUrl = obj.str("webpage_url").ifBlank { obj.str("url") }.ifBlank { continue }
        val fullEntryUrl =
          if (entryUrl.startsWith("http")) entryUrl
          else "https://www.youtube.com/watch?v=$entryUrl"
        entries.add(
          ExtractedPlaylistEntry(
            index = i + 1,
            id = obj.str("id").ifBlank { "${i + 1}" },
            title = obj.str("title").ifBlank { "حلقة ${i + 1}" },
            url = fullEntryUrl,
            durationSec = obj.lng("duration", 0L),
          )
        )
      }
      val plTitle = root.str("title").ifBlank { "قائمة تشغيل" }
      val plChannel = root.str("uploader").ifBlank { root.str("channel") }
      return ExtractedMediaDetails(
        originalUrl = originalUrl,
        expandedUrl = expandedUrl,
        title = plTitle,
        uploader = plChannel,
        platform = root.str("extractor_key").ifBlank { inferPlatformName(expandedUrl) },
        thumbnailUrl = root.str("thumbnail"),
        durationSec = entries.sumOf { it.durationSec },
        description = root.str("description"),
        descriptionLinks = DownloadNetworkClientFactory.extractLinksFromDescription(root.str("description")),
        formats = defaultFallbackFormats(expandedUrl),
        chapters = emptyList(),
        subtitleTracks = emptyList(),
        isPlaylist = true,
        playlistTitle = plTitle,
        playlistEntries = entries,
        isLiveStream = false,
      )
    }

    val title = root.str("title").ifBlank { "فيديو بدون عنوان" }
    val uploader = root.str("uploader").ifBlank { root.str("channel") }
    val platform = root.str("extractor_key").ifBlank { inferPlatformName(expandedUrl) }
    val description = root.str("description")
    val durationSec = root.lng("duration", 0L)
    val isLive = root.boolVal("is_live", false)

    // Parse Formats
    val formatsArray = root.arr("formats") ?: JsonArray(emptyList())
    val parsedFormats = mutableListOf<ExtractedFormatOption>()
    for (i in formatsArray.indices) {
      val f = runCatching { formatsArray[i].jsonObject }.getOrNull() ?: continue
      val formatId = f.str("format_id").ifBlank { continue }
      val ext = f.str("ext").ifBlank { "mp4" }.lowercase(Locale.ENGLISH)
      val vcodec = f.str("vcodec").ifBlank { "none" }
      val acodec = f.str("acodec").ifBlank { "none" }
      val height = f.intVal("height", 0)
      val width = f.intVal("width", 0)
      val fps = f.intVal("fps", 0)
      val size = f.lng("filesize", f.lng("filesize_approx", 0L))
      val isAudioOnly = vcodec == "none" && acodec != "none"
      val isVideoOnly = vcodec != "none" && acodec == "none"

      val isH264 = vcodec.contains("avc", true) || vcodec.contains("h264", true)
      val isAac = acodec.contains("mp4a", true) || acodec.contains("aac", true) || acodec == "none"
      val isEditorReady = !isAudioOnly && isH264 && isAac && (ext == "mp4" || ext == "mov")

      val resLabel =
        when {
          isAudioOnly -> "صوت ${f.intVal("abr", 128)}kbps"
          height > 0 -> "${height}p" + if (fps >= 55) "${fps}" else ""
          width > 0 -> "${width}w"
          else -> f.str("format_note").ifBlank { ext.uppercase(Locale.ENGLISH) }
        }

      val codecTag =
        when {
          isAudioOnly -> acodec.substringBefore('.')
          isH264 -> "H.264"
          vcodec.contains("vp9", true) || vcodec.contains("vp09", true) -> "VP9"
          vcodec.contains("av01", true) || vcodec.contains("av1", true) -> "AV1"
          else -> vcodec.substringBefore('.')
        }

      parsedFormats.add(
        ExtractedFormatOption(
          formatId = formatId,
          label = "$resLabel · ${ext.uppercase(Locale.ENGLISH)} ($codecTag)",
          ext = ext,
          resolution = resLabel,
          height = height,
          vcodec = vcodec,
          acodec = acodec,
          sizeBytes = size,
          isVideoOnly = isVideoOnly,
          isAudioOnly = isAudioOnly,
          isEditorReady = isEditorReady,
          directUrl = f.str("url"),
        )
      )
    }

    val sortedFormats =
      parsedFormats
        .sortedWith(
          compareByDescending<ExtractedFormatOption> { !it.isAudioOnly }
            .thenByDescending { it.isEditorReady }
            .thenByDescending { it.height }
            .thenByDescending { !it.isVideoOnly }
        )
        .distinctBy { "${it.resolution}_${it.ext}_${it.vcodec}" }
        .ifEmpty { defaultFallbackFormats(expandedUrl) }

    // Parse Chapters
    val chaptersArray = root.arr("chapters") ?: JsonArray(emptyList())
    val chapters = mutableListOf<ExtractedChapter>()
    for (i in chaptersArray.indices) {
      val ch = runCatching { chaptersArray[i].jsonObject }.getOrNull() ?: continue
      val chTitle = ch.str("title").ifBlank { "فصل ${i + 1}" }
      val start = ch.dblVal("start_time", 0.0)
      val end = ch.dblVal("end_time", 0.0)
      if (end > start) {
        chapters.add(ExtractedChapter(title = chTitle, startSec = start, endSec = end))
      }
    }

    // Parse Subtitles (manual + automatic captions)
    val subTracks = mutableListOf<ExtractedSubtitleTrack>()
    collectSubtitles(root.obj("subtitles"), isAuto = false, dest = subTracks)
    collectSubtitles(root.obj("automatic_captions"), isAuto = true, dest = subTracks)

    return ExtractedMediaDetails(
      originalUrl = originalUrl,
      expandedUrl = expandedUrl,
      title = title,
      uploader = uploader,
      platform = platform,
      thumbnailUrl = root.str("thumbnail"),
      durationSec = durationSec,
      description = description,
      descriptionLinks = DownloadNetworkClientFactory.extractLinksFromDescription(description),
      formats = sortedFormats,
      chapters = chapters,
      subtitleTracks = subTracks.distinctBy { "${it.languageCode}_${it.isAutoGenerated}" },
      isPlaylist = false,
      playlistTitle = "",
      playlistEntries = emptyList(),
      isLiveStream = isLive,
    )
  }

  private fun collectSubtitles(
    subObj: JsonObject?,
    isAuto: Boolean,
    dest: MutableList<ExtractedSubtitleTrack>,
  ) {
    if (subObj == null) return
    for ((lang, value) in subObj) {
      val arr = runCatching { value.jsonArray }.getOrNull() ?: continue
      var chosenUrl = ""
      for (i in arr.indices) {
        val item = runCatching { arr[i].jsonObject }.getOrNull() ?: continue
        val ext = item.str("ext")
        val url = item.str("url")
        if (url.isNotBlank() && (ext == "vtt" || ext == "srt")) {
          chosenUrl = url
          break
        } else if (chosenUrl.isBlank() && url.isNotBlank()) {
          chosenUrl = url
        }
      }
      if (chosenUrl.isNotBlank()) {
        dest.add(
          ExtractedSubtitleTrack(
            languageCode = lang,
            isAutoGenerated = isAuto,
            vttOrSrtUrl = chosenUrl,
          )
        )
      }
    }
  }

  fun applyNetworkOptions(req: YoutubeDLRequest, config: DownloadNetworkConfig) {
    val ua = config.userAgent.ifBlank { DownloadNetworkConfig.DEFAULT_USER_AGENT }
    req.addOption("--user-agent", ua)
    if (config.referer.isNotBlank()) {
      req.addOption("--referer", config.referer)
    }
    if (config.cookieHeader.isNotBlank()) {
      req.addOption("--add-header", "Cookie:${config.cookieHeader}")
    }
    if (config.proxyHost.isNotBlank() && config.proxyPort in 1..65535) {
      req.addOption("--proxy", "http://${config.proxyHost}:${config.proxyPort}")
    }
    if (config.speedLimitKbps > 0) {
      req.addOption("--limit-rate", "${config.speedLimitKbps}K")
    }
  }

  fun buildFormatSelector(
    qualityLabel: String,
    isAudioOnly: Boolean,
    editorReadyMode: Boolean,
    selectedFormatId: String,
  ): String {
    if (selectedFormatId.isNotBlank() && selectedFormatId != "direct_best") {
      return "$selectedFormatId+bestaudio/$selectedFormatId/best"
    }
    if (isAudioOnly) {
      return "bestaudio/best"
    }
    val maxHeight =
      when {
        qualityLabel.contains("2160") || qualityLabel.contains("4K", true) -> 2160
        qualityLabel.contains("1440") -> 1440
        qualityLabel.contains("1080") -> 1080
        qualityLabel.contains("720") -> 720
        qualityLabel.contains("480") -> 480
        else -> 1080
      }
    return if (editorReadyMode) {
      // Strictly prefer H.264 (avc1) + AAC (mp4a) in MP4 to avoid slow VP9/AV1 timeline scrubbing
      "bestvideo[vcodec^=avc1][height<=$maxHeight][ext=mp4]+bestaudio[acodec^=mp4a][ext=m4a]/best[vcodec^=avc1][height<=$maxHeight][ext=mp4]/best[ext=mp4]/best"
    } else {
      "bestvideo[height<=$maxHeight][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=$maxHeight]+bestaudio/best[height<=$maxHeight]/best"
    }
  }

  fun cancelProcess(processId: String) {
    if (processId.isNotBlank()) {
      runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }
  }

  suspend fun recordLiveStream(
    context: Context,
    streamUrl: String,
    outputFile: File,
    processId: String,
    config: DownloadNetworkConfig,
    onProgress: (line: String) -> Unit,
  ): Boolean =
    withContext(Dispatchers.IO) {
      if (!ensureInitialized(context)) return@withContext false
      val req =
        YoutubeDLRequest(streamUrl).apply {
          addOption("-o", outputFile.absolutePath)
          addOption("--hls-use-mpegts")
          addOption("--no-part")
          addOption("--merge-output-format", "mp4")
          applyNetworkOptions(this, config)
        }
      val result =
        runCatching {
          YoutubeDL.getInstance().execute(req, processId) { _, _, line ->
            onProgress(line)
          }
          outputFile.exists() && outputFile.length() > 0L
        }
      result.getOrDefault(false) || (outputFile.exists() && outputFile.length() > 0L)
    }

  private fun defaultFallbackFormats(url: String): List<ExtractedFormatOption> =
    listOf(
      ExtractedFormatOption(
        formatId = "",
        label = "أفضل جودة MP4 جاهزة للمونتاج (H.264 + AAC)",
        ext = "mp4",
        resolution = "1080p",
        height = 1080,
        vcodec = "avc1",
        acodec = "mp4a",
        sizeBytes = 0L,
        isVideoOnly = false,
        isAudioOnly = false,
        isEditorReady = true,
        directUrl = url,
      ),
      ExtractedFormatOption(
        formatId = "",
        label = "صوت فقط موفر للبيانات (M4A / MP3 / Opus)",
        ext = "m4a",
        resolution = "Audio",
        height = 0,
        vcodec = "none",
        acodec = "mp4a",
        sizeBytes = 0L,
        isVideoOnly = false,
        isAudioOnly = true,
        isEditorReady = false,
        directUrl = url,
      ),
    )

  fun inferPlatformName(url: String): String {
    val u = url.lowercase(Locale.ENGLISH)
    return when {
      "youtube.com" in u || "youtu.be" in u -> "YouTube"
      "tiktok.com" in u -> "TikTok"
      "instagram.com" in u -> "Instagram"
      "x.com" in u || "twitter.com" in u -> "X"
      "facebook.com" in u || "fb.watch" in u -> "Facebook"
      "twitch.tv" in u -> "Twitch"
      "vimeo.com" in u -> "Vimeo"
      ".m3u8" in u -> "HLS"
      ".mpd" in u -> "DASH"
      u.startsWith("rtsp://") -> "RTSP Live"
      else -> "Web"
    }
  }
}

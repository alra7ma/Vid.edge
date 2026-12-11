package com.example.download

import java.net.URI
import java.util.Locale

data class SniffedMediaItem(
  val url: String,
  val mediaKind: String, // MP4, M3U8, MPD, WEBM, AUDIO
  val titleHint: String,
  val cookieHeader: String,
  val refererUrl: String,
  val discoveredAtMs: Long = System.currentTimeMillis(),
)

/**
 * Pure-Kotlin Ad & Popup host blocker + Smart Media Sniffer URL classifier.
 */
object AdAndSnifferInterceptor {

  private val blockedHostSuffixes =
    listOf(
      "doubleclick.net",
      "googlesyndication.com",
      "googleadservices.com",
      "adservice.google.com",
      "pagead2.googlesyndication.com",
      "taboola.com",
      "outbrain.com",
      "popads.net",
      "popcash.net",
      "propellerads.com",
      "adnxs.com",
      "criteo.com",
      "criteo.net",
      "exoclick.com",
      "mgid.com",
      "revcontent.com",
      "pubmatic.com",
      "rubiconproject.com",
      "openx.net",
      "adsrvr.org",
      "moatads.com",
      "scorecardresearch.com",
      "quantserve.com",
      "adroll.com",
      "ads.yahoo.com",
      "advertising.com",
      "trafficjunky.net",
      "juicyads.com",
      "onclickalgo.com",
      "acscdn.com",
    )

  private val blockedPathPatterns =
    listOf("/pagead/", "/popunder", "/adserver/", "banner_ads", "popads", "/vast?")

  fun isBlockedAdOrTracker(url: String): Boolean {
    val lower = url.lowercase(Locale.ENGLISH).trim()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    val host =
      runCatching { URI(lower).host?.lowercase(Locale.ENGLISH).orEmpty() }.getOrDefault("")
    if (host.isNotEmpty()) {
      if (blockedHostSuffixes.any { suffix -> host == suffix || host.endsWith(".$suffix") }) {
        return true
      }
      if (host.startsWith("ads.") || host.startsWith("ad.") || host.startsWith("track.")) {
        return true
      }
    }
    return blockedPathPatterns.any { lower.contains(it) }
  }

  fun classifySniffedMediaUrl(url: String): String? {
    val lower = url.lowercase(Locale.ENGLISH).trim()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
    if (isBlockedAdOrTracker(lower)) return null

    val pathOnly = lower.substringBefore('?').substringBefore('#')
    return when {
      pathOnly.endsWith(".m3u8") || "format=m3u8" in lower -> "M3U8"
      pathOnly.endsWith(".mpd") || "format=mpd" in lower -> "MPD"
      pathOnly.endsWith(".mp4") || pathOnly.endsWith(".m4v") || "mime=video%2fmp4" in lower || "mime=video/mp4" in lower ->
        "MP4"
      pathOnly.endsWith(".webm") || "mime=video%2fwebm" in lower || "mime=video/webm" in lower ->
        "WEBM"
      pathOnly.endsWith(".mov") -> "MOV"
      pathOnly.endsWith(".m4a") || pathOnly.endsWith(".mp3") || pathOnly.endsWith(".opus") || pathOnly.endsWith(".aac") ->
        "AUDIO"
      "videoplayback?" in lower -> "MP4"
      else -> null
    }
  }
}

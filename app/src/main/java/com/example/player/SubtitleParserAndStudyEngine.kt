package com.example.player

import java.util.Locale

data class SubtitleCue(
  val index: Int,
  val startMs: Long,
  val endMs: Long,
  val text: String,
)

/**
 * Pure-Kotlin SRT & WebVTT subtitle parser supporting Dual Subtitles,
 * time-shift synchronization, full-text cue search, and active cue indexing.
 */
object SubtitleParserAndStudyEngine {

  private val timeRegex =
    Regex("""(\d{1,2}:)?(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}:)?(\d{2}):(\d{2})[,.](\d{3})""")

  fun parse(rawContent: String): List<SubtitleCue> {
    if (rawContent.isBlank()) return emptyList()
    val normalized = rawContent.replace("\r\n", "\n").replace("\r", "\n")
    val blocks = normalized.split(Regex("\n\\s*\n"))
    val cues = mutableListOf<SubtitleCue>()
    var autoIndex = 1

    for (block in blocks) {
      val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
      if (lines.isEmpty()) continue
      if (lines.first().startsWith("WEBVTT", ignoreCase = true)) continue
      if (lines.first().startsWith("NOTE", ignoreCase = true)) continue

      val timeLineIndex = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
      if (timeLineIndex < 0) continue

      val match = timeRegex.find(lines[timeLineIndex]) ?: continue
      val startMs =
        parseTimeToMs(
          hours = match.groupValues[1].trimEnd(':'),
          minutes = match.groupValues[2],
          seconds = match.groupValues[3],
          millis = match.groupValues[4],
        )
      val endMs =
        parseTimeToMs(
          hours = match.groupValues[5].trimEnd(':'),
          minutes = match.groupValues[6],
          seconds = match.groupValues[7],
          millis = match.groupValues[8],
        )

      val textLines = lines.drop(timeLineIndex + 1)
      if (textLines.isEmpty()) continue
      val cleanText =
        textLines
          .joinToString("\n")
          .replace(Regex("<[^>]*>"), "")
          .trim()

      if (cleanText.isNotEmpty() && endMs >= startMs) {
        cues.add(
          SubtitleCue(
            index = autoIndex++,
            startMs = startMs,
            endMs = endMs,
            text = cleanText,
          )
        )
      }
    }

    return cues.sortedBy { it.startMs }
  }

  fun findActiveCue(
    cues: List<SubtitleCue>,
    positionMs: Long,
    syncOffsetMs: Long = 0L,
  ): SubtitleCue? {
    if (cues.isEmpty()) return null
    val adjustedPos = positionMs - syncOffsetMs
    return cues.firstOrNull { adjustedPos in it.startMs..it.endMs }
  }

  fun searchCues(cues: List<SubtitleCue>, query: String): List<SubtitleCue> {
    val clean = query.trim()
    if (clean.isEmpty()) return cues
    return cues.filter { it.text.contains(clean, ignoreCase = true) }
  }

  fun formatCueTimestamp(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.ENGLISH, "%02d:%02d:%02d", h, m, s)
    else String.format(Locale.ENGLISH, "%02d:%02d", m, s)
  }

  private fun parseTimeToMs(hours: String, minutes: String, seconds: String, millis: String): Long {
    val h = hours.toLongOrNull() ?: 0L
    val m = minutes.toLongOrNull() ?: 0L
    val s = seconds.toLongOrNull() ?: 0L
    val ms = millis.toLongOrNull() ?: 0L
    return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
  }
}

package com.example.download

/**
 * Pure-Kotlin converter transforming WebVTT (.vtt) subtitles into clean SubRip (.srt):
 * - Strips WEBVTT header, NOTE blocks, STYLE blocks, and cue positioning settings
 * - Strips inline timestamps (<00:01:02.300>) and HTML/WebVTT style tags (<c>, <b>, etc.)
 * - Normalizes timestamps from MM:SS.mmm / HH:MM:SS.mmm into HH:MM:SS,mmm
 * - Deduplicates identical adjacent rolling captions
 */
object VttToSrtConverter {

  private val cueTimingRegex =
    Regex("""^((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})\s*-->\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})""")

  private val inlineTagRegex = Regex("""<[^>]+>""")

  fun convert(vttContent: String): String {
    if (vttContent.isBlank()) return ""
    val normalized = vttContent.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
    val blocks = normalized.split(Regex("\n\\s*\n"))

    val entries = mutableListOf<Triple<String, String, String>>()

    for (block in blocks) {
      val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
      if (lines.isEmpty()) continue
      val first = lines.first().trim()
      if (first.startsWith("WEBVTT", ignoreCase = true)) continue
      if (first.startsWith("NOTE", ignoreCase = true)) continue
      if (first.startsWith("STYLE", ignoreCase = true)) continue
      if (first.startsWith("REGION", ignoreCase = true)) continue

      val timingLineIdx = lines.indexOfFirst { cueTimingRegex.containsMatchIn(it.trim()) }
      if (timingLineIdx < 0) continue

      val match = cueTimingRegex.find(lines[timingLineIdx].trim()) ?: continue
      val startTs = normalizeTimestamp(match.groupValues[1])
      val endTs = normalizeTimestamp(match.groupValues[2])

      val rawTextLines = lines.drop(timingLineIdx + 1)
      val cleanText =
        rawTextLines
          .joinToString("\n") { line ->
            inlineTagRegex.replace(line, "")
              .replace("&amp;", "&")
              .replace("&lt;", "<")
              .replace("&gt;", ">")
              .replace("&nbsp;", " ")
              .trim()
          }
          .trim()

      if (cleanText.isBlank()) continue

      // Deduplicate consecutive identical cues common in YouTube auto-VTT
      val prev = entries.lastOrNull()
      if (prev != null && prev.third == cleanText && prev.second == startTs) {
        entries[entries.lastIndex] = Triple(prev.first, endTs, cleanText)
      } else if (prev == null || prev.third != cleanText) {
        entries.add(Triple(startTs, endTs, cleanText))
      }
    }

    if (entries.isEmpty()) return ""
    return buildString {
      entries.forEachIndexed { idx, (start, end, text) ->
        append(idx + 1).append('\n')
        append(start).append(" --> ").append(end).append('\n')
        append(text).append("\n\n")
      }
    }.trimEnd() + "\n"
  }

  private fun normalizeTimestamp(raw: String): String {
    val withComma = raw.trim().replace('.', ',')
    val parts = withComma.split(':')
    return if (parts.size == 2) {
      "00:${parts[0].padStart(2, '0')}:${parts[1]}"
    } else if (parts.size == 3) {
      "${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}:${parts[2]}"
    } else {
      withComma
    }
  }
}

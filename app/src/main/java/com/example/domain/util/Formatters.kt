package com.example.domain.util

import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object Formatters {
  private const val LRI = "\u2066"
  private const val PDI = "\u2069"

  /** Isolates LTR technical strings (numbers, URLs, resolutions, codecs) inside RTL Arabic text. */
  fun wrapLtr(value: String): String = "$LRI$value$PDI"

  fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return wrapLtr("0 B")
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
    val scaled = bytes / 1024.0.pow(digitGroups.toDouble())
    val formatted =
      if (digitGroups <= 1) {
        String.format(Locale.ENGLISH, "%.0f %s", scaled, units[digitGroups])
      } else {
        String.format(Locale.ENGLISH, "%.1f %s", scaled, units[digitGroups])
      }
    return wrapLtr(formatted)
  }

  fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return wrapLtr("00:00")
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val raw =
      if (hours > 0L) {
        String.format(Locale.ENGLISH, "%02d:%02d:%02d", hours, minutes, seconds)
      } else {
        String.format(Locale.ENGLISH, "%02d:%02d", minutes, seconds)
      }
    return wrapLtr(raw)
  }

  fun formatBitrate(bps: Long): String {
    if (bps <= 0L) return wrapLtr("—")
    val mbps = bps / 1_000_000.0
    return if (mbps >= 1.0) {
      wrapLtr(String.format(Locale.ENGLISH, "%.1f Mbps", mbps))
    } else {
      wrapLtr(String.format(Locale.ENGLISH, "%.0f kbps", bps / 1000.0))
    }
  }

  fun formatFps(fps: Float): String {
    if (fps <= 0f) return wrapLtr("—")
    return wrapLtr(String.format(Locale.ENGLISH, "%.0f fps", fps))
  }

  fun formatPercent(percent: Int): String = wrapLtr("${percent.coerceIn(0, 100)}%")

  fun formatResolution(width: Int, height: Int): String {
    if (width <= 0 || height <= 0) return "غير معروف"
    return wrapLtr("${width}×${height}")
  }

  fun formatMillis(ms: Long): String {
    val sign = if (ms < 0L) "-" else if (ms > 0L) "+" else ""
    return wrapLtr("${sign}${kotlin.math.abs(ms)} ms")
  }

  fun formatHexColor(argb: Int): String =
    wrapLtr(String.format(Locale.ENGLISH, "#%06X", 0xFFFFFF and argb))

  fun formatUrl(url: String): String =
    if (url.isBlank()) "" else wrapLtr(url.trim())
}

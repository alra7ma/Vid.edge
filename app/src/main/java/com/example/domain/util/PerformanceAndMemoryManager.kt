package com.example.domain.util

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.util.LruCache
import androidx.core.net.toUri
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class StoragePreflightResult(
  val hasEnoughSpace: Boolean,
  val availableBytes: Long,
  val requiredBytes: Long,
  val recommendedMinFreeBytes: Long,
  val messageAr: String,
)

enum class DeepLinkDestination {
  STUDIO_HOME,
  SMART_GALLERY,
  DOWNLOADS_CENTER,
  VIDEO_EDITOR,
  PRO_PLAYER,
  VIDEO_DOCTOR,
  CAPTURE_STUDIO,
  AUDIO_STUDIO,
  SECURITY_VAULT,
}

data class ParsedDeepLink(
  val destination: DeepLinkDestination,
  val mediaUri: String = "",
  val mediaTitle: String = "",
  val urlParam: String = "",
  val initialTab: Int = 0,
)

/**
 * Centralized Phase (13/14) performance, memory, storage safety, connectivity, debounce, and
 * deep-link routing utilities.
 */
object PerformanceAndMemoryManager {

  // Cache up to 1/16th of heap (clamped 4 MB .. 32 MB) for timeline/player thumbnails
  private val maxCacheKb: Int =
    (Runtime.getRuntime().maxMemory() / 1024L / 16L).toInt().coerceIn(4 * 1024, 32 * 1024)

  private val singleThumbnailCache =
    object : LruCache<String, Bitmap>(maxCacheKb) {
      override fun sizeOf(key: String, value: Bitmap): Int =
        (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

  private val timelineStripCache =
    object : LruCache<String, List<Bitmap>>(maxCacheKb) {
      override fun sizeOf(key: String, value: List<Bitmap>): Int =
        value.sumOf { (it.allocationByteCount / 1024).coerceAtLeast(1) }.coerceAtLeast(1)
    }

  val bitmapPool = ReusableBitmapPool(maxPoolBytes = 8 * 1024 * 1024)

  fun buildFrameKey(uriString: String, positionMs: Long, width: Int = 0, height: Int = 0): String {
    val bucketMs = (positionMs.coerceAtLeast(0L) / 250L) * 250L
    return "$uriString@$bucketMs#${width}x$height"
  }

  fun buildTimelineStripKey(uriString: String, startMs: Long, endMs: Long, count: Int): String =
    "$uriString|$startMs..$endMs#$count"

  fun getCachedFrame(key: String): Bitmap? {
    val bmp = singleThumbnailCache.get(key)
    return if (bmp != null && !bmp.isRecycled) bmp else null
  }

  fun putCachedFrame(key: String, bitmap: Bitmap) {
    if (!bitmap.isRecycled) {
      singleThumbnailCache.put(key, bitmap)
    }
  }

  fun getCachedTimelineStrip(key: String): List<Bitmap>? {
    val list = timelineStripCache.get(key) ?: return null
    return if (list.isNotEmpty() && list.all { !it.isRecycled }) list else null
  }

  fun putCachedTimelineStrip(key: String, bitmaps: List<Bitmap>) {
    val valid = bitmaps.filter { !it.isRecycled }
    if (valid.isNotEmpty()) {
      timelineStripCache.put(key, valid)
    }
  }

  fun onTrimMemory(level: Int) {
    when {
      level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> {
        singleThumbnailCache.evictAll()
        timelineStripCache.evictAll()
        bitmapPool.clear()
      }
      level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
        singleThumbnailCache.trimToSize(maxCacheKb / 4)
        timelineStripCache.trimToSize(maxCacheKb / 4)
        bitmapPool.trimToHalf()
      }
    }
  }

  fun clearAllCaches() {
    singleThumbnailCache.evictAll()
    timelineStripCache.evictAll()
    bitmapPool.clear()
  }
}

/**
 * Thread-safe Reusable Bitmap Pool supporting Android's `inBitmap` decoding as well as pooled
 * software Canvas drawing targets without thrashing the GC.
 */
class ReusableBitmapPool(private val maxPoolBytes: Int = 8 * 1024 * 1024) {
  private val lock = Any()
  private val pool = ArrayDeque<Bitmap>()
  private var currentBytes = 0

  val pooledCount: Int
    get() = synchronized(lock) { pool.size }

  val pooledBytes: Int
    get() = synchronized(lock) { currentBytes }

  fun acquire(
    width: Int,
    height: Int,
    config: Bitmap.Config = Bitmap.Config.ARGB_8888,
  ): Bitmap {
    val w = width.coerceAtLeast(1)
    val h = height.coerceAtLeast(1)
    synchronized(lock) {
      val idx =
        pool.indexOfFirst { bmp ->
          !bmp.isRecycled && bmp.isMutable && bmp.width == w && bmp.height == h && bmp.config == config
        }
      if (idx >= 0) {
        val reused = pool.removeAt(idx)
        currentBytes = (currentBytes - reused.allocationByteCount).coerceAtLeast(0)
        return reused
      }
    }
    return Bitmap.createBitmap(w, h, config)
  }

  fun release(bitmap: Bitmap?) {
    if (bitmap == null || bitmap.isRecycled || !bitmap.isMutable) return
    val size = bitmap.allocationByteCount
    if (size <= 0 || size > maxPoolBytes / 2) return
    synchronized(lock) {
      if (pool.any { it === bitmap }) return
      while (currentBytes + size > maxPoolBytes && pool.isNotEmpty()) {
        val evicted = pool.removeFirst()
        currentBytes = (currentBytes - evicted.allocationByteCount).coerceAtLeast(0)
      }
      pool.addLast(bitmap)
      currentBytes += size
    }
  }

  fun trimToHalf() {
    synchronized(lock) {
      val target = currentBytes / 2
      while (currentBytes > target && pool.isNotEmpty()) {
        val evicted = pool.removeFirst()
        currentBytes = (currentBytes - evicted.allocationByteCount).coerceAtLeast(0)
      }
    }
  }

  fun clear() {
    synchronized(lock) {
      pool.clear()
      currentBytes = 0
    }
  }
}

/**
 * Checks available device storage via StatFs before launching heavy exports, downloads,
 * batch transcoding, ZIP backups, or Private Vault operations.
 */
object StoragePreflightGuard {
  const val DEFAULT_SAFETY_BUFFER_BYTES: Long = 80L * 1024L * 1024L // 80 MB cushion

  fun evaluateSpace(
    availableBytes: Long,
    estimatedRequiredBytes: Long,
    safetyBufferBytes: Long = DEFAULT_SAFETY_BUFFER_BYTES,
  ): StoragePreflightResult {
    val safeAvail = availableBytes.coerceAtLeast(0L)
    val safeReq = estimatedRequiredBytes.coerceAtLeast(0L)
    val neededWithBuffer = safeReq + safetyBufferBytes.coerceAtLeast(0L)
    val ok = safeAvail >= neededWithBuffer
    val msg =
      if (ok) {
        "المساحة المتاحة كافية (${Formatters.formatBytes(safeAvail)})"
      } else {
        "المساحة التخزينية المتاحة (${Formatters.formatBytes(safeAvail)}) غير كافية — المطلوب تقريباً ${Formatters.formatBytes(neededWithBuffer)}. نظّف الكاش من الخزنة أولاً."
      }
    return StoragePreflightResult(
      hasEnoughSpace = ok,
      availableBytes = safeAvail,
      requiredBytes = safeReq,
      recommendedMinFreeBytes = neededWithBuffer,
      messageAr = msg,
    )
  }

  fun checkStorageForTask(
    context: Context,
    estimatedRequiredBytes: Long,
    safetyBufferBytes: Long = DEFAULT_SAFETY_BUFFER_BYTES,
  ): StoragePreflightResult {
    val dir = context.getExternalFilesDir(null) ?: Environment.getDataDirectory() ?: context.filesDir
    val availableBytes =
      runCatching {
        val stat = StatFs(dir.absolutePath)
        stat.availableBlocksLong * stat.blockSizeLong
      }.getOrDefault(Long.MAX_VALUE / 4L)
    return evaluateSpace(
      availableBytes = availableBytes,
      estimatedRequiredBytes = estimatedRequiredBytes,
      safetyBufferBytes = safetyBufferBytes,
    )
  }

  fun estimateMediaUriBytes(context: Context, uriString: String): Long {
    if (uriString.isBlank()) return 0L
    val uri = uriString.toUri()
    if (uri.scheme == "file") {
      val file = uri.path?.let(::File)
      if (file != null && file.exists()) return file.length()
    }
    return runCatching {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0L) }
    }.getOrNull() ?: 0L
  }
}

/**
 * Prevents duplicate rapid clicks and double-enqueued background jobs.
 */
class ActionDebounceGuard(
  private val defaultWindowMs: Long = 700L,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
  private val lastTriggerMap = ConcurrentHashMap<String, Long>()

  fun allow(actionKey: String, windowMs: Long = defaultWindowMs): Boolean {
    val now = clockMs()
    val prev = lastTriggerMap[actionKey]
    if (prev != null && (now - prev) in 0 until windowMs) {
      return false
    }
    lastTriggerMap[actionKey] = now
    return true
  }

  fun reset(actionKey: String) {
    lastTriggerMap.remove(actionKey)
  }
}

object GlobalActionDebouncer {
  val instance = ActionDebounceGuard(defaultWindowMs = 650L)
}

object NetworkAndMediaSafety {

  fun isInternetConnected(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val active = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(active) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
  }

  fun isInternalPrivateUri(
    rawUri: String,
    packageName: String,
    privateDirs: List<String> = emptyList(),
  ): Boolean {
    val clean = rawUri.trim()
    if (clean.isBlank()) return false
    val parsed = runCatching { java.net.URI(clean) }.getOrNull()
    val scheme = parsed?.scheme?.lowercase() ?: if (clean.startsWith("/")) "file" else ""

    if (scheme == "file" || scheme.isBlank()) {
      val rawPath = parsed?.path ?: clean
      val normalized =
        runCatching { File(rawPath).canonicalPath }.getOrDefault(rawPath).replace('\\', '/')
      if (normalized.contains("/data/data/$packageName/") ||
        normalized == "/data/data/$packageName" ||
        Regex("^/data/user/\\d+/$packageName(/|$)").containsMatchIn(normalized) ||
        normalized.contains("/private_vault/") ||
        normalized.endsWith("/private_vault")
      ) {
        return true
      }
      return privateDirs.any { dir ->
        val normDir = dir.replace('\\', '/').trimEnd('/')
        normDir.isNotBlank() && (normalized == normDir || normalized.startsWith("$normDir/"))
      }
    }

    if (scheme == "content") {
      val authority = parsed?.host?.lowercase().orEmpty()
      val path = parsed?.path?.lowercase().orEmpty()
      if (authority == "${packageName.lowercase()}.fileprovider") return true
      if (path.contains("private_vault") || path.contains("/$packageName/".lowercase())) return true
    }

    return false
  }

  fun isInternalPrivateUri(context: Context, uri: Uri?): Boolean {
    if (uri == null) return false
    val privateDirs =
      buildList {
        runCatching { context.filesDir.canonicalPath }.getOrNull()?.let(::add)
        runCatching { context.cacheDir.canonicalPath }.getOrNull()?.let(::add)
        runCatching { context.dataDir.canonicalPath }.getOrNull()?.let(::add)
        runCatching { context.getDatabasePath("videhatak_studio.db").parentFile?.canonicalPath }
          .getOrNull()
          ?.let(::add)
      }
    return isInternalPrivateUri(uri.toString(), context.packageName, privateDirs)
  }

  fun isMediaUriAccessible(context: Context, uriString: String): Boolean {
    if (uriString.isBlank()) return false
    val uri = runCatching { uriString.toUri() }.getOrNull() ?: return false
    if (uri.scheme == "file") {
      val file = uri.path?.let(::File) ?: return false
      return file.exists() && file.canRead() && file.length() > 0L
    }
    return runCatching {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
        afd.length != 0L
      } ?: false
    }.getOrDefault(false)
  }
}

/**
 * Parses `videhatak://` deep links cleanly into strongly-typed routes & arguments.
 * Uses pure Java URI parsing internally so both Android runtime and JVM unit tests work identically.
 */
object DeepLinkRouter {
  fun parseDeepLinkUri(uri: Uri?): ParsedDeepLink? {
    if (uri == null) return null
    return parseRawUriString(uri.toString())
  }

  fun parseRawUriString(rawUri: String?): ParsedDeepLink? {
    val clean = rawUri?.trim().orEmpty()
    if (clean.isBlank()) return null
    val parsed = runCatching { java.net.URI(clean) }.getOrNull() ?: return null
    if (!parsed.scheme.equals("videhatak", ignoreCase = true)) return null

    val host = parsed.host?.lowercase().orEmpty()
    val path = parsed.path?.trim('/')?.lowercase().orEmpty()
    val targetKey = host.ifBlank { path }

    val params = parseQueryParams(parsed.rawQuery.orEmpty())
    val mediaUri = params["uri"].orEmpty().trim()
    val title = params["title"].orEmpty().trim()
    val urlParam = params["url"].orEmpty().trim()
    val tab = params["tab"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    return when (targetKey) {
      "studio", "home" -> ParsedDeepLink(DeepLinkDestination.STUDIO_HOME)
      "gallery" -> ParsedDeepLink(DeepLinkDestination.SMART_GALLERY)
      "downloads", "download" -> ParsedDeepLink(DeepLinkDestination.DOWNLOADS_CENTER, urlParam = urlParam)
      "editor", "edit" -> ParsedDeepLink(DeepLinkDestination.VIDEO_EDITOR, mediaUri = mediaUri, mediaTitle = title)
      "player", "play" -> ParsedDeepLink(DeepLinkDestination.PRO_PLAYER, mediaUri = mediaUri, mediaTitle = title)
      "doctor" -> ParsedDeepLink(DeepLinkDestination.VIDEO_DOCTOR, initialTab = tab)
      "capture", "teleprompter" -> ParsedDeepLink(DeepLinkDestination.CAPTURE_STUDIO, initialTab = tab)
      "audio" -> ParsedDeepLink(DeepLinkDestination.AUDIO_STUDIO)
      "vault", "security" -> ParsedDeepLink(DeepLinkDestination.SECURITY_VAULT, initialTab = tab)
      else -> ParsedDeepLink(DeepLinkDestination.STUDIO_HOME)
    }
  }

  private fun parseQueryParams(rawQuery: String): Map<String, String> {
    if (rawQuery.isBlank()) return emptyMap()
    val result = LinkedHashMap<String, String>()
    rawQuery.split('&').forEach { pair ->
      if (pair.isBlank()) return@forEach
      val eqIdx = pair.indexOf('=')
      val rawKey = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
      val rawVal = if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
      val key = runCatching { java.net.URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
      val value = runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
      if (key.isNotBlank()) result[key] = value
    }
    return result
  }
}

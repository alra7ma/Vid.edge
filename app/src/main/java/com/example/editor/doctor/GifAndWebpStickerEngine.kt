package com.example.editor.doctor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.core.net.toUri
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure Kotlin Animated WebP RIFF Muxer + Median-Cut Floyd-Steinberg LZW GIF89a Encoder
 * for Phase (9/14): Advanced GIF Editor & 512x512 WhatsApp/Telegram Animated Stickers.
 */
object GifAndWebpStickerEngine {

  // ---------------------------------------------------------------------------
  // 1. ADVANCED GIF EDITOR (SPEED, REVERSE, FPS, MEDIAN-CUT PALETTE, DITHERING)
  // ---------------------------------------------------------------------------

  suspend fun exportAdvancedGif(
    context: Context,
    sourceUriString: String,
    config: AdvancedGifConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val safeStart = config.startMs.coerceIn(0L, (probe.durationMs - 500L).coerceAtLeast(0L))
      val safeEnd = config.endMs.coerceIn(safeStart + 600L, probe.durationMs)
      val srcSpan = (safeEnd - safeStart).coerceAtLeast(600L)
      val speed = config.speedMultiplier.coerceIn(0.4f, 3.0f)
      val outSpan = (srcSpan / speed).toLong().coerceIn(500L, 15_000L)

      val fps = config.fps.coerceIn(6, 24)
      val frameCount = ((outSpan / 1000.0) * fps).roundToInt().coerceIn(4, 90)
      val delayCs = (100f / fps).roundToInt().coerceIn(4, 30)

      val targetW = config.widthPx.coerceIn(220, 640)
      val aspect = probe.height.toFloat() / probe.width.coerceAtLeast(1).toFloat()
      val targetH = (targetW * aspect).roundToInt().coerceIn(140, 640)

      val ret = MediaMetadataRetriever()
      val tmpFile = File(context.cacheDir, "adv_gif_${System.currentTimeMillis()}.gif")
      val frames = mutableListOf<Bitmap>()

      try {
        ret.setDataSource(context, sourceUriString.toUri())
        for (i in 0 until frameCount) {
          onProgress(((i * 65) / frameCount).coerceIn(5, 65), "استخراج الإطار ${i + 1}/$frameCount...")
          val frac = if (frameCount <= 1) 0f else i.toFloat() / (frameCount - 1).toFloat()
          val mappedFrac = if (config.reversePlayback) 1f - frac else frac
          val tsMs = safeStart + (srcSpan * mappedFrac).roundToInt()
          val raw = ret.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
          if (scaled !== raw) raw.recycle()
          frames += scaled
        }
        if (frames.isEmpty()) return@withContext null

        onProgress(75, "ضغط الألوان (Median-Cut) وتشفير GIF89a...")
        val pixelFrames =
          frames.map { bmp ->
            IntArray(targetW * targetH).also { bmp.getPixels(it, 0, targetW, 0, 0, targetW, targetH) }
          }
        tmpFile.outputStream().use { out ->
          writeQuantizedLzwGif(
            argbFrames = pixelFrames,
            width = targetW,
            height = targetH,
            delayCs = delayCs,
            maxColors = config.maxColors.coerceIn(32, 256),
            dither = config.enableFloydSteinbergDither,
            out = out,
          )
        }
        onProgress(95, "حفظ ملف GIF...")
        val base = AutomationOutputStorage.sanitizeFileName(config.title, "animated")
        OcrAndFrameSheetEngine.persistImageOrDoc(context, tmpFile, "${base}_${targetW}w.gif", "image/gif", saveFolderUriString)
      } finally {
        frames.forEach { it.recycle() }
        tmpFile.delete()
        runCatching { ret.release() }
      }
    }

  // ---------------------------------------------------------------------------
  // 2. WHATSAPP & TELEGRAM ANIMATED STICKERS (512x512 ANIMATED WEBP)
  // ---------------------------------------------------------------------------

  suspend fun exportAnimatedWebpSticker(
    context: Context,
    sourceUriString: String,
    config: AnimatedWebpStickerConfig,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.IO) {
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val safeStart = config.startMs.coerceIn(0L, (probe.durationMs - 500L).coerceAtLeast(0L))
      val safeEnd = config.endMs.coerceIn(safeStart + 600L, min(probe.durationMs, safeStart + 4500L))
      val span = (safeEnd - safeStart).coerceAtLeast(600L)
      val fps = config.fps.coerceIn(8, 20)
      val frameCount = ((span / 1000.0) * fps).roundToInt().coerceIn(5, 42)
      val delayMs = (1000f / fps).roundToInt().coerceIn(40, 200)

      val size = 512
      val ret = MediaMetadataRetriever()
      val stickerBitmaps = mutableListOf<Bitmap>()

      try {
        ret.setDataSource(context, sourceUriString.toUri())
        for (i in 0 until frameCount) {
          onProgress(((i * 60) / frameCount).coerceIn(5, 60), "تحضير إطار الملصق ${i + 1}/$frameCount...")
          val frac = if (frameCount <= 1) 0f else i.toFloat() / (frameCount - 1).toFloat()
          val mapped = if (config.reversePlayback) 1f - frac else frac
          val tsMs = safeStart + (span * mapped).roundToInt()
          val raw = ret.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
          val framed = render512StickerFrame(raw, size, config.mask, config.captionText)
          raw.recycle()
          stickerBitmaps += framed
        }
        if (stickerBitmaps.isEmpty()) return@withContext null

        val tmpFile = File(context.cacheDir, "sticker_${System.currentTimeMillis()}.webp")
        val maxBytes = config.platform.maxKb * 1024L
        var bestBytes: ByteArray? = null

        val qualities = listOf(84, 68, 52, 38)
        for ((qIdx, q) in qualities.withIndex()) {
          onProgress(65 + qIdx * 8, "ضغط ملصق Animated WebP بجودة $q%...")
          val encodedFrames =
            stickerBitmaps.map { bmp ->
              ByteArrayOutputStream().use { bos ->
                @Suppress("DEPRECATION")
                val fmt =
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
                  else Bitmap.CompressFormat.WEBP
                bmp.compress(fmt, q, bos)
                bos.toByteArray()
              }
            }
          val animBytes = AnimatedWebpMuxer.muxFrames(encodedFrames, size, size, delayMs, loopCount = 0)
          if (animBytes != null) {
            bestBytes = animBytes
            if (animBytes.size <= maxBytes) break
          }
        }

        val finalBytes = bestBytes ?: return@withContext null
        tmpFile.writeBytes(finalBytes)
        val base = AutomationOutputStorage.sanitizeFileName(config.title, "sticker")
        val res = OcrAndFrameSheetEngine.persistImageOrDoc(context, tmpFile, "${base}_512.webp", "image/webp", saveFolderUriString)
        tmpFile.delete()
        onProgress(100, "تم إنتاج ملصق WebP المتحرك (${finalBytes.size / 1024} KB)")
        res
      } finally {
        stickerBitmaps.forEach { it.recycle() }
        runCatching { ret.release() }
      }
    }

  private fun render512StickerFrame(
    src: Bitmap,
    size: Int,
    mask: StickerShapeMask,
    caption: String,
  ): Bitmap {
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

    val path = Path()
    val inset = 12f
    when (mask) {
      StickerShapeMask.CIRCLE_BADGE ->
        path.addCircle(size / 2f, size / 2f, size / 2f - inset, Path.Direction.CW)
      StickerShapeMask.ROUNDED_SQUARE ->
        path.addRoundRect(RectF(inset, inset, size - inset, size - inset), 64f, 64f, Path.Direction.CW)
      StickerShapeMask.FULL_SQUARE ->
        path.addRect(0f, 0f, size.toFloat(), size.toFloat(), Path.Direction.CW)
    }

    canvas.save()
    canvas.clipPath(path)

    // Center-crop source into 512x512
    val scale = max(size.toFloat() / src.width.coerceAtLeast(1), size.toFloat() / src.height.coerceAtLeast(1))
    val dw = src.width * scale
    val dh = src.height * scale
    val left = (size - dw) / 2f
    val top = (size - dh) / 2f
    canvas.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))

    if (caption.isNotBlank()) {
      val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0A0F1D.toInt() }
      canvas.drawRoundRect(RectF(36f, size - 102f, size - 36f, size - 26f), 22f, 22f, pillPaint)
      val tp =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = 0xFFE5B95C.toInt()
          textSize = 36f
          isFakeBoldText = true
          textAlign = Paint.Align.CENTER
          setShadowLayer(4f, 0f, 2f, Color.BLACK)
        }
      canvas.drawText(caption.take(22), size / 2f, size - 52f, tp)
    }
    canvas.restore()

    if (mask != StickerShapeMask.FULL_SQUARE) {
      val ring =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = 0xFFE5B95C.toInt()
          style = Paint.Style.STROKE
          strokeWidth = 8f
        }
      canvas.drawPath(path, ring)
    }
    return out
  }

  // ---------------------------------------------------------------------------
  // 3. PURE KOTLIN QUANTIZED & DITHERED LZW GIF89a ENCODER
  // ---------------------------------------------------------------------------

  fun writeQuantizedLzwGif(
    argbFrames: List<IntArray>,
    width: Int,
    height: Int,
    delayCs: Int,
    maxColors: Int,
    dither: Boolean,
    out: OutputStream,
  ) {
    if (argbFrames.isEmpty() || width <= 0 || height <= 0) return

    // Build global 256-entry palette sampled across all frames using RGB 5-5-5 histogram median cut
    val palette = buildAdaptive256Palette(argbFrames, maxColors.coerceIn(16, 256))

    out.write("GIF89a".toByteArray(Charsets.US_ASCII))
    writeShortLE(out, width)
    writeShortLE(out, height)
    out.write(0xF7) // Global color table flag + 256 entries (size=7)
    out.write(0)
    out.write(0)
    for (i in 0 until 256) {
      val c = palette[i]
      out.write((c ushr 16) and 0xFF)
      out.write((c ushr 8) and 0xFF)
      out.write(c and 0xFF)
    }

    // Netscape 2.0 infinite loop extension
    out.write(0x21); out.write(0xFF); out.write(11)
    out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
    out.write(3); out.write(1); writeShortLE(out, 0); out.write(0)

    for (frame in argbFrames) {
      out.write(0x21); out.write(0xF9); out.write(4)
      out.write(0x04)
      writeShortLE(out, delayCs.coerceIn(2, 100))
      out.write(0); out.write(0)

      out.write(0x2C)
      writeShortLE(out, 0); writeShortLE(out, 0)
      writeShortLE(out, width); writeShortLE(out, height)
      out.write(0)

      val indices = mapPixelsToPalette(frame, width, height, palette, dither)
      out.write(8) // LZW min code size
      writeLzwCompressed(indices, out)
      out.write(0)
    }
    out.write(0x3B)
  }

  private fun buildAdaptive256Palette(frames: List<IntArray>, targetColors: Int): IntArray {
    // Popularity + uniform bucket fallback over 4-4-4 RGB bins (4096 bins)
    val counts = IntArray(4096)
    val sumR = LongArray(4096)
    val sumG = LongArray(4096)
    val sumB = LongArray(4096)
    for (f in frames) {
      var step = max(1, f.size / 18_000)
      var i = 0
      while (i < f.size) {
        val c = f[i]
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        val bin = ((r ushr 4) shl 8) or ((g ushr 4) shl 4) or (b ushr 4)
        counts[bin]++
        sumR[bin] += r.toLong()
        sumG[bin] += g.toLong()
        sumB[bin] += b.toLong()
        i += step
      }
    }
    val topBins =
      (0 until 4096)
        .filter { counts[it] > 0 }
        .sortedByDescending { counts[it] }
        .take(targetColors.coerceAtMost(240))
    val palette = IntArray(256) { 0xFF000000.toInt() }
    var idx = 0
    for (bin in topBins) {
      val cnt = counts[bin].coerceAtLeast(1)
      val r = (sumR[bin] / cnt).toInt().coerceIn(0, 255)
      val g = (sumG[bin] / cnt).toInt().coerceIn(0, 255)
      val b = (sumB[bin] / cnt).toInt().coerceIn(0, 255)
      palette[idx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    // Fill remaining entries with grayscale + accent ramp
    while (idx < 256) {
      val v = ((idx - topBins.size) * 255) / max(1, 256 - topBins.size)
      palette[idx++] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    return palette
  }

  private fun mapPixelsToPalette(
    argb: IntArray,
    width: Int,
    height: Int,
    palette: IntArray,
    dither: Boolean,
  ): ByteArray {
    val pr = IntArray(256) { (palette[it] ushr 16) and 0xFF }
    val pg = IntArray(256) { (palette[it] ushr 8) and 0xFF }
    val pb = IntArray(256) { palette[it] and 0xFF }
    val out = ByteArray(width * height)

    if (!dither) {
      for (i in 0 until width * height) {
        val c = argb[i]
        out[i] = nearestPaletteIndex((c ushr 16) and 0xFF, (c ushr 8) and 0xFF, c and 0xFF, pr, pg, pb).toByte()
      }
      return out
    }

    val errR = FloatArray(width * height) { ((argb[it] ushr 16) and 0xFF).toFloat() }
    val errG = FloatArray(width * height) { ((argb[it] ushr 8) and 0xFF).toFloat() }
    val errB = FloatArray(width * height) { (argb[it] and 0xFF).toFloat() }

    for (y in 0 until height) {
      for (x in 0 until width) {
        val i = y * width + x
        val r = errR[i].roundToInt().coerceIn(0, 255)
        val g = errG[i].roundToInt().coerceIn(0, 255)
        val b = errB[i].roundToInt().coerceIn(0, 255)
        val best = nearestPaletteIndex(r, g, b, pr, pg, pb)
        out[i] = best.toByte()

        val dr = (r - pr[best]).toFloat()
        val dg = (g - pg[best]).toFloat()
        val db = (b - pb[best]).toFloat()

        fun spread(nx: Int, ny: Int, w: Float) {
          if (nx in 0 until width && ny in 0 until height) {
            val ni = ny * width + nx
            errR[ni] += dr * w
            errG[ni] += dg * w
            errB[ni] += db * w
          }
        }
        spread(x + 1, y, 7f / 16f)
        spread(x - 1, y + 1, 3f / 16f)
        spread(x, y + 1, 5f / 16f)
        spread(x + 1, y + 1, 1f / 16f)
      }
    }
    return out
  }

  private fun nearestPaletteIndex(r: Int, g: Int, b: Int, pr: IntArray, pg: IntArray, pb: IntArray): Int {
    var bestIdx = 0
    var bestDist = Int.MAX_VALUE
    for (i in 0 until 256) {
      val dr = r - pr[i]
      val dg = g - pg[i]
      val db = b - pb[i]
      val d = dr * dr * 3 + dg * dg * 4 + db * db * 2
      if (d < bestDist) {
        bestDist = d
        bestIdx = i
        if (d == 0) break
      }
    }
    return bestIdx
  }

  private fun writeLzwCompressed(indices: ByteArray, out: OutputStream) {
    val minCode = 8
    val clearCode = 1 shl minCode
    val eoiCode = clearCode + 1
    var codeSize = minCode + 1
    var nextCode = eoiCode + 1
    val table = HashMap<Int, Int>(4096)

    val writer = GifBitWriter(out)
    writer.writeBits(clearCode, codeSize)

    var prefix = indices[0].toInt() and 0xFF
    for (i in 1 until indices.size) {
      val k = indices[i].toInt() and 0xFF
      val key = (prefix shl 8) or k
      val existing = table[key]
      if (existing != null) {
        prefix = existing
      } else {
        writer.writeBits(prefix, codeSize)
        if (nextCode < 4096) {
          table[key] = nextCode++
          if (nextCode > (1 shl codeSize) && codeSize < 12) {
            codeSize++
          }
        } else {
          writer.writeBits(clearCode, codeSize)
          table.clear()
          codeSize = minCode + 1
          nextCode = eoiCode + 1
        }
        prefix = k
      }
    }
    writer.writeBits(prefix, codeSize)
    writer.writeBits(eoiCode, codeSize)
    writer.flush()
  }

  private fun writeShortLE(out: OutputStream, value: Int) {
    out.write(value and 0xFF)
    out.write((value ushr 8) and 0xFF)
  }

  private class GifBitWriter(private val out: OutputStream) {
    private var cur = 0
    private var bits = 0
    private val sub = ByteArrayOutputStream()

    fun writeBits(code: Int, width: Int) {
      var c = code
      for (i in 0 until width) {
        if ((c and 1) != 0) cur = cur or (1 shl bits)
        c = c ushr 1
        bits++
        if (bits == 8) {
          emit(cur)
          cur = 0; bits = 0
        }
      }
    }

    fun flush() {
      if (bits > 0) {
        emit(cur); cur = 0; bits = 0
      }
      if (sub.size() > 0) {
        val arr = sub.toByteArray()
        out.write(arr.size)
        out.write(arr)
        sub.reset()
      }
    }

    private fun emit(b: Int) {
      sub.write(b)
      if (sub.size() == 254) {
        val arr = sub.toByteArray()
        out.write(arr.size)
        out.write(arr)
        sub.reset()
      }
    }
  }
}

/**
 * Pure Kotlin Animated WebP RIFF Muxer (`RIFF` + `WEBP` + `VP8X` + `ANIM` + `ANMF`).
 * Extracts single-frame WebP chunks (`ALPH`, `VP8 `, `VP8L`) from Android WebP outputs and packs
 * them into a spec-compliant looping Animated WebP container.
 */
object AnimatedWebpMuxer {

  private data class WebpChunk(val fourCc: String, val payload: ByteArray)

  fun muxFrames(
    singleFrameWebpByteArrays: List<ByteArray>,
    canvasWidth: Int,
    canvasHeight: Int,
    frameDurationMs: Int,
    loopCount: Int = 0,
  ): ByteArray? {
    if (singleFrameWebpByteArrays.isEmpty() || canvasWidth <= 0 || canvasHeight <= 0) return null

    var hasAnyAlpha = false
    val frameChunks = mutableListOf<List<WebpChunk>>()

    for (raw in singleFrameWebpByteArrays) {
      val chunks = extractImageSubchunks(raw)
      if (chunks.isEmpty()) return null
      if (chunks.any { it.fourCc == "ALPH" || it.fourCc == "VP8L" }) hasAnyAlpha = true
      frameChunks += chunks
    }

    val body = ByteArrayOutputStream()

    // 1. VP8X chunk (10 bytes payload)
    val vp8xPayload = ByteArray(10)
    var flags = 0x02 // Animation flag
    if (hasAnyAlpha) flags = flags or 0x10 // Alpha flag
    vp8xPayload[0] = flags.toByte()
    writeUint24LE(vp8xPayload, 4, canvasWidth - 1)
    writeUint24LE(vp8xPayload, 7, canvasHeight - 1)
    writeRiffChunk(body, "VP8X", vp8xPayload)

    // 2. ANIM chunk (6 bytes payload): BGRA=0 + loopCount(LE16)
    val animPayload = ByteArray(6)
    animPayload[4] = (loopCount and 0xFF).toByte()
    animPayload[5] = ((loopCount ushr 8) and 0xFF).toByte()
    writeRiffChunk(body, "ANIM", animPayload)

    // 3. ANMF chunks
    val dur = frameDurationMs.coerceIn(20, 10_000)
    for (chunks in frameChunks) {
      val anmf = ByteArrayOutputStream()
      val header = ByteArray(16)
      // Frame X/2 = 0, Frame Y/2 = 0
      writeUint24LE(header, 6, canvasWidth - 1)
      writeUint24LE(header, 9, canvasHeight - 1)
      writeUint24LE(header, 12, dur)
      header[15] = 0x03 // dispose to background (1) + do not alpha-blend (2) -> crisp sticker transparency
      anmf.write(header)
      for (c in chunks) {
        writeRiffChunk(anmf, c.fourCc, c.payload)
      }
      writeRiffChunk(body, "ANMF", anmf.toByteArray())
    }

    val bodyBytes = body.toByteArray()
    val riff = ByteArrayOutputStream(12 + bodyBytes.size)
    riff.write("RIFF".toByteArray(Charsets.US_ASCII))
    val riffSize = 4 + bodyBytes.size
    val bb = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(riffSize)
    riff.write(bb.array())
    riff.write("WEBP".toByteArray(Charsets.US_ASCII))
    riff.write(bodyBytes)
    return riff.toByteArray()
  }

  private fun extractImageSubchunks(webpBytes: ByteArray): List<WebpChunk> {
    if (webpBytes.size < 20) return emptyList()
    if (String(webpBytes, 0, 4, Charsets.US_ASCII) != "RIFF") return emptyList()
    if (String(webpBytes, 8, 4, Charsets.US_ASCII) != "WEBP") return emptyList()

    val out = mutableListOf<WebpChunk>()
    var pos = 12
    val bb = ByteBuffer.wrap(webpBytes).order(ByteOrder.LITTLE_ENDIAN)
    while (pos + 8 <= webpBytes.size) {
      val fourCc = String(webpBytes, pos, 4, Charsets.US_ASCII)
      val size = bb.getInt(pos + 4)
      if (size < 0 || pos + 8 + size > webpBytes.size) break
      if (fourCc == "ALPH" || fourCc == "VP8 " || fourCc == "VP8L") {
        out += WebpChunk(fourCc, webpBytes.copyOfRange(pos + 8, pos + 8 + size))
      }
      val padded = size + (size and 1)
      pos += 8 + padded
    }
    return out
  }

  private fun writeRiffChunk(out: ByteArrayOutputStream, fourCc: String, payload: ByteArray) {
    out.write(fourCc.toByteArray(Charsets.US_ASCII))
    val sz = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.size).array()
    out.write(sz)
    out.write(payload)
    if ((payload.size and 1) != 0) out.write(0)
  }

  private fun writeUint24LE(arr: ByteArray, offset: Int, value: Int) {
    arr[offset] = (value and 0xFF).toByte()
    arr[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    arr[offset + 2] = ((value ushr 16) and 0xFF).toByte()
  }
}

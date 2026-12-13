package com.example.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.palette.graphics.Palette
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AmbientPaletteColors(
  val primaryGlow: Int = 0xFFE5B95C.toInt(),
  val secondaryGlow: Int = 0xFF38BDF8.toInt(),
  val dominant: Int = 0xFF172033.toInt(),
  val vibrant: Int = 0xFFE5B95C.toInt(),
  val muted: Int = 0xFF334155.toInt(),
  val swatchesArgb: List<Int> = emptyList(),
)

data class ExportedClipResult(
  val displayName: String,
  val outputUriString: String,
  val sizeBytes: Long,
  val isGif: Boolean,
)

/**
 * Handles real video frame extraction for scrubbing thumbnails, Palette API color extraction,
 * Eyedropper pixel sampling, lossless MediaMuxer MP4 clip cutting, and animated GIF89a export.
 */
object ClipAndPaletteEngine {

  suspend fun extractFrameAt(context: Context, uri: Uri, positionMs: Long): Bitmap? =
    withContext(Dispatchers.IO) {
      val cacheKey =
        com.example.domain.util.PerformanceAndMemoryManager.buildFrameKey(
          uriString = uri.toString(),
          positionMs = positionMs,
        )
      com.example.domain.util.PerformanceAndMemoryManager.getCachedFrame(cacheKey)?.let { cached ->
        return@withContext cached
      }
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, uri)
        val bmp =
          retriever.getFrameAtTime(
            positionMs.coerceAtLeast(0L) * 1000L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
          )
        if (bmp != null) {
          com.example.domain.util.PerformanceAndMemoryManager.putCachedFrame(cacheKey, bmp)
        }
        bmp
      } catch (_: Exception) {
        null
      } finally {
        runCatching { retriever.release() }
      }
    }

  suspend fun extractDominantPalette(bitmap: Bitmap): AmbientPaletteColors =
    withContext(Dispatchers.Default) {
      val palette = Palette.from(bitmap).maximumColorCount(12).generate()
      val dominant = palette.getDominantColor(0xFF172033.toInt())
      val vibrant = palette.getVibrantColor(palette.getLightVibrantColor(0xFFE5B95C.toInt()))
      val muted = palette.getMutedColor(palette.getDarkVibrantColor(0xFF38BDF8.toInt()))
      val swatches = palette.swatches.sortedByDescending { it.population }.take(6).map { it.rgb }
      AmbientPaletteColors(
        primaryGlow = vibrant,
        secondaryGlow = muted,
        dominant = dominant,
        vibrant = vibrant,
        muted = muted,
        swatchesArgb = swatches,
      )
    }

  fun samplePixelColor(bitmap: Bitmap, normX: Float, normY: Float): Int {
    val px = (normX.coerceIn(0f, 1f) * (bitmap.width - 1)).toInt()
    val py = (normY.coerceIn(0f, 1f) * (bitmap.height - 1)).toInt()
    return bitmap.getPixel(px, py)
  }

  /**
   * Lossless fast MP4 clip export using MediaExtractor + MediaMuxer into SAF save folder (or app exports).
   */
  suspend fun exportMp4Clip(
    context: Context,
    sourceUri: Uri,
    startMs: Long,
    endMs: Long,
    clipTitle: String,
    saveFolderUriString: String?,
  ): ExportedClipResult? =
    withContext(Dispatchers.IO) {
      val safeStartUs = startMs.coerceAtLeast(0L) * 1000L
      val safeEndUs = endMs.coerceAtLeast(startMs + 500L) * 1000L
      val tempFile = File(context.cacheDir, "clip_${System.currentTimeMillis()}.mp4")
      val extractor = MediaExtractor()
      var muxer: MediaMuxer? = null

      try {
        extractor.setDataSource(context, sourceUri, null)
        muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        val trackCount = extractor.trackCount
        val indexMap = mutableMapOf<Int, Int>()
        var maxBufferSize = 512 * 1024

        for (i in 0 until trackCount) {
          val format = extractor.getTrackFormat(i)
          val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
          if (mime.startsWith("video/") || mime.startsWith("audio/")) {
            extractor.selectTrack(i)
            val dstTrack = muxer.addTrack(format)
            indexMap[i] = dstTrack
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
              maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
          }
        }

        if (indexMap.isEmpty()) return@withContext null

        muxer.start()
        extractor.seekTo(safeStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        val buffer = ByteBuffer.allocate(maxBufferSize)
        val bufferInfo = MediaCodec.BufferInfo()

        while (true) {
          bufferInfo.offset = 0
          bufferInfo.size = extractor.readSampleData(buffer, 0)
          if (bufferInfo.size < 0) break

          val sampleTimeUs = extractor.sampleTime
          if (sampleTimeUs > safeEndUs) break

          val trackIndex = extractor.sampleTrackIndex
          val dstIndex = indexMap[trackIndex]
          if (dstIndex != null && sampleTimeUs >= safeStartUs) {
            bufferInfo.presentationTimeUs = sampleTimeUs - safeStartUs
            bufferInfo.flags = com.example.editor.mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
            muxer.writeSampleData(dstIndex, buffer, bufferInfo)
          }
          extractor.advance()
        }

        muxer.stop()
        muxer.release()
        muxer = null

        val safeName = "${clipTitle.replace(Regex("[^a-zA-Z0-9_\\u0600-\\u06FF-]"), "_")}.mp4"
        persistOutputFile(context, tempFile, safeName, "video/mp4", saveFolderUriString, isGif = false)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
        runCatching { tempFile.delete() }
      }
    }

  /**
   * Captures frames from [startMs]..[endMs] and encodes an animated GIF89a file.
   */
  suspend fun exportAnimatedGif(
    context: Context,
    sourceUri: Uri,
    startMs: Long,
    endMs: Long,
    clipTitle: String,
    saveFolderUriString: String?,
  ): ExportedClipResult? =
    withContext(Dispatchers.IO) {
      val duration = (endMs - startMs).coerceIn(1000L, 12_000L)
      val frameCount = (duration / 200L).toInt().coerceIn(5, 24)
      val stepMs = duration / frameCount
      val tempFile = File(context.cacheDir, "gif_${System.currentTimeMillis()}.gif")
      val retriever = MediaMetadataRetriever()

      try {
        retriever.setDataSource(context, sourceUri)
        val frames = mutableListOf<Bitmap>()
        for (i in 0 until frameCount) {
          val tUs = (startMs + i * stepMs) * 1000L
          val raw =
            retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
              ?: continue
          val scaled = Bitmap.createScaledBitmap(raw, 320, 180, true)
          if (scaled !== raw) raw.recycle()
          frames.add(scaled)
        }
        if (frames.isEmpty()) return@withContext null

        tempFile.outputStream().use { out ->
          SimpleGif89aWriter.writeAnimatedGif(frames, delayCs = (stepMs / 10L).toInt().coerceIn(8, 30), out)
        }
        frames.forEach { it.recycle() }

        val safeName = "${clipTitle.replace(Regex("[^a-zA-Z0-9_\\u0600-\\u06FF-]"), "_")}.gif"
        persistOutputFile(context, tempFile, safeName, "image/gif", saveFolderUriString, isGif = true)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { retriever.release() }
        runCatching { tempFile.delete() }
      }
    }

  private fun persistOutputFile(
    context: Context,
    sourceTempFile: File,
    fileName: String,
    mimeType: String,
    saveFolderUriString: String?,
    isGif: Boolean,
  ): ExportedClipResult? {
    if (!sourceTempFile.exists() || sourceTempFile.length() == 0L) return null

    if (!saveFolderUriString.isNullOrBlank()) {
      val treeDoc = runCatching { DocumentFile.fromTreeUri(context, saveFolderUriString.toUri()) }.getOrNull()
      val targetDoc = treeDoc?.createFile(mimeType, fileName)
      if (targetDoc != null) {
        val copied =
          runCatching {
            context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
              sourceTempFile.inputStream().use { input -> input.copyTo(out) }
            }
            true
          }.getOrDefault(false)
        if (copied) {
          return ExportedClipResult(
            displayName = targetDoc.name ?: fileName,
            outputUriString = targetDoc.uri.toString(),
            sizeBytes = sourceTempFile.length(),
            isGif = isGif,
          )
        }
      }
    }

    val exportsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "exports").apply { mkdirs() }
    val destFile = File(exportsDir, fileName)
    sourceTempFile.copyTo(destFile, overwrite = true)
    return ExportedClipResult(
      displayName = destFile.name,
      outputUriString = Uri.fromFile(destFile).toString(),
      sizeBytes = destFile.length(),
      isGif = isGif,
    )
  }
}

/**
 * Pure-Kotlin GIF89a animated image writer using a deterministic 6x6x6 web-safe 216-color
 * global color table + uncompressed LZW blocks (valid GIF89a in every browser/viewer).
 */
object SimpleGif89aWriter {

  fun buildHeaderBytes(width: Int, height: Int): ByteArray {
    val bos = ByteArrayOutputStream()
    bos.write("GIF89a".toByteArray(Charsets.US_ASCII))
    writeShortLE(bos, width)
    writeShortLE(bos, height)
    // Global Color Table Flag=1, ColorRes=7, Sort=0, Size=7 (256 colors) -> 0xF7
    bos.write(0xF7)
    bos.write(0x00) // bg color index
    bos.write(0x00) // pixel aspect ratio

    // 216 web-safe RGB entries + 40 grayscale/padding = 256 entries
    for (r in 0..5) {
      for (g in 0..5) {
        for (b in 0..5) {
          bos.write(r * 51)
          bos.write(g * 51)
          bos.write(b * 51)
        }
      }
    }
    for (i in 216 until 256) {
      val v = ((i - 216) * 255) / 39
      bos.write(v)
      bos.write(v)
      bos.write(v)
    }

    // Netscape 2.0 looping extension
    bos.write(0x21)
    bos.write(0xFF)
    bos.write(11)
    bos.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
    bos.write(3)
    bos.write(1)
    writeShortLE(bos, 0) // infinite loop
    bos.write(0)
    return bos.toByteArray()
  }

  fun writeAnimatedGif(frames: List<Bitmap>, delayCs: Int, out: OutputStream) {
    if (frames.isEmpty()) return
    val w = frames.first().width
    val h = frames.first().height
    out.write(buildHeaderBytes(w, h))

    for (bitmap in frames) {
      // Graphic Control Extension
      out.write(0x21)
      out.write(0xF9)
      out.write(4)
      out.write(0x04) // disposal=1
      writeShortLE(out, delayCs)
      out.write(0) // transparent index
      out.write(0)

      // Image Descriptor
      out.write(0x2C)
      writeShortLE(out, 0)
      writeShortLE(out, 0)
      writeShortLE(out, w)
      writeShortLE(out, h)
      out.write(0)

      // Image Data: LZW minimum code size = 8
      out.write(8)
      val pixels = IntArray(w * h)
      bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
      val indices =
        ByteArray(pixels.size) { idx ->
          val argb = pixels[idx]
          val r = (Color.red(argb) * 5 + 127) / 255
          val g = (Color.green(argb) * 5 + 127) / 255
          val b = (Color.blue(argb) * 5 + 127) / 255
          (r * 36 + g * 6 + b).toByte()
        }
      writeUncompressedLzwStream(indices, out)
      out.write(0) // block terminator
    }

    out.write(0x3B) // GIF Trailer
  }

  private fun writeUncompressedLzwStream(indices: ByteArray, out: OutputStream) {
    // Emit 9-bit codes using clear code (256) every 120 pixels so no dictionary overflow occurs
    val bitBuffer = BitWriter(out)
    bitBuffer.writeBits(256, 9) // Clear code
    var countSinceClear = 0
    for (b in indices) {
      bitBuffer.writeBits(b.toInt() and 0xFF, 9)
      countSinceClear++
      if (countSinceClear >= 120) {
        bitBuffer.writeBits(256, 9)
        countSinceClear = 0
      }
    }
    bitBuffer.writeBits(257, 9) // End of Information
    bitBuffer.flush()
  }

  private fun writeShortLE(out: OutputStream, value: Int) {
    out.write(value and 0xFF)
    out.write((value ushr 8) and 0xFF)
  }

  private class BitWriter(private val out: OutputStream) {
    private var currentByte = 0
    private var bitCount = 0
    private val subBlock = ByteArrayOutputStream()

    fun writeBits(code: Int, width: Int) {
      var c = code
      for (i in 0 until width) {
        if ((c and 1) != 0) {
          currentByte = currentByte or (1 shl bitCount)
        }
        c = c ushr 1
        bitCount++
        if (bitCount == 8) {
          emitByte(currentByte)
          currentByte = 0
          bitCount = 0
        }
      }
    }

    fun flush() {
      if (bitCount > 0) {
        emitByte(currentByte)
        currentByte = 0
        bitCount = 0
      }
      if (subBlock.size() > 0) {
        val bytes = subBlock.toByteArray()
        out.write(bytes.size)
        out.write(bytes)
        subBlock.reset()
      }
    }

    private fun emitByte(b: Int) {
      subBlock.write(b)
      if (subBlock.size() == 254) {
        val bytes = subBlock.toByteArray()
        out.write(bytes.size)
        out.write(bytes)
        subBlock.reset()
      }
    }
  }
}

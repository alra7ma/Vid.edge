package com.example.editor.automation

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class Mp4BoxEntry(
  val type: String,
  val offset: Long,
  val size: Long,
  val headerSize: Int,
)

enum class MoovPlacementStatus(val labelAr: String) {
  ALREADY_FAST_START("مهيأ مسبقاً للبث السريع (moov قبل mdat)"),
  NEEDS_RELOCATION("يحتاج نقل moov إلى بداية الملف للبث الفوري"),
  NOT_MP4("ملف غير متوافق أو لا يحتوي ذرة moov"),
}

/**
 * Pure Kotlin ISO Base Media File Format (MP4/MOV) Fast-Start Atom Relocator.
 * Relocates the `moov` box immediately after `ftyp` (before `mdat`) and shifts
 * all 32-bit `stco` and 64-bit `co64` chunk offset tables inside `moov` by `+moov.size`
 * with zero re-encoding.
 */
object Mp4FastStartRelocator {

  private val CONTAINER_BOXES = setOf("moov", "trak", "mdia", "minf", "stbl", "edts", "udta", "meta")

  fun inspectMoovPlacement(file: File): MoovPlacementStatus {
    if (!file.exists() || file.length() < 16L) return MoovPlacementStatus.NOT_MP4
    val boxes = readTopLevelBoxes(file)
    val moovIdx = boxes.indexOfFirst { it.type == "moov" }
    val mdatIdx = boxes.indexOfFirst { it.type == "mdat" }
    if (moovIdx < 0 || mdatIdx < 0) return MoovPlacementStatus.NOT_MP4
    return if (moovIdx < mdatIdx) MoovPlacementStatus.ALREADY_FAST_START
    else MoovPlacementStatus.NEEDS_RELOCATION
  }

  fun readTopLevelBoxes(file: File): List<Mp4BoxEntry> {
    val result = mutableListOf<Mp4BoxEntry>()
    val len = file.length()
    RandomAccessFile(file, "r").use { raf ->
      var pos = 0L
      val hdr = ByteArray(16)
      while (pos + 8L <= len) {
        raf.seek(pos)
        if (raf.read(hdr, 0, 8) < 8) break
        val bb = ByteBuffer.wrap(hdr, 0, 8).order(ByteOrder.BIG_ENDIAN)
        val size32 = bb.int.toLong() and 0xFFFFFFFFL
        val typeBytes = hdr.copyOfRange(4, 8)
        val type = String(typeBytes, StandardCharsets.US_ASCII)
        var boxSize = size32
        var hdrSize = 8
        if (size32 == 1L) {
          if (pos + 16L > len) break
          if (raf.read(hdr, 8, 8) < 8) break
          boxSize = ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).long
          hdrSize = 16
        } else if (size32 == 0L) {
          boxSize = len - pos
        }
        if (boxSize < hdrSize.toLong() || pos + boxSize > len) break
        result += Mp4BoxEntry(type = type, offset = pos, size = boxSize, headerSize = hdrSize)
        pos += boxSize
      }
    }
    return result
  }

  /**
   * Produces a streaming-ready Fast-Start MP4 at [outputFile].
   * Returns true if relocation succeeded or file was already Fast-Start (copied cleanly).
   */
  fun relocateMoovBeforeMdat(inputFile: File, outputFile: File): Boolean {
    if (!inputFile.exists() || inputFile.length() < 16L) return false
    val boxes = readTopLevelBoxes(inputFile)
    val moov = boxes.firstOrNull { it.type == "moov" } ?: return false
    val mdat = boxes.firstOrNull { it.type == "mdat" } ?: return false

    if (moov.offset < mdat.offset) {
      inputFile.copyTo(outputFile, overwrite = true)
      return true
    }

    // Safety cap: moov metadata box in memory (typical < 20 MB even for long 4K movies)
    if (moov.size > 64L * 1024L * 1024L) return false
    val moovBytes = ByteArray(moov.size.toInt())
    RandomAccessFile(inputFile, "r").use { raf ->
      raf.seek(moov.offset)
      raf.readFully(moovBytes)
    }

    // All chunks inside mdat shift forward by moov.size bytes (if free boxes precede mdat, they stay before moov or after moov)
    // Order written: [ftyp (if any)] + [moov (patched)] + [all other boxes except ftyp & moov in original order]
    val ftyp = boxes.firstOrNull { it.type == "ftyp" }
    val shiftDelta = moov.size
    patchChunkOffsetsInBox(moovBytes, 0, moovBytes.size, shiftDelta)

    outputFile.outputStream().buffered(256 * 1024).use { out ->
      RandomAccessFile(inputFile, "r").use { raf ->
        if (ftyp != null) {
          copyRange(raf, ftyp.offset, ftyp.size, out)
        }
        out.write(moovBytes)
        for (box in boxes) {
          if (box === ftyp || box === moov) continue
          copyRange(raf, box.offset, box.size, out)
        }
      }
    }
    return outputFile.exists() && outputFile.length() == inputFile.length()
  }

  private fun copyRange(
    raf: RandomAccessFile,
    offset: Long,
    size: Long,
    out: java.io.OutputStream,
  ) {
    raf.seek(offset)
    val buf = ByteArray(128 * 1024)
    var remaining = size
    while (remaining > 0L) {
      val toRead = minOf(buf.size.toLong(), remaining).toInt()
      val read = raf.read(buf, 0, toRead)
      if (read <= 0) break
      out.write(buf, 0, read)
      remaining -= read
    }
  }

  internal fun patchChunkOffsetsInBox(data: ByteArray, start: Int, end: Int, delta: Long) {
    val bb = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
    var pos = start
    while (pos + 8 <= end) {
      val size32 = bb.getInt(pos).toLong() and 0xFFFFFFFFL
      val type = String(data, pos + 4, 4, StandardCharsets.US_ASCII)
      var boxSize = size32
      var hdrSize = 8
      if (size32 == 1L && pos + 16 <= end) {
        boxSize = bb.getLong(pos + 8)
        hdrSize = 16
      } else if (size32 == 0L) {
        boxSize = (end - pos).toLong()
      }
      if (boxSize < hdrSize || pos + boxSize > end) break
      val boxEnd = pos + boxSize.toInt()
      val payloadStart = pos + hdrSize

      when (type) {
        "stco" -> {
          // version(1) + flags(3) + entry_count(4) + entries[4 * count]
          if (payloadStart + 8 <= boxEnd) {
            val count = bb.getInt(payloadStart + 4)
            var entryPos = payloadStart + 8
            for (i in 0 until count) {
              if (entryPos + 4 > boxEnd) break
              val oldVal = bb.getInt(entryPos).toLong() and 0xFFFFFFFFL
              bb.putInt(entryPos, (oldVal + delta).toInt())
              entryPos += 4
            }
          }
        }
        "co64" -> {
          if (payloadStart + 8 <= boxEnd) {
            val count = bb.getInt(payloadStart + 4)
            var entryPos = payloadStart + 8
            for (i in 0 until count) {
              if (entryPos + 8 > boxEnd) break
              val oldVal = bb.getLong(entryPos)
              bb.putLong(entryPos, oldVal + delta)
              entryPos += 8
            }
          }
        }
        "meta" -> {
          // FullBox has 4 extra bytes (version + flags) before child boxes
          if (payloadStart + 4 < boxEnd) {
            patchChunkOffsetsInBox(data, payloadStart + 4, boxEnd, delta)
          }
        }
        in CONTAINER_BOXES -> {
          patchChunkOffsetsInBox(data, payloadStart, boxEnd, delta)
        }
      }
      pos = boxEnd
    }
  }
}

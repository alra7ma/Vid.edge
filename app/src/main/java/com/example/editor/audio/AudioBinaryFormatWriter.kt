package com.example.editor.audio

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin binary audio writers/readers (WAV, ID3v2.3 + APIC cover art, lossless FLAC)
 * backing [AudioCreativeGenerators].
 */
internal object AudioBinaryFormatWriter {

  fun writeWavBytes(buffer: StereoPcmBuffer): ByteArray {
    val n = buffer.frameCount
    val channels = 2
    val bitsPerSample = 16
    val dataBytes = n * channels * (bitsPerSample / 8)
    val totalLen = 44 + dataBytes
    val bb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)

    bb.put("RIFF".toByteArray(StandardCharsets.US_ASCII))
    bb.putInt(36 + dataBytes)
    bb.put("WAVE".toByteArray(StandardCharsets.US_ASCII))
    bb.put("fmt ".toByteArray(StandardCharsets.US_ASCII))
    bb.putInt(16)
    bb.putShort(1)
    bb.putShort(channels.toShort())
    bb.putInt(buffer.sampleRate)
    bb.putInt(buffer.sampleRate * channels * 2)
    bb.putShort((channels * 2).toShort())
    bb.putShort(bitsPerSample.toShort())
    bb.put("data".toByteArray(StandardCharsets.US_ASCII))
    bb.putInt(dataBytes)

    for (i in 0 until n) {
      val sL = (buffer.left[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
      val sR = (buffer.right[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
      bb.putShort(sL)
      bb.putShort(sR)
    }
    return bb.array()
  }

  fun readWavBytes(bytes: ByteArray): StereoPcmBuffer? {
    if (bytes.size < 44) return null
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val riff = ByteArray(4).also { bb.get(it) }.toString(StandardCharsets.US_ASCII)
    bb.int
    val wave = ByteArray(4).also { bb.get(it) }.toString(StandardCharsets.US_ASCII)
    if (riff != "RIFF" || wave != "WAVE") return null

    var channels = 2
    var sampleRate = 44100
    var bitsPerSample = 16
    var dataOffset = -1
    var dataSize = 0

    while (bb.remaining() >= 8) {
      val idBytes = ByteArray(4).also { bb.get(it) }
      val chunkId = idBytes.toString(StandardCharsets.US_ASCII)
      val chunkSize = bb.int.coerceAtLeast(0)
      if (chunkId == "fmt " && chunkSize >= 16 && bb.remaining() >= chunkSize) {
        val pos = bb.position()
        bb.short
        channels = bb.short.toInt().coerceIn(1, 2)
        sampleRate = bb.int.coerceAtLeast(8000)
        bb.int
        bb.short
        bitsPerSample = bb.short.toInt()
        bb.position(pos + chunkSize)
      } else if (chunkId == "data") {
        dataOffset = bb.position()
        dataSize = min(chunkSize, bb.remaining())
        break
      } else {
        val skip = min(chunkSize, bb.remaining())
        bb.position(bb.position() + skip)
      }
    }
    if (dataOffset < 0 || bitsPerSample != 16) return null
    val frames = dataSize / (2 * channels)
    val l = FloatArray(frames)
    val r = FloatArray(frames)
    bb.position(dataOffset)
    for (i in 0 until frames) {
      val s0 = bb.short / 32768f
      val s1 = if (channels == 2) bb.short / 32768f else s0
      l[i] = s0
      r[i] = s1
    }
    return StereoPcmBuffer(l, r, sampleRate)
  }

  fun buildId3v23Tag(metadata: AudioId3Metadata, coverArtBytes: ByteArray? = null): ByteArray {
    val frames = ByteArrayOutputStream()

    fun writeTextFrame(frameId: String, text: String) {
      if (text.isBlank()) return
      val encoded = text.toByteArray(StandardCharsets.UTF_16LE)
      val payloadSize = 3 + encoded.size
      frames.write(frameId.toByteArray(StandardCharsets.US_ASCII))
      frames.write(byteArrayOf(((payloadSize shr 24) and 0xFF).toByte(), ((payloadSize shr 16) and 0xFF).toByte(), ((payloadSize shr 8) and 0xFF).toByte(), (payloadSize and 0xFF).toByte()))
      frames.write(byteArrayOf(0, 0))
      frames.write(0x01)
      frames.write(0xFF)
      frames.write(0xFE)
      frames.write(encoded)
    }

    writeTextFrame("TIT2", metadata.title)
    writeTextFrame("TPE1", metadata.artist)
    writeTextFrame("TALB", metadata.album)
    writeTextFrame("TYER", metadata.year)
    writeTextFrame("TCON", metadata.genre)

    if (metadata.comment.isNotBlank()) {
      val enc = metadata.comment.toByteArray(StandardCharsets.UTF_16LE)
      val descBytes = byteArrayOf(0x01, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0x00, 0x00, 0xFF.toByte(), 0xFE.toByte())
      val total = descBytes.size + enc.size
      frames.write("COMM".toByteArray(StandardCharsets.US_ASCII))
      frames.write(byteArrayOf(((total shr 24) and 0xFF).toByte(), ((total shr 16) and 0xFF).toByte(), ((total shr 8) and 0xFF).toByte(), (total and 0xFF).toByte()))
      frames.write(byteArrayOf(0, 0))
      frames.write(descBytes)
      frames.write(enc)
    }

    if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
      val mime = "image/jpeg".toByteArray(StandardCharsets.ISO_8859_1)
      val total = 1 + mime.size + 1 + 1 + 1 + coverArtBytes.size
      frames.write("APIC".toByteArray(StandardCharsets.US_ASCII))
      frames.write(byteArrayOf(((total shr 24) and 0xFF).toByte(), ((total shr 16) and 0xFF).toByte(), ((total shr 8) and 0xFF).toByte(), (total and 0xFF).toByte()))
      frames.write(byteArrayOf(0, 0))
      frames.write(0x00)
      frames.write(mime)
      frames.write(0x00)
      frames.write(0x03)
      frames.write(0x00)
      frames.write(coverArtBytes)
    }

    val body = frames.toByteArray()
    val size = body.size
    val syncSafe =
      byteArrayOf(
        ((size shr 21) and 0x7F).toByte(),
        ((size shr 14) and 0x7F).toByte(),
        ((size shr 7) and 0x7F).toByte(),
        (size and 0x7F).toByte(),
      )
    val out = ByteArrayOutputStream(10 + body.size)
    out.write("ID3".toByteArray(StandardCharsets.US_ASCII))
    out.write(byteArrayOf(0x03, 0x00, 0x00))
    out.write(syncSafe)
    out.write(body)
    return out.toByteArray()
  }

  fun writeLosslessFlacFile(
    buffer: StereoPcmBuffer,
    @Suppress("UNUSED_PARAMETER") metadata: AudioId3Metadata,
    outFile: File,
  ): Boolean =
    runCatching {
      val totalSamples = buffer.frameCount
      val sr = buffer.sampleRate.coerceIn(8000, 192000)
      val blockSize = 1152

      FileOutputStream(outFile).use { fos ->
        fos.write("fLaC".toByteArray(StandardCharsets.US_ASCII))

        fos.write(byteArrayOf(0x80.toByte(), 0x00, 0x00, 34))
        val streamInfo = ByteArray(34)
        streamInfo[0] = ((blockSize shr 8) and 0xFF).toByte()
        streamInfo[1] = (blockSize and 0xFF).toByte()
        streamInfo[2] = streamInfo[0]
        streamInfo[3] = streamInfo[1]
        val chMinus1 = 1
        val bpsMinus1 = 15
        val packed =
          ((sr.toLong() and 0xFFFFFL) shl 44) or
            ((chMinus1.toLong() and 0x7L) shl 41) or
            ((bpsMinus1.toLong() and 0x1FL) shl 36) or
            (totalSamples.toLong() and 0xFFFFFFFFFL)
        for (b in 0 until 8) {
          streamInfo[10 + b] = ((packed ushr ((7 - b) * 8)) and 0xFFL).toByte()
        }
        fos.write(streamInfo)

        var offset = 0
        var frameIdx = 0
        while (offset < totalSamples) {
          val curBlock = min(blockSize, totalSamples - offset)
          val frame = encodeFlacVerbatimFrame(buffer, offset, curBlock, frameIdx, sr)
          fos.write(frame)
          offset += curBlock
          frameIdx++
        }
      }
      outFile.exists() && outFile.length() > 42L
    }.getOrDefault(false)

  private fun encodeFlacVerbatimFrame(
    buffer: StereoPcmBuffer,
    offset: Int,
    blockSize: Int,
    frameNumber: Int,
    sampleRate: Int,
  ): ByteArray {
    val baos = ByteArrayOutputStream(16 + blockSize * 4)
    val bsCode = if (blockSize == 1152) 9 else 7
    val srCode =
      when (sampleRate) {
        44100 -> 9
        48000 -> 10
        22050 -> 6
        96000 -> 11
        else -> 13
      }
    baos.write(0xFF)
    baos.write(0xF8)
    baos.write(((bsCode and 0x0F) shl 4) or (srCode and 0x0F))
    baos.write((1 shl 4) or (4 shl 1))
    writeUtf8VarInt(baos, frameNumber.toLong())
    if (bsCode == 7) {
      val bsMinus1 = blockSize - 1
      baos.write((bsMinus1 shr 8) and 0xFF)
      baos.write(bsMinus1 and 0xFF)
    }
    if (srCode == 13) {
      baos.write((sampleRate shr 8) and 0xFF)
      baos.write(sampleRate and 0xFF)
    }
    val headerBytes = baos.toByteArray()
    val crc8 = computeFlacCrc8(headerBytes)
    baos.write(crc8)

    baos.write(0x02)
    for (i in 0 until blockSize) {
      val s = (buffer.left[offset + i].coerceIn(-1f, 1f) * 32767f).roundToInt()
      baos.write((s shr 8) and 0xFF)
      baos.write(s and 0xFF)
    }
    baos.write(0x02)
    for (i in 0 until blockSize) {
      val s = (buffer.right[offset + i].coerceIn(-1f, 1f) * 32767f).roundToInt()
      baos.write((s shr 8) and 0xFF)
      baos.write(s and 0xFF)
    }

    val frameData = baos.toByteArray()
    val crc16 = computeFlacCrc16(frameData)
    baos.write((crc16 shr 8) and 0xFF)
    baos.write(crc16 and 0xFF)
    return baos.toByteArray()
  }

  private fun writeUtf8VarInt(out: ByteArrayOutputStream, value: Long) {
    if (value < 0x80) {
      out.write(value.toInt())
    } else if (value < 0x800) {
      out.write(0xC0 or ((value shr 6).toInt() and 0x1F))
      out.write(0x80 or (value.toInt() and 0x3F))
    } else if (value < 0x10000) {
      out.write(0xE0 or ((value shr 12).toInt() and 0x0F))
      out.write(0x80 or ((value shr 6).toInt() and 0x3F))
      out.write(0x80 or (value.toInt() and 0x3F))
    } else {
      out.write(0xF0 or ((value shr 18).toInt() and 0x07))
      out.write(0x80 or ((value shr 12).toInt() and 0x3F))
      out.write(0x80 or ((value shr 6).toInt() and 0x3F))
      out.write(0x80 or (value.toInt() and 0x3F))
    }
  }

  private fun computeFlacCrc8(data: ByteArray): Int {
    var crc = 0
    for (b in data) {
      crc = crc xor (b.toInt() and 0xFF)
      for (bit in 0 until 8) {
        crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
      }
    }
    return crc
  }

  private fun computeFlacCrc16(data: ByteArray): Int {
    var crc = 0
    for (b in data) {
      crc = crc xor ((b.toInt() and 0xFF) shl 8)
      for (bit in 0 until 8) {
        crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x8005) and 0xFFFF else (crc shl 1) and 0xFFFF
      }
    }
    return crc
  }
}

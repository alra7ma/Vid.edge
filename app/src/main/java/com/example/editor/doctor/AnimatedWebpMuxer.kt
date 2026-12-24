package com.example.editor.doctor

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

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

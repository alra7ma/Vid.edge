package com.example.domain.analyzer

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.min

/**
 * Perceptual Difference Hash (dHash) implementation for robust duplicate video detection
 * even across social media re-compression (e.g., WhatsApp / Telegram) and resolution scaling.
 */
object PerceptualHashCalculator {

  const val DHASH_WIDTH = 9
  const val DHASH_HEIGHT = 8

  /**
   * Computes a 64-bit dHash from a 9x8 grayscale luminance array (72 pixels).
   * Compares each pixel with its right neighbor across 8 rows x 8 pairs = 64 bits.
   */
  fun computeDHashFromLuma(luma9x8: IntArray): Long {
    require(luma9x8.size == DHASH_WIDTH * DHASH_HEIGHT) {
      "Expected ${DHASH_WIDTH * DHASH_HEIGHT} luma values, got ${luma9x8.size}"
    }
    var hash = 0L
    var bitIndex = 0
    for (y in 0 until DHASH_HEIGHT) {
      val rowOffset = y * DHASH_WIDTH
      for (x in 0 until DHASH_HEIGHT) {
        if (luma9x8[rowOffset + x] < luma9x8[rowOffset + x + 1]) {
          hash = hash or (1L shl bitIndex)
        }
        bitIndex++
      }
    }
    return hash
  }

  fun computeDHash(bitmap: Bitmap): Long {
    val scaled = Bitmap.createScaledBitmap(bitmap, DHASH_WIDTH, DHASH_HEIGHT, true)
    val luma = IntArray(DHASH_WIDTH * DHASH_HEIGHT)
    for (y in 0 until DHASH_HEIGHT) {
      for (x in 0 until DHASH_WIDTH) {
        val pixel = scaled.getPixel(x, y)
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        luma[y * DHASH_WIDTH + x] = ((299 * r + 587 * g + 114 * b) / 1000)
      }
    }
    if (scaled !== bitmap) {
      scaled.recycle()
    }
    return computeDHashFromLuma(luma)
  }

  fun hammingDistance(hashA: Long, hashB: Long): Int = java.lang.Long.bitCount(hashA xor hashB)

  /**
   * Evaluates distributed multi-frame dHash similarity between two videos.
   * Uses the average minimum distance across corresponding frame slots so minor
   * compression artifacts or slight keyframe offsets still produce a low distance.
   */
  fun multiFrameDistance(hashesA: List<Long>, hashesB: List<Long>): Int {
    if (hashesA.isEmpty() || hashesB.isEmpty()) return 64
    val count = min(hashesA.size, hashesB.size)
    var totalDistance = 0
    for (i in 0 until count) {
      val target = hashesA[i]
      var bestForFrame = hammingDistance(target, hashesB[i])
      if (i > 0) bestForFrame = min(bestForFrame, hammingDistance(target, hashesB[i - 1]))
      if (i + 1 < hashesB.size) {
        bestForFrame = min(bestForFrame, hammingDistance(target, hashesB[i + 1]))
      }
      totalDistance += bestForFrame
    }
    return totalDistance / count
  }

  fun similarityPercent(hammingDistance: Int): Int {
    val clamped = hammingDistance.coerceIn(0, 64)
    return ((64 - clamped) * 100) / 64
  }

  fun encodeHashesCsv(hashes: List<Long>): String =
    hashes.joinToString(",") { java.lang.Long.toUnsignedString(it, 16) }

  fun decodeHashesCsv(csv: String): List<Long> {
    if (csv.isBlank()) return emptyList()
    return csv.split(",").mapNotNull { token ->
      val trimmed = token.trim()
      if (trimmed.isEmpty()) null
      else runCatching { java.lang.Long.parseUnsignedLong(trimmed, 16) }.getOrNull()
    }
  }
}

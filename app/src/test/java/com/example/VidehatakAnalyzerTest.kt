package com.example

import com.example.domain.analyzer.DuplicateDetector
import com.example.domain.analyzer.PerceptualHashCalculator
import com.example.domain.model.DuplicateMatchKind
import com.example.domain.model.MediaAsset
import com.example.domain.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakAnalyzerTest {

  @Test
  fun `dHash produces identical hash for identical luma gradients and small distance for minor compression noise`() {
    val base = IntArray(72) { idx -> (idx % 9) * 28 }
    val slightlyCompressed = IntArray(72) { idx ->
      val v = (idx % 9) * 28 + if (idx % 11 == 0) 3 else 0
      v.coerceIn(0, 255)
    }
    val hashA = PerceptualHashCalculator.computeDHashFromLuma(base)
    val hashB = PerceptualHashCalculator.computeDHashFromLuma(slightlyCompressed)

    val distance = PerceptualHashCalculator.hammingDistance(hashA, hashB)
    assertTrue("Expected small Hamming distance for slight noise, got $distance", distance <= 4)
    assertTrue(PerceptualHashCalculator.similarityPercent(distance) >= 93)
  }

  @Test
  fun `duplicate detector groups exact SHA256 and visual dHash recompressed copies`() {
    val sampleHashes = listOf(0x123456789ABCDEF0L, 0x0FEDCBA987654321L)
    val slightlyAlteredHashes = listOf(0x123456789ABCDEF1L, 0x0FEDCBA987654323L)

    val assets =
      listOf(
        MediaAsset(
          id = 1L,
          uriString = "content://a/1",
          displayName = "camera_4k.mp4",
          mimeType = "video/mp4",
          formatLabel = "MP4",
          sizeBytes = 120_000_000L,
          durationMs = 30_000L,
          width = 3840,
          height = 2160,
          frameRate = 60f,
          bitrateBps = 20_000_000L,
          folderName = "Camera",
          isFavorite = false,
          tags = emptyList(),
          sha256Hash = "hash_original",
          dHashes = sampleHashes,
          dateAddedMs = 1L,
        ),
        MediaAsset(
          id = 2L,
          uriString = "content://a/2",
          displayName = "whatsapp_recompressed.mp4",
          mimeType = "video/mp4",
          formatLabel = "MP4",
          sizeBytes = 14_000_000L,
          durationMs = 30_000L,
          width = 848,
          height = 480,
          frameRate = 30f,
          bitrateBps = 2_000_000L,
          folderName = "WhatsApp Video",
          isFavorite = false,
          tags = emptyList(),
          sha256Hash = "hash_whatsapp",
          dHashes = slightlyAlteredHashes,
          dateAddedMs = 2L,
        ),
        MediaAsset(
          id = 3L,
          uriString = "content://a/3",
          displayName = "exact_copy_1.mp4",
          mimeType = "video/mp4",
          formatLabel = "MP4",
          sizeBytes = 50_000_000L,
          durationMs = 15_000L,
          width = 1920,
          height = 1080,
          frameRate = 30f,
          bitrateBps = 8_000_000L,
          folderName = "Downloads",
          isFavorite = false,
          tags = emptyList(),
          sha256Hash = "identical_sha256",
          dHashes = listOf(0x7777777777777777L),
          dateAddedMs = 3L,
        ),
        MediaAsset(
          id = 4L,
          uriString = "content://a/4",
          displayName = "exact_copy_2.mp4",
          mimeType = "video/mp4",
          formatLabel = "MP4",
          sizeBytes = 50_000_000L,
          durationMs = 15_000L,
          width = 1920,
          height = 1080,
          frameRate = 30f,
          bitrateBps = 8_000_000L,
          folderName = "Movies",
          isFavorite = false,
          tags = emptyList(),
          sha256Hash = "identical_sha256",
          dHashes = listOf(0x7777777777777777L),
          dateAddedMs = 4L,
        ),
      )

    val groups = DuplicateDetector.findDuplicates(assets, dHashHammingThreshold = 10)
    assertEquals(2, groups.size)
    assertTrue(groups.any { it.matchKind == DuplicateMatchKind.EXACT_SHA256 })
    val visualGroup = groups.first { it.matchKind == DuplicateMatchKind.VISUAL_DHASH }
    assertEquals("camera_4k.mp4", visualGroup.items.first().displayName)
    assertEquals(14_000_000L, visualGroup.reclaimableBytes)
  }

  @Test
  fun `formatters wrap technical numbers in LTR isolates`() {
    val size = Formatters.formatBytes(1024L * 1024L * 5)
    assertTrue(size.startsWith("\u2066") && size.endsWith("\u2069"))
    assertTrue(size.contains("5.0 MB"))
    assertEquals("\u206601:05\u2069", Formatters.formatDuration(65_000L))
  }
}

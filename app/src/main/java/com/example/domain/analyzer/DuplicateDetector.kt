package com.example.domain.analyzer

import com.example.domain.model.DuplicateGroup
import com.example.domain.model.DuplicateMatchKind
import com.example.domain.model.MediaAsset
import kotlin.math.abs
import kotlin.math.max

/**
 * Groups duplicate and visually similar videos using exact SHA-256 digests first,
 * followed by distributed multi-frame Perceptual dHash clustering to catch WhatsApp
 * or social media re-compressed copies.
 */
object DuplicateDetector {

  fun findDuplicates(
    assets: List<MediaAsset>,
    dHashHammingThreshold: Int = 10,
  ): List<DuplicateGroup> {
    if (assets.size < 2) return emptyList()
    val groups = mutableListOf<DuplicateGroup>()
    val assignedIds = mutableSetOf<Long>()

    // 1. Exact SHA-256 matches
    val shaGroups =
      assets
        .filter { it.sha256Hash.isNotBlank() }
        .groupBy { it.sha256Hash }
        .values
        .filter { it.size >= 2 }

    for (cluster in shaGroups) {
      val sorted = cluster.sortedByDescending { it.sizeBytes }
      val reclaimable = sorted.drop(1).sumOf { it.sizeBytes }
      groups.add(
        DuplicateGroup(
          groupId = "sha_${sorted.first().sha256Hash.take(10)}",
          matchKind = DuplicateMatchKind.EXACT_SHA256,
          similarityPercent = 100,
          hammingDistance = 0,
          items = sorted,
          reclaimableBytes = reclaimable,
        )
      )
      sorted.forEach { assignedIds.add(it.id) }
    }

    // 2. Perceptual multi-frame dHash matches for re-compressed/resized duplicates
    val remaining = assets.filter { it.id !in assignedIds && it.dHashes.isNotEmpty() }
    val visited = mutableSetOf<Long>()

    for (i in remaining.indices) {
      val anchor = remaining[i]
      if (anchor.id in visited) continue

      val cluster = mutableListOf(anchor)
      var worstDistanceInCluster = 0

      for (j in (i + 1) until remaining.size) {
        val candidate = remaining[j]
        if (candidate.id in visited) continue
        if (!durationsCompatible(anchor.durationMs, candidate.durationMs)) continue

        val distance = PerceptualHashCalculator.multiFrameDistance(anchor.dHashes, candidate.dHashes)
        if (distance <= dHashHammingThreshold) {
          cluster.add(candidate)
          worstDistanceInCluster = max(worstDistanceInCluster, distance)
        }
      }

      if (cluster.size >= 2) {
        cluster.forEach { visited.add(it.id) }
        // Keep highest quality (pixel area, then size) as the primary master copy
        val sorted =
          cluster.sortedWith(
            compareByDescending<MediaAsset> { it.width.toLong() * it.height.toLong() }
              .thenByDescending { it.sizeBytes }
          )
        val reclaimable = sorted.drop(1).sumOf { it.sizeBytes }
        groups.add(
          DuplicateGroup(
            groupId = "dhash_${sorted.first().id}",
            matchKind = DuplicateMatchKind.VISUAL_DHASH,
            similarityPercent = PerceptualHashCalculator.similarityPercent(worstDistanceInCluster),
            hammingDistance = worstDistanceInCluster,
            items = sorted,
            reclaimableBytes = reclaimable,
          )
        )
      }
    }

    return groups.sortedByDescending { it.reclaimableBytes }
  }

  private fun durationsCompatible(durationA: Long, durationB: Long): Boolean {
    if (durationA <= 0L || durationB <= 0L) return true
    val diff = abs(durationA - durationB)
    val maxDur = max(durationA, durationB)
    return diff <= 4_000L || (diff.toDouble() / maxDur.toDouble()) <= 0.20
  }
}

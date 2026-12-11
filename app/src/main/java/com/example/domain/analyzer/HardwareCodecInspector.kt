package com.example.domain.analyzer

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.example.domain.model.HardwareCodecInfo
import java.util.Locale

/**
 * Inspects real device hardware/software video codecs via MediaCodecList
 * for H.264 (AVC), HEVC (H.265), AV1, and VP9 capabilities.
 */
object HardwareCodecInspector {

  private val trackedMimeTypes =
    mapOf(
      "video/avc" to "H.264 / AVC",
      "video/hevc" to "HEVC / H.265",
      "video/av01" to "AV1",
      "video/x-vnd.on2.vp9" to "VP9",
    )

  fun inspectDeviceCodecs(): List<HardwareCodecInfo> {
    val codecInfos =
      runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos }
        .getOrDefault(emptyArray())

    val results = mutableListOf<HardwareCodecInfo>()

    for (info in codecInfos) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info.isAlias) continue
      for (mime in info.supportedTypes) {
        val normalizedMime = mime.lowercase(Locale.ENGLISH)
        val familyLabel = trackedMimeTypes[normalizedMime] ?: continue
        val capabilities = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: continue
        val videoCaps = capabilities.videoCapabilities ?: continue

        val isHardware = determineHardwareAccelerated(info)
        val maxWidth = runCatching { videoCaps.supportedWidths.upper }.getOrDefault(0)
        val maxHeight = runCatching { videoCaps.supportedHeights.upper }.getOrDefault(0)
        val maxFps = runCatching { videoCaps.supportedFrameRates.upper }.getOrDefault(0)
        val maxBitrateMbps =
          runCatching { videoCaps.bitrateRange.upper / 1_000_000f }.getOrDefault(0f)

        val supports10BitHdr =
          capabilities.profileLevels?.any { profileLevel ->
            when (normalizedMime) {
              "video/hevc" ->
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                  profileLevel.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                  (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    profileLevel.profile ==
                      MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
              "video/av01" ->
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                  (profileLevel.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 ||
                    profileLevel.profile ==
                      MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10)
              "video/x-vnd.on2.vp9" ->
                profileLevel.profile == MediaCodecInfo.CodecProfileLevel.VP9Profile2 ||
                  profileLevel.profile == MediaCodecInfo.CodecProfileLevel.VP9Profile3 ||
                  profileLevel.profile == MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR
              else -> false
            }
          } ?: false

        results.add(
          HardwareCodecInfo(
            codecName = info.name,
            mimeType = normalizedMime,
            familyLabel = familyLabel,
            isEncoder = info.isEncoder,
            isHardwareAccelerated = isHardware,
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            maxFrameRate = maxFps,
            maxBitrateMbps = maxBitrateMbps,
            supports10BitHdr = supports10BitHdr,
          )
        )
      }
    }

    return results.sortedWith(
      compareByDescending<HardwareCodecInfo> { it.isHardwareAccelerated }
        .thenBy { it.isEncoder }
        .thenBy { it.familyLabel }
        .thenByDescending { it.maxWidth }
    )
  }

  private fun determineHardwareAccelerated(info: MediaCodecInfo): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      return info.isHardwareAccelerated
    }
    val lower = info.name.lowercase(Locale.ENGLISH)
    return !lower.startsWith("omx.google.") &&
      !lower.startsWith("c2.android.") &&
      !lower.contains("sw")
  }
}

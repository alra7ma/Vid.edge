package com.example

import com.example.editor.automation.MoovPlacementStatus
import com.example.editor.doctor.AnimatedWebpMuxer
import com.example.editor.doctor.CheckSeverity
import com.example.editor.doctor.GifAndWebpStickerEngine
import com.example.editor.doctor.MediaHealthReport
import com.example.editor.doctor.PlatformTarget
import com.example.editor.doctor.VideoDoctorComplianceAndDiffMath
import com.example.ui.navigation.VidehatakRoadmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase9Test {

  @Test
  fun platformComplianceDetectsPassAndFailCasesAccurately() {
    val goodShorts =
      MediaHealthReport(
        uriString = "content://media/1",
        displayName = "shorts_ready.mp4",
        containerFormat = "MP4",
        width = 1080,
        height = 1920,
        rotationDegrees = 0,
        fps = 30f,
        durationMs = 45_000L,
        sizeBytes = 18L * 1024L * 1024L,
        totalBitrateBps = 3_200_000L,
        videoCodecMime = "video/avc",
        audioCodecMime = "audio/mp4a-latm",
        audioSampleRateHz = 44100,
        audioChannelCount = 2,
        sha256Hex = "abc123",
        moovPlacement = MoovPlacementStatus.ALREADY_FAST_START,
      )
    val shortsReport = VideoDoctorComplianceAndDiffMath.evaluatePlatformCompliance(goodShorts, PlatformTarget.YOUTUBE_SHORTS)
    assertTrue("Valid 9:16 H.264 clip should be ready for Shorts", shortsReport.isReadyToUpload)
    assertEquals(100, shortsReport.scorePercent)

    val badWhatsapp =
      goodShorts.copy(
        width = 1920,
        height = 1080,
        durationMs = 130_000L,
        sizeBytes = 32L * 1024L * 1024L,
        videoCodecMime = "video/x-vnd.on2.vp9",
      )
    val waReport = VideoDoctorComplianceAndDiffMath.evaluatePlatformCompliance(badWhatsapp, PlatformTarget.WHATSAPP)
    assertFalse("Oversized 130s VP9 32MB clip should FAIL WhatsApp compliance", waReport.isReadyToUpload)
    assertTrue(waReport.checks.count { it.severity == CheckSeverity.FAIL } >= 3)
  }

  @Test
  fun psnrAndSsimMathHandlesIdenticalAndModifiedFrames() {
    val w = 16
    val h = 16
    val frameA = IntArray(w * h) { idx ->
      val r = (idx * 3) and 0xFF
      val g = (idx * 5) and 0xFF
      val b = (idx * 7) and 0xFF
      (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    val identical = VideoDoctorComplianceAndDiffMath.computeRgbArraysPsnrAndSsim(frameA, frameA.copyOf(), w, h)
    assertEquals(99.0, identical.psnrDb, 0.01)
    assertEquals(1.0, identical.ssimScore, 0.001)
    assertEquals(0.0, identical.changedPixelPercent, 0.001)

    val frameB = frameA.copyOf()
    for (i in 0 until frameB.size / 2) {
      frameB[i] = 0xFFFFFFFF.toInt() // half the frame heavily changed
    }
    val modified = VideoDoctorComplianceAndDiffMath.computeRgbArraysPsnrAndSsim(frameA, frameB, w, h)
    assertTrue("PSNR should drop sharply on modified frame", modified.psnrDb < 25.0)
    assertTrue("SSIM should be strictly < 0.9", modified.ssimScore < 0.9)
    assertTrue("Changed pixel % should be ~50%", modified.changedPixelPercent >= 45.0)
  }

  @Test
  fun mp4ContainerInspectorIdentifiesHealthyVsCorruptContainers() {
    fun box(type: String, payloadSize: Int): ByteArray {
      val total = 8 + payloadSize
      val arr = ByteArray(total)
      ByteBuffer.wrap(arr).order(ByteOrder.BIG_ENDIAN).putInt(total)
      System.arraycopy(type.toByteArray(StandardCharsets.US_ASCII), 0, arr, 4, 4)
      return arr
    }

    val healthyFile = File.createTempFile("healthy_", ".mp4")
    val brokenFile = File.createTempFile("broken_", ".mp4")
    try {
      ByteArrayOutputStream().use { bos ->
        bos.write(box("ftyp", 16))
        bos.write(box("moov", 32))
        bos.write(box("mdat", 128))
        healthyFile.writeBytes(bos.toByteArray())
      }
      val (isHealthy, notes) = VideoDoctorComplianceAndDiffMath.inspectMp4Structure(healthyFile)
      assertTrue("ftyp+moov+mdat MP4 should be healthy ($notes)", isHealthy)

      brokenFile.writeBytes(ByteArray(128) { 0x55 })
      val (isBrokenHealthy, brokenNotes) = VideoDoctorComplianceAndDiffMath.inspectMp4Structure(brokenFile)
      assertFalse(isBrokenHealthy)
      assertTrue(brokenNotes.isNotEmpty())
    } finally {
      healthyFile.delete()
      brokenFile.delete()
    }
  }

  @Test
  fun animatedWebpMuxerBuildsCompliantRiffVp8xAnimAnmfContainer() {
    fun buildSingleFrameWebp(hasAlphaChunk: Boolean): ByteArray {
      val chunks = ByteArrayOutputStream()
      if (hasAlphaChunk) {
        val alph = byteArrayOf(0x00, 0x01, 0x02, 0x03)
        chunks.write("ALPH".toByteArray(StandardCharsets.US_ASCII))
        chunks.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(alph.size).array())
        chunks.write(alph)
      }
      val vp8l = byteArrayOf(0x2F, 0x11, 0x22, 0x33, 0x44, 0x55)
      chunks.write("VP8L".toByteArray(StandardCharsets.US_ASCII))
      chunks.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vp8l.size).array())
      chunks.write(vp8l)

      val payload = chunks.toByteArray()
      val out = ByteArrayOutputStream()
      out.write("RIFF".toByteArray(StandardCharsets.US_ASCII))
      out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(4 + payload.size).array())
      out.write("WEBP".toByteArray(StandardCharsets.US_ASCII))
      out.write(payload)
      return out.toByteArray()
    }

    val frame1 = buildSingleFrameWebp(hasAlphaChunk = true)
    val frame2 = buildSingleFrameWebp(hasAlphaChunk = true)
    val muxed = AnimatedWebpMuxer.muxFrames(listOf(frame1, frame2), canvasWidth = 512, canvasHeight = 512, frameDurationMs = 80, loopCount = 0)
    assertNotNull(muxed)
    val bytes = muxed!!
    assertEquals("RIFF", String(bytes, 0, 4, StandardCharsets.US_ASCII))
    assertEquals("WEBP", String(bytes, 8, 4, StandardCharsets.US_ASCII))
    assertEquals("VP8X", String(bytes, 12, 4, StandardCharsets.US_ASCII))
    // VP8X flags at byte 20: bit 1 (0x02 Animation) + bit 4 (0x10 Alpha) = 0x12
    assertEquals(0x12, bytes[20].toInt() and 0xFF)
    val ascii = String(bytes, StandardCharsets.US_ASCII)
    assertTrue(ascii.contains("ANIM"))
    assertTrue(ascii.contains("ANMF"))
  }

  @Test
  fun quantizedDitheredGifEncoderProducesValidGif89aWithNetscapeLoop() {
    val w = 24
    val h = 16
    val f1 = IntArray(w * h) { i -> (0xFF shl 24) or ((i * 7 and 0xFF) shl 16) or ((i * 3 and 0xFF) shl 8) or 0x60 }
    val f2 = IntArray(w * h) { i -> (0xFF shl 24) or (0xE5 shl 16) or ((i * 5 and 0xFF) shl 8) or 0x5C }

    val bos = ByteArrayOutputStream()
    GifAndWebpStickerEngine.writeQuantizedLzwGif(
      argbFrames = listOf(f1, f2),
      width = w,
      height = h,
      delayCs = 8,
      maxColors = 64,
      dither = true,
      out = bos,
    )
    val gif = bos.toByteArray()
    assertTrue("GIF output should be non-trivial", gif.size > 800)
    assertEquals("GIF89a", String(gif, 0, 6, StandardCharsets.US_ASCII))
    assertTrue(String(gif, StandardCharsets.US_ASCII).contains("NETSCAPE2.0"))
    assertEquals(0x3B, gif.last().toInt() and 0xFF)
  }

  @Test
  fun roadmapMarksPhaseNineAsCompleted() {
    val phase9 = VidehatakRoadmap.phases.first { it.phaseNumber == 9 }
    assertTrue("Phase 9 should be marked completed in VidehatakRoadmap", phase9.isCompleted)
  }
}

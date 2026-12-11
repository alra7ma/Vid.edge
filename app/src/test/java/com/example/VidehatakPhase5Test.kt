package com.example

import com.example.editor.AspectRatioPreset
import com.example.editor.ChromaKeyConfig
import com.example.editor.ClipAttributes
import com.example.editor.ClipTransition
import com.example.editor.ColorGradingConfig
import com.example.editor.ColorLabEngine
import com.example.editor.EasingCurve
import com.example.editor.GlslShaderType
import com.example.editor.KeyframeEvaluator
import com.example.editor.PerspectiveWarpConfig
import com.example.editor.ShapeMaskConfig
import com.example.editor.ShapeMaskType
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TransformKeyframe
import com.example.editor.TransitionType
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase5Test {

  @Test
  fun keyframeEvaluator_interpolatesWithEasingAndBounds() {
    val keyframes =
      listOf(
        TransformKeyframe(
          id = "kf1",
          timeFraction = 0.0f,
          posX = -0.5f,
          posY = 0.0f,
          scale = 1.0f,
          rotationDeg = 0f,
          opacity = 0.2f,
          easing = EasingCurve.LINEAR,
        ),
        TransformKeyframe(
          id = "kf2",
          timeFraction = 1.0f,
          posX = 0.5f,
          posY = 0.4f,
          scale = 2.0f,
          rotationDeg = 90f,
          opacity = 1.0f,
          easing = EasingCurve.EASE_IN_OUT,
        ),
      )

    val start = KeyframeEvaluator.evaluate(keyframes, 0f)
    assertEquals(-0.5f, start.posX, 0.001f)
    assertEquals(1.0f, start.scale, 0.001f)
    assertEquals(0.2f, start.opacity, 0.001f)

    val mid = KeyframeEvaluator.evaluate(keyframes, 0.5f)
    assertEquals(0.0f, mid.posX, 0.001f)
    assertEquals(1.5f, mid.scale, 0.001f)
    assertEquals(45f, mid.rotationDeg, 0.01f)

    val end = KeyframeEvaluator.evaluate(keyframes, 1f)
    assertEquals(0.5f, end.posX, 0.001f)
    assertEquals(2.0f, end.scale, 0.001f)
    assertEquals(90f, end.rotationDeg, 0.001f)
  }

  @Test
  fun keyframeEvaluator_inverseHomographyMapsWarpedCornersBackToUnitSquare() {
    val warp =
      PerspectiveWarpConfig(
        enabled = true,
        topLeftX = 0.08f,
        topLeftY = -0.05f,
        topRightX = -0.06f,
        topRightY = -0.04f,
        bottomLeftX = -0.04f,
        bottomLeftY = 0.06f,
        bottomRightX = 0.05f,
        bottomRightY = 0.04f,
      )
    val invH = KeyframeEvaluator.computeInverseHomography3x3(warp)
    // Bottom-left warped destination corner -> should project back to (0, 0)
    val (u0, v0) = KeyframeEvaluator.projectUv(invH, warp.bottomLeftX, warp.bottomLeftY)
    assertEquals(0f, u0, 0.01f)
    assertEquals(0f, v0, 0.01f)

    // Top-right warped destination corner -> should project back to (1, 1)
    val (u2, v2) = KeyframeEvaluator.projectUv(invH, 1f + warp.topRightX, 1f + warp.topRightY)
    assertEquals(1f, u2, 0.01f)
    assertEquals(1f, v2, 0.01f)
  }

  @Test
  fun colorLabEngine_parsesValidCubeLutAndRejectsCorruptText() {
    val validCube =
      """
      TITLE "Warm Cinema Look"
      LUT_3D_SIZE 2
      0.0 0.0 0.0
      1.0 0.0 0.0
      0.0 1.0 0.0
      1.0 1.0 0.0
      0.0 0.0 1.0
      1.0 0.0 1.0
      0.0 1.0 1.0
      1.0 1.0 1.0
      """.trimIndent()

    val parsed = ColorLabEngine.parseCubeLut(validCube)
    assertNotNull(parsed)
    assertEquals("Warm Cinema Look", parsed!!.title)
    assertEquals(2, parsed.size)
    assertEquals(0xFF000000.toInt(), parsed.cubeRgbInts[0][0][0])
    assertEquals(0xFFFFFFFF.toInt(), parsed.cubeRgbInts[1][1][1])

    val invalid = "LUT_3D_SIZE 4\n0.1 0.2 0.3\n"
    assertNull(ColorLabEngine.parseCubeLut(invalid))
  }

  @Test
  fun colorLabEngine_builtInLutAndWhiteBalanceEyedropper() {
    val cube = ColorLabEngine.buildBuiltInCubeArray("teal_orange", size = 9)
    assertEquals(9, cube.size)
    assertEquals(9, cube[0].size)
    assertEquals(9, cube[0][0].size)

    // Cool blue cast pixel (R=100, G=140, B=220) -> R gain should exceed B gain to neutralize blue tint
    val coolPixel = (0xFF shl 24) or (100 shl 16) or (140 shl 8) or 220
    val balanced = ColorLabEngine.computeWhiteBalanceFromPixel(coolPixel)
    assertTrue(balanced.wbGainR > balanced.wbGainB)

    // Neutral gray -> gains close to 1.0
    val grayPixel = (0xFF shl 24) or (128 shl 16) or (128 shl 8) or 128
    val neutral = ColorLabEngine.computeWhiteBalanceFromPixel(grayPixel)
    assertTrue(abs(neutral.wbGainR - 1f) < 0.02f)
    assertTrue(abs(neutral.wbGainB - 1f) < 0.02f)
  }

  @Test
  fun colorLabEngine_reinhardMatchAndScopesAnalysis() {
    val darkCoolPixels = IntArray(64) { (0xFF shl 24) or (40 shl 16) or (70 shl 8) or 140 }
    val warmBrightPixels = IntArray(64) { (0xFF shl 24) or (230 shl 16) or (190 shl 8) or 110 }

    val matched = ColorLabEngine.computeReinhardColorMatch(darkCoolPixels, warmBrightPixels)
    assertTrue(matched.brightness > 0.1f)
    assertTrue(matched.temperature > 0.2f)

    // Mix of clipped white (half) and crushed black (half)
    val scopePixels =
      IntArray(100) { idx ->
        if (idx < 50) (0xFF shl 24) or (252 shl 16) or (252 shl 8) or 252
        else (0xFF shl 24) or (4 shl 16) or (4 shl 8) or 4
      }
    val scopes = ColorLabEngine.analyzeScopesFromPixels(scopePixels, 10, 10)
    assertEquals(50f, scopes.clippedHighlightPercent, 0.5f)
    assertEquals(50f, scopes.crushedShadowPercent, 0.5f)
    assertEquals(32, scopes.redBins.size)
    assertEquals(48 * 16, scopes.waveformGrid.size)
  }

  @Test
  fun timelineEngine_disablesFastTrimWhenPhase5ShadersOrGradingActive() {
    val baseClip =
      TimelineClip(
        id = "c1",
        sourceUri = "file:///tmp/a.mp4",
        displayName = "Clip",
        sourceDurationMs = 5000L,
        trimStartMs = 0L,
        trimEndMs = 5000L,
      )
    val cleanProject =
      TimelineProjectState(
        aspectRatio = AspectRatioPreset.FREE,
        losslessFastTrim = true,
        clips = listOf(baseClip),
      )
    assertTrue(TimelineEngine.canLosslessFastTrim(cleanProject))

    val shaderProject =
      cleanProject.copy(
        clips = listOf(baseClip.copy(attributes = ClipAttributes(shaderType = GlslShaderType.GLITCH)))
      )
    assertFalse(TimelineEngine.canLosslessFastTrim(shaderProject))
    assertTrue(TimelineEngine.estimateRender(shaderProject).modeLabelAr.contains("Shaders"))

    val gradedProject =
      cleanProject.copy(
        clips = listOf(baseClip.copy(attributes = ClipAttributes(colorGrading = ColorGradingConfig(contrast = 1.25f))))
      )
    assertFalse(TimelineEngine.canLosslessFastTrim(gradedProject))

    val chromaProject =
      cleanProject.copy(
        clips = listOf(baseClip.copy(attributes = ClipAttributes(chromaKey = ChromaKeyConfig(enabled = true))))
      )
    assertFalse(TimelineEngine.canLosslessFastTrim(chromaProject))

    val maskedProject =
      cleanProject.copy(
        clips = listOf(
          baseClip.copy(
            attributes =
              ClipAttributes(
                shapeMask = ShapeMaskConfig(type = ShapeMaskType.CIRCLE),
                transitionIn = ClipTransition(TransitionType.CROSS_DISSOLVE),
              )
          )
        )
      )
    assertFalse(TimelineEngine.canLosslessFastTrim(maskedProject))
  }
}

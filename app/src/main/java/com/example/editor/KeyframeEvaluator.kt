package com.example.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

data class EvaluatedTransform(
  val posX: Float = 0f,
  val posY: Float = 0f,
  val scale: Float = 1f,
  val rotationDeg: Float = 0f,
  val opacity: Float = 1f,
)

/**
 * Evaluates keyframe tracks with Linear, Ease-In-Out, Bounce, and Spring easing curves,
 * and computes 3x3 projective homography matrices for 4-corner Perspective / Keystone Warp.
 */
object KeyframeEvaluator {

  fun applyEasing(curve: EasingCurve, rawT: Float): Float {
    val t = rawT.coerceIn(0f, 1f)
    return when (curve) {
      EasingCurve.LINEAR -> t
      EasingCurve.EASE_IN_OUT -> t * t * (3f - 2f * t)
      EasingCurve.BOUNCE -> easeOutBounce(t)
      EasingCurve.SPRING -> {
        if (t == 0f || t == 1f) t
        else (1f - exp(-5.8f * t) * cos(11.5f * t)).coerceIn(-0.15f, 1.25f)
      }
    }
  }

  private fun easeOutBounce(x: Float): Float {
    val n1 = 7.5625f
    val d1 = 2.75f
    return when {
      x < 1f / d1 -> n1 * x * x
      x < 2f / d1 -> {
        val t = x - 1.5f / d1
        n1 * t * t + 0.75f
      }
      x < 2.5f / d1 -> {
        val t = x - 2.25f / d1
        n1 * t * t + 0.9375f
      }
      else -> {
        val t = x - 2.625f / d1
        n1 * t * t + 0.984375f
      }
    }
  }

  fun evaluate(keyframes: List<TransformKeyframe>, timeFraction: Float): EvaluatedTransform {
    if (keyframes.isEmpty()) return EvaluatedTransform()
    val sorted = keyframes.sortedBy { it.timeFraction }
    val f = timeFraction.coerceIn(0f, 1f)

    if (sorted.size == 1 || f <= sorted.first().timeFraction) {
      val k = sorted.first()
      return EvaluatedTransform(k.posX, k.posY, k.scale, k.rotationDeg, k.opacity)
    }
    if (f >= sorted.last().timeFraction) {
      val k = sorted.last()
      return EvaluatedTransform(k.posX, k.posY, k.scale, k.rotationDeg, k.opacity)
    }

    for (i in 0 until sorted.lastIndex) {
      val a = sorted[i]
      val b = sorted[i + 1]
      if (f in a.timeFraction..b.timeFraction) {
        val span = (b.timeFraction - a.timeFraction).coerceAtLeast(0.0001f)
        val linearT = ((f - a.timeFraction) / span).coerceIn(0f, 1f)
        val t = applyEasing(b.easing, linearT)
        return EvaluatedTransform(
          posX = a.posX + (b.posX - a.posX) * t,
          posY = a.posY + (b.posY - a.posY) * t,
          scale = (a.scale + (b.scale - a.scale) * t).coerceIn(0.1f, 4.0f),
          rotationDeg = a.rotationDeg + (b.rotationDeg - a.rotationDeg) * t,
          opacity = (a.opacity + (b.opacity - a.opacity) * t).coerceIn(0f, 1f),
        )
      }
    }
    return EvaluatedTransform()
  }

  /**
   * Computes a row-major 3x3 inverse homography H_inv mapping destination UV [0..1]^2
   * back to source UV [0..1]^2 so fragments can warp a quad with arbitrary 4-corner offsets.
   */
  fun computeInverseHomography3x3(warp: PerspectiveWarpConfig): FloatArray {
    if (warp.isIdentity) {
      return floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f,
      )
    }
    // Destination quad corners in normalized UV space (with slight margins allowed)
    val dx0 = 0f + warp.bottomLeftX
    val dy0 = 0f + warp.bottomLeftY
    val dx1 = 1f + warp.bottomRightX
    val dy1 = 0f + warp.bottomRightY
    val dx2 = 1f + warp.topRightX
    val dy2 = 1f + warp.topRightY
    val dx3 = 0f + warp.topLeftX
    val dy3 = 1f + warp.topLeftY

    // Source corners are canonical unit square (0,0), (1,0), (1,1), (0,1)
    return solveSquareToQuadInverse(
      dx0, dy0,
      dx1, dy1,
      dx2, dy2,
      dx3, dy3,
    )
  }

  private fun solveSquareToQuadInverse(
    x0: Float, y0: Float,
    x1: Float, y1: Float,
    x2: Float, y2: Float,
    x3: Float, y3: Float,
  ): FloatArray {
    // Forward H maps unit square (u,v) -> quad (x,y):
    val dx1 = x1 - x2
    val dx2 = x3 - x2
    val sx = x0 - x1 + x2 - x3
    val dy1 = y1 - y2
    val dy2 = y3 - y2
    val sy = y0 - y1 + y2 - y3

    val det = dx1 * dy2 - dx2 * dy1
    if (abs(det) < 1e-6f) {
      return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    }

    val g = (sx * dy2 - sy * dx2) / det
    val h = (dx1 * sy - dy1 * sx) / det

    val a = x1 - x0 + g * x1
    val b = x3 - x0 + h * x3
    val c = x0

    val d = y1 - y0 + g * y1
    val e = y3 - y0 + h * y3
    val f = y0

    // Invert forward 3x3 matrix [a b c; d e f; g h 1] using adjugate
    val m00 = e * 1f - f * h
    val m01 = c * h - b * 1f
    val m02 = b * f - c * e

    val m10 = f * g - d * 1f
    val m11 = a * 1f - c * g
    val m12 = c * d - a * f

    val m20 = d * h - e * g
    val m21 = b * g - a * h
    val m22 = a * e - b * d

    val fullDet = a * m00 + b * m10 + c * m20
    if (abs(fullDet) < 1e-6f) {
      return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    }
    val invDet = 1f / fullDet
    // GLSL mat3 is column-major, so transpose when uploading OR return column-major directly.
    // Let's return GLSL column-major float[9] (col0, col1, col2):
    return floatArrayOf(
      m00 * invDet, m10 * invDet, m20 * invDet,
      m01 * invDet, m11 * invDet, m21 * invDet,
      m02 * invDet, m12 * invDet, m22 * invDet,
    )
  }

  fun projectUv(colMajorInvH: FloatArray, u: Float, v: Float): Pair<Float, Float> {
    val nu = colMajorInvH[0] * u + colMajorInvH[3] * v + colMajorInvH[6]
    val nv = colMajorInvH[1] * u + colMajorInvH[4] * v + colMajorInvH[7]
    val nw = colMajorInvH[2] * u + colMajorInvH[5] * v + colMajorInvH[8]
    if (abs(nw) < 1e-5f) return u to v
    return (nu / nw) to (nv / nw)
  }
}

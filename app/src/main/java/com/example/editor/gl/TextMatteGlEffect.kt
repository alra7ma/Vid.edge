package com.example.editor.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.R
import com.example.editor.EditorFontChoice
import com.example.editor.TextLayerConfig

/**
 * Dual-texture OpenGL ES 2.0 GlEffect implementing "Video-Inside-Text Matte":
 * Rasterizes bundled Arabic typography (Cairo / IBM Plex / JetBrains Mono) into a luminance mask texture
 * and samples live video frames strictly inside the glyph silhouettes over a chosen matte backdrop.
 */
@OptIn(UnstableApi::class)
class TextMatteGlEffect(
  private val matteConfig: TextLayerConfig,
) : GlEffect {

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
    return !matteConfig.useVideoMatte || matteConfig.text.isBlank()
  }

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
    return TextMatteGlShaderProgram(context, useHdr, matteConfig)
  }
}

@OptIn(UnstableApi::class)
private class TextMatteGlShaderProgram(
  private val context: Context,
  useHdr: Boolean,
  private val matteConfig: TextLayerConfig,
) : BaseGlShaderProgram(useHdr, 1) {

  private var glProgram: GlProgram? = null
  private var maskTexId: Int = -1
  private var outWidth = 1280
  private var outHeight = 720

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    outWidth = inputWidth.coerceAtLeast(64)
    outHeight = inputHeight.coerceAtLeast(64)
    if (glProgram == null) {
      try {
        glProgram =
          GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
            setBufferAttribute(
              "aFramePosition",
              GlUtil.getNormalizedCoordinateBounds(),
              GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
          }
      } catch (e: Exception) {
        throw VideoFrameProcessingException(e)
      }
    }
    rebuildMaskTexture(outWidth, outHeight)
    return Size(outWidth, outHeight)
  }

  private fun rebuildMaskTexture(w: Int, h: Int) {
    val texIds = IntArray(1)
    if (maskTexId != -1) {
      texIds[0] = maskTexId
      GLES20.glDeleteTextures(1, texIds, 0)
      maskTexId = -1
    }

    val maskBmp = Bitmap.createBitmap(w.coerceIn(256, 1920), h.coerceIn(256, 1080), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(maskBmp)
    canvas.drawColor(Color.BLACK)

    val fontRes =
      when (matteConfig.font) {
        EditorFontChoice.CAIRO -> R.font.cairo
        EditorFontChoice.IBM_PLEX -> R.font.ibm_plex_sans_arabic
        EditorFontChoice.JETBRAINS_MONO -> R.font.jetbrains_mono
      }
    val typeface =
      runCatching { ResourcesCompat.getFont(context, fontRes) }.getOrNull() ?: Typeface.DEFAULT_BOLD

    val scaleFactor = (maskBmp.height / 720f).coerceAtLeast(0.6f)
    val textPaint =
      TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = (matteConfig.fontSizeSp.coerceIn(28f, 120f) * 2.1f) * scaleFactor
        this.typeface = Typeface.create(typeface, Typeface.BOLD)
        isFakeBoldText = true
      }

    val boxWidth = (maskBmp.width * 0.88f).toInt().coerceAtLeast(120)
    val layout =
      StaticLayout.Builder
        .obtain(matteConfig.text, 0, matteConfig.text.length, textPaint, boxWidth)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setIncludePad(false)
        .build()

    canvas.save()
    val xOffset = (maskBmp.width - boxWidth) * 0.5f
    val yOffset = (maskBmp.height * matteConfig.posY.coerceIn(0.15f, 0.85f)) - (layout.height * 0.5f)
    canvas.translate(xOffset, yOffset)
    layout.draw(canvas)
    canvas.restore()

    GLES20.glGenTextures(1, texIds, 0)
    maskTexId = texIds[0]
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTexId)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, maskBmp, 0)
    maskBmp.recycle()
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val prog = glProgram ?: return
    val timeMs = presentationTimeUs.coerceAtLeast(0L) / 1000L
    val active = timeMs in matteConfig.startMs..matteConfig.endMs
    val bgInt = matteConfig.matteBackdropArgb.toInt()
    val bgR = Color.red(bgInt) / 255f
    val bgG = Color.green(bgInt) / 255f
    val bgB = Color.blue(bgInt) / 255f

    try {
      prog.use()
      prog.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      prog.setSamplerTexIdUniform("uMaskSampler", maskTexId, 1)
      prog.setIntUniform("uMatteActive", if (active) 1 else 0)
      prog.setFloatsUniformIfPresent("uBackdropColor", floatArrayOf(bgR, bgG, bgB))
      prog.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: Exception) {
      throw VideoFrameProcessingException(e)
    }
  }

  override fun release() {
    super.release()
    if (maskTexId != -1) {
      GLES20.glDeleteTextures(1, intArrayOf(maskTexId), 0)
      maskTexId = -1
    }
    runCatching { glProgram?.delete() }
    glProgram = null
  }

  companion object {
    private const val VERTEX_SHADER = """
      attribute vec4 aFramePosition;
      varying vec2 vTexSamplingCoord;
      void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
      }
    """

    private const val FRAGMENT_SHADER = """
      precision mediump float;
      uniform sampler2D uTexSampler;
      uniform sampler2D uMaskSampler;
      uniform int uMatteActive;
      uniform vec3 uBackdropColor;
      varying vec2 vTexSamplingCoord;

      void main() {
        vec4 vid = texture2D(uTexSampler, vTexSamplingCoord);
        if (uMatteActive == 0) {
          gl_FragColor = vid;
          return;
        }
        // Flip Y for Bitmap mask texture upload (Bitmap top-left vs GL bottom-left)
        vec2 maskUv = vec2(vTexSamplingCoord.x, 1.0 - vTexSamplingCoord.y);
        float glyphMask = texture2D(uMaskSampler, maskUv).r;
        vec3 outRgb = mix(uBackdropColor, vid.rgb, smoothstep(0.08, 0.72, glyphMask));
        gl_FragColor = vec4(outRgb, vid.a);
      }
    """
  }
}

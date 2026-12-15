package com.example.editor.gl

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.SingleColorLut
import com.example.editor.AnimatedGeometryMath
import com.example.editor.AspectRatioPreset
import com.example.editor.ColorGradingConfig
import com.example.editor.ColorLabEngine
import com.example.editor.KeyframeEvaluator
import com.example.editor.ObjectAttachMode
import com.example.editor.ProceduralBgType
import com.example.editor.ShapeMaskType
import com.example.editor.TimelineClip
import com.example.editor.TimelineProjectState
import com.example.editor.TransitionType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
class VidehatakMasterGlEffect(
  private val clip: TimelineClip,
  private val project: TimelineProjectState,
  private val splitCompareX: Float = -1f,
) : GlEffect {

  override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
    val a = clip.attributes
    val gradingDefault =
      a.colorGrading.brightness == 0f &&
        a.colorGrading.contrast == 1f &&
        a.colorGrading.saturation == 1f &&
        a.colorGrading.temperature == 0f &&
        a.colorGrading.tint == 0f &&
        a.colorGrading.vignette == 0f &&
        a.colorGrading.clarity == 0f &&
        a.colorGrading.wbGainR == 1f &&
        a.colorGrading.wbGainG == 1f &&
        a.colorGrading.wbGainB == 1f &&
        a.colorGrading.shadowsTint.isNeutral &&
        a.colorGrading.midtonesTint.isNeutral &&
        a.colorGrading.highlightsTint.isNeutral &&
        !a.colorGrading.colorSplash.enabled &&
        !a.colorGrading.duotone.enabled
    val hasPhase6ShaderFx =
      a.autoReframe.enabled ||
        (a.autoFaceBlurEnabled && a.trackedFaces.any { !it.excludedFromBlur }) ||
        a.trackedObjects.any { it.attachMode == ObjectAttachMode.BLUR } ||
        a.manualBlurRegions.isNotEmpty()
    return gradingDefault &&
      a.shaderType.shaderId == 0 &&
      a.proceduralBg == ProceduralBgType.NONE &&
      !a.chromaKey.enabled &&
      a.perspectiveWarp.isIdentity &&
      a.shapeMask.type == ShapeMaskType.NONE &&
      a.transitionIn.type == TransitionType.NONE &&
      a.transformKeyframes.isEmpty() &&
      !hasPhase6ShaderFx &&
      !project.broadcastZebraWarning &&
      splitCompareX < 0f
  }

  override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
    return MasterGlShaderProgram(useHdr, clip, project, splitCompareX)
  }
}

@OptIn(UnstableApi::class)
private class MasterGlShaderProgram(
  useHdr: Boolean,
  private val clip: TimelineClip,
  private val project: TimelineProjectState,
  private val splitCompareX: Float,
) : BaseGlShaderProgram(useHdr, 1) {

  private var glProgram: GlProgram? = null
  private var outWidth = 1280
  private var outHeight = 720
  private val invHomography = KeyframeEvaluator.computeInverseHomography3x3(clip.attributes.perspectiveWarp)

  override fun configure(inputWidth: Int, inputHeight: Int): Size {
    outWidth = inputWidth.coerceAtLeast(64)
    outHeight = inputHeight.coerceAtLeast(64)
    if (glProgram == null) {
      try {
        glProgram =
          GlProgram(GlslShaderCatalog.VERTEX_SHADER, GlslShaderCatalog.FRAGMENT_SHADER).apply {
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
    return Size(outWidth, outHeight)
  }

  override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
    val prog = glProgram ?: return
    val a = clip.attributes
    val cg = a.colorGrading
    val timeSec = (presentationTimeUs.coerceAtLeast(0L) / 1_000_000f)
    val spanSec = (clip.sourceSpanMs.coerceAtLeast(300L) / 1000f)
    val frac = (timeSec / spanSec).coerceIn(0f, 1f)

    val evalTransform =
      if (a.transformKeyframes.isNotEmpty()) KeyframeEvaluator.evaluate(a.transformKeyframes, frac)
      else null

    val transDurSec = (a.transitionIn.durationMs.coerceAtLeast(150L) / 1000f)
    val transProgress =
      if (a.transitionIn.type != TransitionType.NONE && timeSec < transDurSec) {
        (timeSec / transDurSec).coerceIn(0f, 1f)
      } else {
        1f
      }

    try {
      prog.use()
      prog.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
      prog.setFloatUniform("uTimeSec", timeSec)
      prog.setFloatUniform("uClipDurationSec", spanSec)
      prog.setFloatsUniformIfPresent("uResolution", floatArrayOf(outWidth.toFloat(), outHeight.toFloat()))
      prog.setFloatUniform("uOpacity", evalTransform?.opacity ?: 1f)
      prog.setFloatUniform("uSplitCompareX", splitCompareX)

      prog.setIntUniform("uUseWarp", if (a.perspectiveWarp.isIdentity) 0 else 1)
      prog.setFloatsUniformIfPresent("uInvHomography", invHomography)

      prog.setIntUniform("uProceduralBgMode", a.proceduralBg.shaderId)
      prog.setIntUniform("uShaderMode", a.shaderType.shaderId)
      prog.setFloatUniform("uShaderIntensity", a.shaderIntensity.coerceIn(0f, 1f))

      val hasGrading =
        cg.brightness != 0f ||
          cg.contrast != 1f ||
          cg.saturation != 1f ||
          cg.temperature != 0f ||
          cg.tint != 0f ||
          cg.vignette != 0f ||
          cg.clarity != 0f ||
          cg.wbGainR != 1f ||
          cg.wbGainG != 1f ||
          cg.wbGainB != 1f ||
          !cg.shadowsTint.isNeutral ||
          !cg.midtonesTint.isNeutral ||
          !cg.highlightsTint.isNeutral ||
          cg.colorSplash.enabled ||
          cg.duotone.enabled

      prog.setIntUniform("uHasColorGrading", if (hasGrading) 1 else 0)
      prog.setFloatsUniformIfPresent("uWbGain", floatArrayOf(cg.wbGainR, cg.wbGainG, cg.wbGainB))
      prog.setFloatUniform("uBrightness", cg.brightness)
      prog.setFloatUniform("uContrast", cg.contrast)
      prog.setFloatUniform("uSaturation", cg.saturation)
      prog.setFloatUniform("uTemperature", cg.temperature)
      prog.setFloatUniform("uTint", cg.tint)
      prog.setFloatUniform("uVignette", cg.vignette)
      prog.setFloatUniform("uClarity", cg.clarity)
      prog.setFloatsUniformIfPresent(
        "uShadowsTint",
        floatArrayOf(cg.shadowsTint.redOffset, cg.shadowsTint.greenOffset, cg.shadowsTint.blueOffset),
      )
      prog.setFloatsUniformIfPresent(
        "uMidtonesTint",
        floatArrayOf(cg.midtonesTint.redOffset, cg.midtonesTint.greenOffset, cg.midtonesTint.blueOffset),
      )
      prog.setFloatsUniformIfPresent(
        "uHighlightsTint",
        floatArrayOf(cg.highlightsTint.redOffset, cg.highlightsTint.greenOffset, cg.highlightsTint.blueOffset),
      )

      prog.setIntUniform("uUseColorSplash", if (cg.colorSplash.enabled) 1 else 0)
      prog.setFloatUniform("uSplashHueNorm", (cg.colorSplash.targetHueDeg / 360f).coerceIn(0f, 1f))
      prog.setFloatUniform("uSplashRangeNorm", (cg.colorSplash.hueRangeDeg / 360f).coerceIn(0.02f, 0.45f))

      prog.setIntUniform("uUseDuotone", if (cg.duotone.enabled) 1 else 0)
      prog.setFloatsUniformIfPresent(
        "uDuotoneShadow",
        floatArrayOf(cg.duotone.shadowR, cg.duotone.shadowG, cg.duotone.shadowB),
      )
      prog.setFloatsUniformIfPresent(
        "uDuotoneHighlight",
        floatArrayOf(cg.duotone.highlightR, cg.duotone.highlightG, cg.duotone.highlightB),
      )

      prog.setIntUniform("uUseChromaKey", if (a.chromaKey.enabled) 1 else 0)
      prog.setFloatsUniformIfPresent(
        "uChromaKeyColor",
        floatArrayOf(a.chromaKey.keyR, a.chromaKey.keyG, a.chromaKey.keyB),
      )
      prog.setFloatUniform("uChromaSimilarity", a.chromaKey.similarity)
      prog.setFloatUniform("uChromaFeather", a.chromaKey.edgeFeather)
      prog.setFloatUniform("uChromaSpill", a.chromaKey.spillSuppression)

      prog.setIntUniform("uMaskMode", a.shapeMask.type.shaderId)
      prog.setFloatsUniformIfPresent("uMaskCenter", floatArrayOf(a.shapeMask.centerX, a.shapeMask.centerY))
      prog.setFloatUniform("uMaskRadius", a.shapeMask.radius)
      prog.setFloatUniform("uMaskFeather", a.shapeMask.feather)
      prog.setIntUniform("uMaskInvert", if (a.shapeMask.invert) 1 else 0)

      prog.setIntUniform("uTransitionMode", a.transitionIn.type.shaderId)
      prog.setFloatUniform("uTransitionProgress", transProgress)

      prog.setIntUniform("uShowZebra", if (project.broadcastZebraWarning) 1 else 0)

      // Phase 6: Smart Face-Centered Auto Reframe (9:16 crop pan across 16:9 frame)
      val clipLocalMs = (presentationTimeUs.coerceAtLeast(0L) / 1000L)
      val timelineMs = clip.timelineStartMs + clipLocalMs
      val useReframe = a.autoReframe.enabled && project.aspectRatio == AspectRatioPreset.RATIO_9_16
      prog.setIntUniform("uUseReframe", if (useReframe) 1 else 0)
      if (useReframe) {
        val centerX = AnimatedGeometryMath.interpolateReframeCenterX(a.autoReframe, clipLocalMs)
        val srcAspect = (clip.sourceWidth.coerceAtLeast(1).toFloat() / clip.sourceHeight.coerceAtLeast(1).toFloat())
        val targetAspect = 9f / 16f
        val spanX = (targetAspect / srcAspect.coerceAtLeast(targetAspect)).coerceIn(0.28f, 0.92f)
        prog.setFloatUniform("uReframeCenterX", centerX)
        prog.setFloatUniform("uReframeSpanX", spanX)
      } else {
        prog.setFloatUniform("uReframeCenterX", 0.5f)
        prog.setFloatUniform("uReframeSpanX", 1.0f)
      }

      // Phase 6: Privacy Blur Boxes (GL Y-axis is bottom-up -> 1.0 - screenCenterY)
      val activeBoxes = AnimatedGeometryMath.collectActiveBlurBoxes(clip, clipLocalMs, timelineMs)
      val count = activeBoxes.size.coerceAtMost(4)
      prog.setIntUniform("uBlurCount", count)
      prog.setFloatUniform("uBlurIntensity", a.faceBlurIntensity.coerceIn(0.15f, 1.0f))
      val flatBoxes = FloatArray(16)
      for (i in 0 until count) {
        val box = activeBoxes[i]
        flatBoxes[i * 4 + 0] = box.centerX.coerceIn(0f, 1f)
        flatBoxes[i * 4 + 1] = (1f - box.centerY).coerceIn(0f, 1f)
        flatBoxes[i * 4 + 2] = (box.widthNorm * 0.5f).coerceIn(0.02f, 0.45f)
        flatBoxes[i * 4 + 3] = (box.heightNorm * 0.5f).coerceIn(0.02f, 0.45f)
      }
      prog.setFloatsUniformIfPresent("uBlurBoxes", flatBoxes)

      prog.bindAttributesAndUniforms()
      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
      GlUtil.checkGlError()
    } catch (e: Exception) {
      throw VideoFrameProcessingException(e)
    }
  }

  override fun release() {
    super.release()
    runCatching { glProgram?.delete() }
    glProgram = null
  }
}

@OptIn(UnstableApi::class)
object LutEffectFactory {
  fun createSingleColorLut(colorGrading: ColorGradingConfig): SingleColorLut? {
    val customRaw = colorGrading.customCubeLutText
    if (!customRaw.isNullOrBlank()) {
      val parsed = ColorLabEngine.parseCubeLut(customRaw)
      if (parsed != null) {
        return SingleColorLut.createFromCube(parsed.cubeRgbInts)
      }
    }
    val presetId = colorGrading.activeLutId
    if (!presetId.isNullOrBlank()) {
      return SingleColorLut.createFromCube(ColorLabEngine.buildBuiltInCubeArray(presetId))
    }
    return null
  }
}

/**
 * Generates minimal silent black H.264 MP4 carrier clips in cacheDir using EGL14 exact PTS timestamps
 * for procedural GLSL backgrounds and Old Cinema 3-2-1 Countdown clips so Media3 ExoPlayer and
 * Transformer play and export the exact requested duration smoothly at full output resolution.
 */
object ProceduralCarrierGenerator {
  suspend fun ensureCarrierMp4(context: Context, durationMs: Long): String? =
    withContext(Dispatchers.IO) {
      val secBucket = ((durationMs.coerceIn(1000L, 15_000L)) / 1000L).toInt()
      val dir = File(context.cacheDir, "procedural_carriers").apply { mkdirs() }
      val file = File(dir, "carrier_${secBucket}s.mp4")
      if (file.exists() && file.length() > 1024L) {
        return@withContext Uri.fromFile(file).toString()
      }

      val w = 320
      val h = 180
      val fps = 15
      val totalFrames = (secBucket * fps).coerceAtLeast(15)
      val frameDurationNs = 1_000_000_000L / fps
      var encoder: MediaCodec? = null
      var muxer: MediaMuxer? = null
      var eglDisplay: android.opengl.EGLDisplay = android.opengl.EGL14.EGL_NO_DISPLAY
      var eglContext: android.opengl.EGLContext = android.opengl.EGL14.EGL_NO_CONTEXT
      var eglSurface: android.opengl.EGLSurface = android.opengl.EGL14.EGL_NO_SURFACE

      try {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
          setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
          setInteger(MediaFormat.KEY_BIT_RATE, 250_000)
          setInteger(MediaFormat.KEY_FRAME_RATE, fps)
          setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()

        eglDisplay = android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == android.opengl.EGL14.EGL_NO_DISPLAY) {
          throw IllegalStateException("EGL display unavailable")
        }
        val vers = IntArray(2)
        if (!android.opengl.EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1)) {
          throw IllegalStateException("EGL initialization failed")
        }
        val configAttrib =
          intArrayOf(
            android.opengl.EGL14.EGL_RED_SIZE, 8,
            android.opengl.EGL14.EGL_GREEN_SIZE, 8,
            android.opengl.EGL14.EGL_BLUE_SIZE, 8,
            android.opengl.EGL14.EGL_RENDERABLE_TYPE, android.opengl.EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            android.opengl.EGL14.EGL_NONE,
          )
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val numCfg = IntArray(1)
        val chooseOk = android.opengl.EGL14.eglChooseConfig(eglDisplay, configAttrib, 0, configs, 0, 1, numCfg, 0)
        val chosenConfig = configs[0]
        if (!chooseOk || numCfg[0] <= 0 || chosenConfig == null) {
          throw IllegalStateException("No compatible EGL config")
        }
        eglContext =
          android.opengl.EGL14.eglCreateContext(
            eglDisplay,
            chosenConfig,
            android.opengl.EGL14.EGL_NO_CONTEXT,
            intArrayOf(android.opengl.EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, android.opengl.EGL14.EGL_NONE),
            0,
          )
        if (eglContext == android.opengl.EGL14.EGL_NO_CONTEXT) {
          throw IllegalStateException("EGL context creation failed")
        }
        eglSurface =
          android.opengl.EGL14.eglCreateWindowSurface(
            eglDisplay,
            chosenConfig,
            inputSurface,
            intArrayOf(android.opengl.EGL14.EGL_NONE),
            0,
          )
        if (eglSurface == android.opengl.EGL14.EGL_NO_SURFACE) {
          throw IllegalStateException("EGL surface creation failed")
        }
        if (!android.opengl.EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
          throw IllegalStateException("eglMakeCurrent failed")
        }

        muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()

        fun drain(eos: Boolean) {
          if (eos) encoder.signalEndOfInputStream()
          var eosWait = 0
          while (true) {
            val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
            when {
              outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos || ++eosWait >= 120) break
              outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                if (!muxerStarted) {
                  trackIndex = muxer.addTrack(encoder.outputFormat)
                  muxer.start()
                  muxerStarted = true
                }
              }
              outIdx >= 0 -> {
                eosWait = 0
                val outBuf = encoder.getOutputBuffer(outIdx)
                if (outBuf != null && info.size > 0 && muxerStarted) {
                  if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    muxer.writeSampleData(trackIndex, outBuf, info)
                  }
                }
                encoder.releaseOutputBuffer(outIdx, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
              }
              else -> if (!eos || ++eosWait >= 120) break
            }
          }
        }

        for (i in 0 until totalFrames) {
          GLES20.glViewport(0, 0, w, h)
          GLES20.glClearColor(0f, 0f, 0f, 1f)
          GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
          android.opengl.EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, i * frameDurationNs)
          android.opengl.EGL14.eglSwapBuffers(eglDisplay, eglSurface)
          drain(false)
        }
        drain(true)
        if (file.exists() && file.length() > 0L) Uri.fromFile(file).toString() else null
      } catch (_: Exception) {
        file.delete()
        null
      } finally {
        runCatching {
          if (eglDisplay != android.opengl.EGL14.EGL_NO_DISPLAY) {
            android.opengl.EGL14.eglMakeCurrent(
              eglDisplay,
              android.opengl.EGL14.EGL_NO_SURFACE,
              android.opengl.EGL14.EGL_NO_SURFACE,
              android.opengl.EGL14.EGL_NO_CONTEXT,
            )
            if (eglSurface != android.opengl.EGL14.EGL_NO_SURFACE) {
              android.opengl.EGL14.eglDestroySurface(eglDisplay, eglSurface)
            }
            if (eglContext != android.opengl.EGL14.EGL_NO_CONTEXT) {
              android.opengl.EGL14.eglDestroyContext(eglDisplay, eglContext)
            }
            android.opengl.EGL14.eglTerminate(eglDisplay)
          }
        }
        runCatching {
          encoder?.stop()
          encoder?.release()
        }
        runCatching {
          muxer?.stop()
          muxer?.release()
        }
      }
    }
}

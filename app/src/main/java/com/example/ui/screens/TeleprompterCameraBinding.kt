package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.capture.CameraAnalysisMathEngine
import com.example.capture.CameraTelemetrySnapshot
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetector
import java.util.concurrent.ExecutorService

/**
 * Binds CameraX preview, video capture, luma/zebra/peaking analysis, and optional face trigger
 * for [TeleprompterCameraTab].
 */
@SuppressLint("UnsafeOptInUsageError")
internal fun bindTeleprompterCamera(
  context: Context,
  lifecycleOwner: LifecycleOwner,
  previewView: PreviewView,
  useFrontCamera: Boolean,
  analysisExecutor: ExecutorService,
  faceDetector: FaceDetector,
  showZebra: () -> Boolean,
  showFocusPeaking: () -> Boolean,
  motionTriggerEnabled: () -> Boolean,
  faceTriggerEnabled: () -> Boolean,
  isRecording: () -> Boolean,
  onCameraProviderReady: (ProcessCameraProvider) -> Unit,
  onVideoCaptureReady: (VideoCapture<Recorder>) -> Unit,
  onCameraBound: (Camera, Int, Int) -> Unit,
  onTelemetry: (CameraTelemetrySnapshot) -> Unit,
  onAutoStartRecording: () -> Unit,
) {
  val future = ProcessCameraProvider.getInstance(context)
  future.addListener({
    val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
    onCameraProviderReady(provider)
    val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
    val rec = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build()
    val vc = VideoCapture.withOutput(rec)
    onVideoCaptureReady(vc)

    var prevLuma: ByteArray? = null
    var lastAnalysisMs = 0L
    val analysis =
      ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
        .also { ia ->
          ia.setAnalyzer(analysisExecutor) { proxy ->
            val now = System.currentTimeMillis()
            if (now - lastAnalysisMs < 260L) {
              proxy.close()
              return@setAnalyzer
            }
            lastAnalysisMs = now
            val yPlane = proxy.planes.firstOrNull()
            if (yPlane != null) {
              val buf = yPlane.buffer
              val bytes = ByteArray(buf.remaining())
              buf.get(bytes)
              val res =
                CameraAnalysisMathEngine.analyzeLumaPlane(
                  yPlane = bytes,
                  width = proxy.width,
                  height = proxy.height,
                  rowStride = yPlane.rowStride,
                  previousDownsampled = prevLuma,
                  enableZebra = showZebra(),
                  enableFocusPeaking = showFocusPeaking(),
                )
              prevLuma = res.downsampled64x48
              onTelemetry(res.snapshot)

              if (motionTriggerEnabled() && !isRecording() && res.snapshot.motionDeltaPercent >= 4.5f) {
                ContextCompat.getMainExecutor(context).execute {
                  if (!isRecording()) onAutoStartRecording()
                }
              }
            }
            val mediaImg = proxy.image
            if (faceTriggerEnabled() && !isRecording() && mediaImg != null) {
              val inp = InputImage.fromMediaImage(mediaImg, proxy.imageInfo.rotationDegrees)
              faceDetector.process(inp)
                .addOnSuccessListener { faces ->
                  if (faces.isNotEmpty() && !isRecording() && faceTriggerEnabled()) {
                    ContextCompat.getMainExecutor(context).execute {
                      if (!isRecording()) onAutoStartRecording()
                    }
                  }
                }
                .addOnCompleteListener { proxy.close() }
            } else {
              proxy.close()
            }
          }
        }

    val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    runCatching {
      provider.unbindAll()
      val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, vc, analysis)
      val range = cam.cameraInfo.exposureState.exposureCompensationRange
      onCameraBound(cam, range.lower, range.upper)
    }
  }, ContextCompat.getMainExecutor(context))
}

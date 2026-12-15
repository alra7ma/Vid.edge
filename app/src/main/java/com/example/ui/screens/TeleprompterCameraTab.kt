package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.capture.AudioRoutingAndTriggerMonitor
import com.example.capture.CameraAnalysisMathEngine
import com.example.capture.CameraColorFilter
import com.example.editor.automation.AutomationOutputStorage
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.CaptureStudioUiState
import com.example.ui.viewmodel.CaptureStudioViewModel
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("MissingPermission", "UnsafeOptInUsageError")
@Composable
fun TeleprompterCameraTab(
  viewModel: CaptureStudioViewModel,
  state: CaptureStudioUiState,
  onSendVideoToEditor: (uri: String, title: String) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val scope = rememberCoroutineScope()

  var hasCameraPerm by remember {
    mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
  }
  var hasMicPerm by remember {
    mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
  }
  val permLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
      hasCameraPerm = res[Manifest.permission.CAMERA] == true || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
      hasMicPerm = res[Manifest.permission.RECORD_AUDIO] == true || ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

  val activeScript = state.scripts.firstOrNull { it.id == state.selectedScriptId } ?: state.scripts.firstOrNull()
  val activeScene = state.scenes.firstOrNull { it.id == state.selectedSceneId } ?: state.scenes.firstOrNull()
  val promptText = activeScene?.bodyText ?: "أضف مشهداً للبدء في التلقين..."

  // Camera & Pro Overlay states
  var useFrontCamera by remember { mutableStateOf(true) }
  var torchEnabled by remember { mutableStateOf(false) }
  var aeAfLocked by remember { mutableStateOf(false) }
  var exposureIndex by remember { mutableIntStateOf(0) }
  var minExposure by remember { mutableIntStateOf(-6) }
  var maxExposure by remember { mutableIntStateOf(6) }

  var showGrid by remember { mutableStateOf(true) }
  var showEyeLine by remember { mutableStateOf(true) }
  var showHorizon by remember { mutableStateOf(true) }
  var showZebra by remember { mutableStateOf(false) }
  var showFocusPeaking by remember { mutableStateOf(false) }
  var showHistogram by remember { mutableStateOf(true) }

  var voiceScrollEnabled by remember { mutableStateOf(false) }
  var clapToRecordEnabled by remember { mutableStateOf(false) }
  var motionTriggerEnabled by remember { mutableStateOf(false) }
  var faceTriggerEnabled by remember { mutableStateOf(false) }
  var voiceSpeakingNow by remember { mutableStateOf(false) }
  var horizonRollDeg by remember { mutableFloatStateOf(0f) }

  var boundCamera by remember { mutableStateOf<Camera?>(null) }
  var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
  var activeRecording by remember { mutableStateOf<Recording?>(null) }
  var isRecording by remember { mutableStateOf(false) }
  var isPaused by remember { mutableStateOf(false) }
  var recordedMs by remember { mutableLongStateOf(0L) }
  var recStartedEpochMs by remember { mutableLongStateOf(0L) }

  val promptScrollState = rememberScrollState()
  var autoScrollRunning by remember { mutableStateOf(false) }

  // Accelerometer Horizon Level Listener
  DisposableEffect(showHorizon) {
    val mgr = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    val accel = mgr?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val listener =
      object : SensorEventListener {
        override fun onSensorChanged(ev: SensorEvent) {
          horizonRollDeg = CameraAnalysisMathEngine.computeHorizonRollDegrees(ev.values[0], ev.values[1], false)
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
      }
    if (showHorizon && accel != null) {
      mgr.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
    }
    onDispose { mgr?.unregisterListener(listener) }
  }

  val startRecordingFn: () -> Unit = {
    val vc = videoCapture
    if (vc != null && !isRecording) {
      val file = File(context.cacheDir, "tele_${System.currentTimeMillis()}.mp4")
      val outOpts = FileOutputOptions.Builder(file).build()
      recStartedEpochMs = System.currentTimeMillis()
      autoScrollRunning = true
      val rec =
        vc.output
          .prepareRecording(context, outOpts)
          .apply { if (hasMicPerm) withAudioEnabled() }
          .start(ContextCompat.getMainExecutor(context)) { ev ->
            when (ev) {
              is VideoRecordEvent.Start -> {
                isRecording = true; isPaused = false
              }
              is VideoRecordEvent.Pause -> isPaused = true
              is VideoRecordEvent.Resume -> isPaused = false
              is VideoRecordEvent.Status -> {
                recordedMs = ev.recordingStats.recordedDurationNanos / 1_000_000L
                voiceSpeakingNow = ev.recordingStats.audioStats.audioAmplitude > 0.035
              }
              is VideoRecordEvent.Finalize -> {
                isRecording = false; isPaused = false; autoScrollRunning = false; recordedMs = 0L
                if (!ev.hasError()) {
                  viewModel.onTeleprompterTakeRecorded(
                    rawVideoUriString = ev.outputResults.outputUri.toString(),
                    sceneId = activeScene?.id,
                    recordingStartedEpochMs = recStartedEpochMs,
                  )
                }
              }
            }
          }
      activeRecording = rec
    }
  }

  // Acoustic pre-record monitor for Voice Scroll & Clap-to-Record (pauses cleanly when CameraX grabs mic)
  DisposableEffect(voiceScrollEnabled, clapToRecordEnabled, isRecording, hasMicPerm, state.selectedAudioInputId) {
    val monitorJob =
      if (!isRecording && hasMicPerm && (voiceScrollEnabled || clapToRecordEnabled)) {
        AudioRoutingAndTriggerMonitor.startMonitor(context, scope, state.selectedAudioInputId) { speaking, clap, _ ->
          voiceSpeakingNow = speaking
          if (clap && clapToRecordEnabled && !isRecording) {
            ContextCompat.getMainExecutor(context).execute {
              if (!isRecording) startRecordingFn()
            }
          }
        }
      } else null
    onDispose { monitorJob?.cancel() }
  }

  // Teleprompter Smooth Scroll Engine (WPM + Voice-Activated Gating)
  val wpm = activeScript?.scrollSpeedWpm ?: 130
  LaunchedEffect(autoScrollRunning, isPaused, voiceScrollEnabled, voiceSpeakingNow, wpm) {
    while (autoScrollRunning && !isPaused) {
      val shouldAdvance = !voiceScrollEnabled || voiceSpeakingNow
      if (shouldAdvance && promptScrollState.value < promptScrollState.maxValue) {
        val pxStep = ((wpm / 60f) * 1.4f).toInt().coerceIn(1, 8)
        promptScrollState.scrollTo((promptScrollState.value + pxStep).coerceAtMost(promptScrollState.maxValue))
      }
      delay(40L)
    }
  }

  // Rebind CameraX whenever camera lens / toggles change
  val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
  val faceDetector = remember {
    FaceDetection.getClient(
      FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build()
    )
  }
  var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
  DisposableEffect(Unit) {
    onDispose {
      runCatching { cameraProviderRef?.unbindAll() }
      analysisExecutor.shutdown()
      runCatching { faceDetector.close() }
    }
  }

  val latestMotionTrigger by androidx.compose.runtime.rememberUpdatedState(motionTriggerEnabled)
  val latestFaceTrigger by androidx.compose.runtime.rememberUpdatedState(faceTriggerEnabled)
  val latestShowZebra by androidx.compose.runtime.rememberUpdatedState(showZebra)
  val latestShowPeaking by androidx.compose.runtime.rememberUpdatedState(showFocusPeaking)
  val latestIsRecording by androidx.compose.runtime.rememberUpdatedState(isRecording)
  var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

  LaunchedEffect(hasCameraPerm, useFrontCamera, previewViewRef) {
    val pv = previewViewRef ?: return@LaunchedEffect
    if (!hasCameraPerm) return@LaunchedEffect
    val future = ProcessCameraProvider.getInstance(context)
    future.addListener({
      val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
      cameraProviderRef = provider
      val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
      val rec = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build()
      val vc = VideoCapture.withOutput(rec)
      videoCapture = vc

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
                    enableZebra = latestShowZebra,
                    enableFocusPeaking = latestShowPeaking,
                  )
                prevLuma = res.downsampled64x48
                viewModel.updateTelemetry(res.snapshot)

                if (latestMotionTrigger && !latestIsRecording && res.snapshot.motionDeltaPercent >= 4.5f) {
                  ContextCompat.getMainExecutor(context).execute {
                    if (!latestIsRecording) startRecordingFn()
                  }
                }
              }
              val mediaImg = proxy.image
              if (latestFaceTrigger && !latestIsRecording && mediaImg != null) {
                val inp = InputImage.fromMediaImage(mediaImg, proxy.imageInfo.rotationDegrees)
                faceDetector.process(inp)
                  .addOnSuccessListener { faces ->
                    if (faces.isNotEmpty() && !latestIsRecording && latestFaceTrigger) {
                      ContextCompat.getMainExecutor(context).execute {
                        if (!latestIsRecording) startRecordingFn()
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
        boundCamera = cam
        val range = cam.cameraInfo.exposureState.exposureCompensationRange
        minExposure = range.lower
        maxExposure = range.upper
      }
    }, ContextCompat.getMainExecutor(context))
  }

  LazyColumn(
    modifier =
      Modifier
        .fillMaxSize()
        .focusable()
        .onPreviewKeyEvent { keyEvent ->
          if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
            when (keyEvent.nativeKeyEvent.keyCode) {
              KeyEvent.KEYCODE_VOLUME_DOWN -> {
                scope.launch { promptScrollState.animateScrollTo((promptScrollState.value + 90).coerceAtMost(promptScrollState.maxValue)) }
                true
              }
              KeyEvent.KEYCODE_VOLUME_UP -> {
                scope.launch { promptScrollState.animateScrollTo((promptScrollState.value - 90).coerceAtLeast(0)) }
                true
              }
              else -> false
            }
          } else false
        },
    contentPadding = PaddingValues(14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      // CameraX Preview + Teleprompter + Telemetry Overlays
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .height(390.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black),
      ) {
        if (!hasCameraPerm) {
          Column(
            modifier = Modifier.align(Alignment.Center).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text("مطلوب إذن الكاميرا والميكروفون لتشغيل كاميرا المُلَقّن", color = Color.White, textAlign = TextAlign.Center)
            Button(
              onClick = { permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
              modifier = Modifier.testTag("teleprompter_grant_perm_button"),
            ) {
              Text("منح الإذن")
            }
          }
        } else {
          AndroidView(
            factory = { ctx ->
              PreviewView(ctx).also { previewViewRef = it }
            },
            modifier = Modifier.fillMaxSize(),
          )

          // Live Filter Tint Overlay
          val filterTint =
            when (state.selectedColorFilter) {
              CameraColorFilter.NONE -> Color.Transparent
              CameraColorFilter.CINEMA_WARM -> Color(0x28FFB347)
              CameraColorFilter.MONOCHROME -> Color(0x3894A3B8)
              CameraColorFilter.VIVID_STUDIO -> Color(0x18F43F5E)
              CameraColorFilter.TEAL_ORANGE -> Color(0x260D9488)
            }
          if (filterTint != Color.Transparent) {
            Box(modifier = Modifier.fillMaxSize().background(filterTint))
          }

          // Zebra + Focus Peaking + Rule of Thirds + Eye-Line + Horizon Level Canvas
          val zebraColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
          val peakingColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
          val levelOkColor = MaterialTheme.colorScheme.primary
          Canvas(modifier = Modifier.fillMaxSize()) {
            if (showZebra) {
              state.telemetry.zebraCellsNormalized.forEach { (nx, ny) ->
                drawLine(zebraColor, Offset(nx * size.width - 6f, ny * size.height - 6f), Offset(nx * size.width + 6f, ny * size.height + 6f), strokeWidth = 3f)
              }
            }
            if (showFocusPeaking) {
              state.telemetry.focusPeakingNormalized.forEach { (nx, ny) ->
                drawCircle(peakingColor, radius = 3.2f, center = Offset(nx * size.width, ny * size.height))
              }
            }
            if (showGrid) {
              val gColor = Color.White.copy(alpha = 0.3f)
              drawLine(gColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.5f)
              drawLine(gColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), 1.5f)
              drawLine(gColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.5f)
              drawLine(gColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), 1.5f)
            }
            if (showEyeLine) {
              val eyeY = size.height * 0.24f
              drawLine(levelOkColor.copy(alpha = 0.7f), Offset(0f, eyeY), Offset(size.width, eyeY), strokeWidth = 2.5f)
            }
            if (showHorizon) {
              val rad = Math.toRadians(horizonRollDeg.toDouble())
              val cx = size.width / 2f; val cy = size.height / 2f
              val len = 64f
              val dx = (cos(rad) * len).toFloat()
              val dy = (sin(rad) * len).toFloat()
              val c = if (abs(horizonRollDeg) < 2.2f) levelOkColor else Color.White.copy(alpha = 0.75f)
              drawLine(c, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 3.5f)
            }
          }

          // Teleprompter Floating Script Window
          val mirrorScale = if (activeScript?.mirrorText == true) -1f else 1f
          val fSize = (activeScript?.fontSizeSp ?: 26).coerceIn(16, 44)
          Box(
            modifier =
              Modifier
                .align(Alignment.TopCenter)
                .padding(top = 42.dp, start = 16.dp, end = 16.dp)
                .fillMaxWidth()
                .height(155.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(12.dp),
          ) {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(promptScrollState)) {
              Text(
                text = promptText,
                color = Color.White,
                fontSize = fSize.sp,
                lineHeight = (fSize * 1.4f).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = mirrorScale },
              )
            }
          }

          // Top Telemetry & Target Countdown Bar
          Row(
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val targetSec = activeScript?.targetDurationSec ?: 60
            val remSec = (targetSec - (recordedMs / 1000L).toInt()).coerceAtLeast(0)
            TechnicalBadge(
              text = if (isRecording) "REC ${AutomationOutputStorage.formatClock(recordedMs)} • -${remSec}s" else "جاهز • الهدف ${targetSec}s",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              IconButton(
                onClick = {
                  useFrontCamera = !useFrontCamera
                  torchEnabled = false
                },
                modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
              ) {
                Icon(Icons.Default.Cameraswitch, contentDescription = "تبديل الكاميرا", tint = Color.White, modifier = Modifier.size(20.dp))
              }
              IconButton(
                onClick = {
                  val next = !torchEnabled
                  torchEnabled = next
                  boundCamera?.cameraControl?.enableTorch(next)
                },
                modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
              ) {
                Icon(Icons.Default.FlashOn, contentDescription = "الفلاش", tint = if (torchEnabled) MaterialTheme.colorScheme.primary else Color.White, modifier = Modifier.size(20.dp))
              }
              IconButton(
                onClick = {
                  val cam = boundCamera
                  if (cam != null) {
                    aeAfLocked = !aeAfLocked
                    if (aeAfLocked) {
                      val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
                      val action = FocusMeteringAction.Builder(factory.createPoint(0.5f, 0.5f), FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB)
                        .disableAutoCancel()
                        .build()
                      cam.cameraControl.startFocusAndMetering(action)
                    } else {
                      cam.cameraControl.cancelFocusAndMetering()
                    }
                  }
                },
                modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
              ) {
                Icon(Icons.Default.Lock, contentDescription = "قفل AE/AF/AWB", tint = if (aeAfLocked) MaterialTheme.colorScheme.primary else Color.White, modifier = Modifier.size(20.dp))
              }
            }
          }

          // Live Mini Luma Histogram
          if (showHistogram) {
            val histBarColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
            Canvas(
              modifier =
                Modifier
                  .align(Alignment.BottomStart)
                  .padding(10.dp)
                  .size(width = 96.dp, height = 36.dp)
                  .clip(RoundedCornerShape(6.dp))
                  .background(Color.Black.copy(alpha = 0.55f))
                  .padding(4.dp)
            ) {
              val bars = state.telemetry.lumaHistogram
              if (bars.isNotEmpty()) {
                val bw = size.width / bars.size
                bars.forEachIndexed { i, v ->
                  val bh = (v * size.height).coerceAtLeast(1f)
                  drawRect(histBarColor, topLeft = Offset(i * bw, size.height - bh), size = androidx.compose.ui.geometry.Size(bw * 0.78f, bh))
                }
              }
            }
          }

          if (state.documentaryMode) {
            TechnicalBadge(
              text = "DOC • ${state.documentaryBadge}",
              modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            )
          }
        }
      }
    }

    // Record / Pause-Resume / Stop Controls
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isRecording) {
          Button(
            onClick = {
              if (!hasCameraPerm || !hasMicPerm) {
                permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
              } else {
                startRecordingFn()
              }
            },
            modifier = Modifier.weight(1f).height(48.dp).testTag("teleprompter_record_button"),
          ) {
            Icon(Icons.Default.FiberManualRecord, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("تسجيل المشهد")
          }
          OutlinedButton(
            onClick = { autoScrollRunning = !autoScrollRunning },
            modifier = Modifier.height(48.dp),
          ) {
            Icon(if (autoScrollRunning) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(if (autoScrollRunning) "إيقاف النص" else "تشغيل النص")
          }
        } else {
          OutlinedButton(
            onClick = { if (isPaused) activeRecording?.resume() else activeRecording?.pause() },
            modifier = Modifier.weight(1f).height(48.dp).testTag("teleprompter_pause_resume_button"),
          ) {
            Icon(if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(if (isPaused) "استئناف بنفس الملف" else "إيقاف مؤقت")
          }
          Button(
            onClick = { activeRecording?.stop() },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.weight(1f).height(48.dp).testTag("teleprompter_stop_button"),
          ) {
            Icon(Icons.Default.Stop, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("إنهاء وحفظ")
          }
        }
      }
    }

    // Exposure, Speed, Font, Mirror & Triggers Card
    if (activeScript != null) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("إعدادات التلقين والتعريض والذكاء التلقائي", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

            Text("التعريض الضوئي (Exposure EV): $exposureIndex", style = MaterialTheme.typography.labelMedium)
            Slider(
              value = exposureIndex.toFloat(),
              onValueChange = { v ->
                val idx = v.toInt().coerceIn(minExposure, maxExposure)
                exposureIndex = idx
                boundCamera?.cameraControl?.setExposureCompensationIndex(idx)
              },
              valueRange = minExposure.toFloat()..maxExposure.coerceAtLeast(minExposure + 1).toFloat(),
            )

            Text("سرعة التلقين (${activeScript.scrollSpeedWpm} WPM) • حجم الخط (${activeScript.fontSizeSp} sp)", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Slider(
                value = activeScript.scrollSpeedWpm.toFloat(),
                onValueChange = { viewModel.updateScriptSettings(activeScript.copy(scrollSpeedWpm = it.toInt())) },
                valueRange = 50f..260f,
                modifier = Modifier.weight(1f),
              )
              Slider(
                value = activeScript.fontSizeSp.toFloat(),
                onValueChange = { viewModel.updateScriptSettings(activeScript.copy(fontSizeSp = it.toInt())) },
                valueRange = 18f..42f,
                modifier = Modifier.weight(1f),
              )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(selected = activeScript.mirrorText, onClick = { viewModel.updateScriptSettings(activeScript.copy(mirrorText = !activeScript.mirrorText)) }, label = { Text("مرآة النص") })
              FilterChip(selected = voiceScrollEnabled, onClick = { voiceScrollEnabled = !voiceScrollEnabled }, label = { Text("تمرير بالصوت") })
              FilterChip(selected = clapToRecordEnabled, onClick = { clapToRecordEnabled = !clapToRecordEnabled }, label = { Text("تصوير بالتصفيق") })
              FilterChip(selected = motionTriggerEnabled, onClick = { motionTriggerEnabled = !motionTriggerEnabled }, label = { Text("تسجيل بالحركة") })
              FilterChip(selected = faceTriggerEnabled, onClick = { faceTriggerEnabled = !faceTriggerEnabled }, label = { Text("تسجيل برصد الوجه") })
              FilterChip(selected = showZebra, onClick = { showZebra = !showZebra }, label = { Text("Zebra") })
              FilterChip(selected = showFocusPeaking, onClick = { showFocusPeaking = !showFocusPeaking }, label = { Text("Focus Peaking") })
              FilterChip(selected = showGrid, onClick = { showGrid = !showGrid }, label = { Text("أثلاث") })
              FilterChip(selected = showEyeLine, onClick = { showEyeLine = !showEyeLine }, label = { Text("خط العين") })
              FilterChip(selected = showHorizon, onClick = { showHorizon = !showHorizon }, label = { Text("الأفق") })
              FilterChip(selected = showHistogram, onClick = { showHistogram = !showHistogram }, label = { Text("Histogram") })
            }

            // Documentary Mode + Color Filters + Mic Input Selector
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("كاميرا التوثيق (طابع التاريخ والوقت)", style = MaterialTheme.typography.labelLarge)
              Switch(checked = state.documentaryMode, onCheckedChange = { viewModel.updateDocumentaryMode(it) })
            }
            if (state.documentaryMode) {
              OutlinedTextField(
                value = state.documentaryBadge,
                onValueChange = { viewModel.updateDocumentaryBadge(it) },
                label = { Text("وسم التوثيق") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
            }

            Text("الفلاتر اللونية", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              CameraColorFilter.entries.forEach { f ->
                FilterChip(selected = state.selectedColorFilter == f, onClick = { viewModel.selectColorFilter(f) }, label = { Text(f.labelAr) })
              }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("الميكروفون (بلوتوث / USB-C / مدمج)", style = MaterialTheme.typography.labelLarge)
              IconButton(onClick = { viewModel.refreshAudioInputs() }) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث الميكروفونات")
              }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              state.audioInputs.forEach { dev ->
                FilterChip(
                  selected = state.selectedAudioInputId == dev.id,
                  onClick = { viewModel.selectAudioInput(dev.id) },
                  leadingIcon = { Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { LtrTechnicalText("${dev.typeLabelAr}: ${dev.name}") },
                )
              }
            }
          }
        }
      }
    }

    // Room-Backed Scripts & Multi-Take Scenes Panel
    item {
      TeleprompterScriptsPanel(
        viewModel = viewModel,
        state = state,
        activeScript = activeScript,
        activeScene = activeScene,
        onMergeAndSendToEditor = {
          viewModel.mergeScriptTakesForEditor { out ->
            onSendVideoToEditor(out.outputUriString, out.displayName)
          }
        },
      )
    }
  }
}

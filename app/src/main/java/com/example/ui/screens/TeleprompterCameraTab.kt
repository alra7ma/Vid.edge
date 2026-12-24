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
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.CaptureStudioUiState
import com.example.ui.viewmodel.CaptureStudioViewModel
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

  val latestMotionTrigger by rememberUpdatedState(motionTriggerEnabled)
  val latestFaceTrigger by rememberUpdatedState(faceTriggerEnabled)
  val latestShowZebra by rememberUpdatedState(showZebra)
  val latestShowPeaking by rememberUpdatedState(showFocusPeaking)
  val latestIsRecording by rememberUpdatedState(isRecording)
  var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

  LaunchedEffect(hasCameraPerm, useFrontCamera, previewViewRef) {
    val pv = previewViewRef ?: return@LaunchedEffect
    if (!hasCameraPerm) return@LaunchedEffect
    bindTeleprompterCamera(
      context = context,
      lifecycleOwner = lifecycleOwner,
      previewView = pv,
      useFrontCamera = useFrontCamera,
      analysisExecutor = analysisExecutor,
      faceDetector = faceDetector,
      showZebra = { latestShowZebra },
      showFocusPeaking = { latestShowPeaking },
      motionTriggerEnabled = { latestMotionTrigger },
      faceTriggerEnabled = { latestFaceTrigger },
      isRecording = { latestIsRecording },
      onCameraProviderReady = { cameraProviderRef = it },
      onVideoCaptureReady = { videoCapture = it },
      onCameraBound = { cam, minExp, maxExp ->
        boundCamera = cam
        minExposure = minExp
        maxExposure = maxExp
      },
      onTelemetry = { viewModel.updateTelemetry(it) },
      onAutoStartRecording = { startRecordingFn() },
    )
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
          TeleprompterTelemetryCanvas(
            state = state,
            showZebra = showZebra,
            showFocusPeaking = showFocusPeaking,
            showGrid = showGrid,
            showEyeLine = showEyeLine,
            showHorizon = showHorizon,
            horizonRollDeg = horizonRollDeg,
          )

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
          TeleprompterTopOverlayBar(
            targetSec = activeScript?.targetDurationSec ?: 60,
            recordedMs = recordedMs,
            isRecording = isRecording,
            torchEnabled = torchEnabled,
            aeAfLocked = aeAfLocked,
            boundCamera = boundCamera,
            onToggleCamera = {
              useFrontCamera = !useFrontCamera
              torchEnabled = false
            },
            onToggleTorch = { torchEnabled = !torchEnabled },
            onToggleAeAfLock = { aeAfLocked = !aeAfLocked },
            modifier = Modifier.align(Alignment.TopCenter),
          )

          // Live Mini Luma Histogram
          if (showHistogram) {
            TeleprompterMiniHistogram(
              bars = state.telemetry.lumaHistogram,
              modifier = Modifier.align(Alignment.BottomStart),
            )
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
      TeleprompterRecordControlsRow(
        isRecording = isRecording,
        isPaused = isPaused,
        autoScrollRunning = autoScrollRunning,
        onStartClick = {
          if (!hasCameraPerm || !hasMicPerm) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
          } else {
            startRecordingFn()
          }
        },
        onToggleAutoScroll = { autoScrollRunning = !autoScrollRunning },
        onPauseResume = { if (isPaused) activeRecording?.resume() else activeRecording?.pause() },
        onStop = { activeRecording?.stop() },
      )
    }

    // Exposure, Speed, Font, Mirror & Triggers Card
    if (activeScript != null) {
      item {
        TeleprompterSettingsCard(
          viewModel = viewModel,
          state = state,
          activeScript = activeScript,
          exposureIndex = exposureIndex,
          minExposure = minExposure,
          maxExposure = maxExposure,
          onExposureChange = { idx ->
            exposureIndex = idx
            boundCamera?.cameraControl?.setExposureCompensationIndex(idx)
          },
          voiceScrollEnabled = voiceScrollEnabled,
          onToggleVoiceScroll = { voiceScrollEnabled = !voiceScrollEnabled },
          clapToRecordEnabled = clapToRecordEnabled,
          onToggleClapToRecord = { clapToRecordEnabled = !clapToRecordEnabled },
          motionTriggerEnabled = motionTriggerEnabled,
          onToggleMotionTrigger = { motionTriggerEnabled = !motionTriggerEnabled },
          faceTriggerEnabled = faceTriggerEnabled,
          onToggleFaceTrigger = { faceTriggerEnabled = !faceTriggerEnabled },
          showZebra = showZebra,
          onToggleZebra = { showZebra = !showZebra },
          showFocusPeaking = showFocusPeaking,
          onToggleFocusPeaking = { showFocusPeaking = !showFocusPeaking },
          showGrid = showGrid,
          onToggleGrid = { showGrid = !showGrid },
          showEyeLine = showEyeLine,
          onToggleEyeLine = { showEyeLine = !showEyeLine },
          showHorizon = showHorizon,
          onToggleHorizon = { showHorizon = !showHorizon },
          showHistogram = showHistogram,
          onToggleHistogram = { showHistogram = !showHistogram },
        )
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

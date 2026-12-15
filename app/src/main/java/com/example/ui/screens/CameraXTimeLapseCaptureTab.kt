package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.editor.AspectRatioPreset
import com.example.editor.automation.CaptureStudioMode
import com.example.editor.automation.TimeLapseConfig
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.AutomationStudioUiState
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraXTimeLapseCaptureTab(
  state: AutomationStudioUiState,
  onUpdateConfig: ((TimeLapseConfig) -> TimeLapseConfig) -> Unit,
  onFrameCaptured: (String) -> Unit,
  onImportFrames: () -> Unit,
  onUndoFrame: () -> Unit,
  onClearFrames: () -> Unit,
  onStartTimer: (onRequestShutterCapture: () -> Unit) -> Unit,
  onStopTimer: () -> Unit,
  onCompileVideo: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val cfg = state.timeLapseConfig

  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    )
  }
  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasCameraPermission = granted
    }

  var useFrontCamera by remember { mutableStateOf(false) }
  var cameraEnabled by remember { mutableStateOf(false) }
  var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
  var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
  var captureErrorMsg by remember { mutableStateOf<String?>(null) }

  val captureDir = remember { File(context.cacheDir, "stop_motion_frames").apply { mkdirs() } }
  val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

  val triggerSingleCapture: () -> Unit = {
    val cap = imageCaptureRef
    if (cap != null) {
      val outFile = File(captureDir, "frame_${System.currentTimeMillis()}.jpg")
      val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
      cap.takePicture(
        opts,
        mainExecutor,
        object : ImageCapture.OnImageSavedCallback {
          override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
            captureErrorMsg = null
            onFrameCaptured(Uri.fromFile(outFile).toString())
          }

          override fun onError(exception: ImageCaptureException) {
            captureErrorMsg = "تعذر التقاط الإطار: ${exception.localizedMessage ?: exception.imageCaptureError}"
          }
        },
      )
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "استوديو الفاصل الزمني وإيقاف الحركة",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          )
          TechnicalBadge(text = "${state.captureFrames.size} إطار")
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CaptureStudioMode.entries.forEach { mode ->
            FilterChip(
              selected = cfg.mode == mode,
              onClick = { onUpdateConfig { it.copy(mode = mode) } },
              label = { Text(mode.labelAr) },
            )
          }
        }

        // CameraX Live Viewfinder + Onion Skin Overlay
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(270.dp)
              .clip(RoundedCornerShape(16.dp)),
          contentAlignment = Alignment.Center,
        ) {
          if (cameraEnabled && hasCameraPermission) {
            val previewView = remember { PreviewView(context) }
            LaunchedEffect(cameraEnabled, useFrontCamera, hasCameraPermission) {
              val providerFuture = ProcessCameraProvider.getInstance(context)
              providerFuture.addListener(
                {
                  val provider = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
                  cameraProviderRef = provider
                  val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                  }
                  val imageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                  imageCaptureRef = imageCapture
                  val selector =
                    if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA
                    else CameraSelector.DEFAULT_BACK_CAMERA
                  runCatching {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                  }
                },
                mainExecutor,
              )
            }
            DisposableEffect(Unit) {
              onDispose {
                runCatching { cameraProviderRef?.unbindAll() }
              }
            }
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

            val lastFrame = state.captureFrames.lastOrNull()
            if (cfg.mode == CaptureStudioMode.STOP_MOTION && cfg.onionSkinEnabled && lastFrame != null) {
              AsyncImage(
                model = lastFrame.uriString,
                contentDescription = "طبقة Onion Skin للإطار السابق",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(cfg.onionSkinAlpha.coerceIn(0.1f, 0.85f)),
              )
            }
          } else {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
              modifier = Modifier.fillMaxSize(),
            ) {
              Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text(
                  text = if (!hasCameraPermission) "فعّل الكاميرا لالتقاط Time-Lapse أو Stop-Motion مع Onion Skin، أو استورد صوراً من المعرض" else "اضغط «تشغيل الكاميرا» لبدء التصوير",
                  style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  Button(
                    onClick = {
                      if (!hasCameraPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
                      else cameraEnabled = true
                    },
                    modifier = Modifier.testTag("enable_camerax_button"),
                  ) {
                    Text(if (hasCameraPermission) "تشغيل الكاميرا" else "منح إذن الكاميرا")
                  }
                  OutlinedButton(onClick = onImportFrames, modifier = Modifier.testTag("import_stopmotion_frames")) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("استيراد صور")
                  }
                }
              }
            }
          }
        }

        captureErrorMsg?.let { errMsg ->
          Text(
            text = errMsg,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }

        if (cameraEnabled && hasCameraPermission) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (cfg.mode == CaptureStudioMode.STOP_MOTION) {
              Button(
                onClick = triggerSingleCapture,
                modifier = Modifier.weight(1f).testTag("capture_stopmotion_frame"),
              ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("التقاط إطار #${state.captureFrames.size + 1}")
              }
            } else {
              Button(
                onClick = {
                  if (state.isTimeLapseTimerRunning) onStopTimer()
                  else onStartTimer(triggerSingleCapture)
                },
                modifier = Modifier.weight(1f).testTag("toggle_timelapse_timer"),
              ) {
                Icon(
                  if (state.isTimeLapseTimerRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (state.isTimeLapseTimerRunning) "إيقاف الفاصل الزمني" else "بدء الالتقاط التلقائي")
              }
            }
            OutlinedButton(onClick = { useFrontCamera = !useFrontCamera }) {
              Text(if (useFrontCamera) "خلفية" else "أمامية")
            }
          }
        }

        if (cfg.mode == CaptureStudioMode.TIME_LAPSE) {
          Text(
            text = "الفاصل الزمني بين كل لقطة: ${String.format(Locale.ENGLISH, "%.1f", cfg.intervalSec)} ثانية",
            style = MaterialTheme.typography.bodySmall,
          )
          Slider(
            value = cfg.intervalSec,
            onValueChange = { v -> onUpdateConfig { it.copy(intervalSec = (v * 2f).roundToInt() / 2f) } },
            valueRange = 0.5f..10f,
          )
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("طبقة البصل الشفافة (Onion Skin)", style = MaterialTheme.typography.bodyMedium)
            Switch(
              checked = cfg.onionSkinEnabled,
              onCheckedChange = { checked -> onUpdateConfig { it.copy(onionSkinEnabled = checked) } },
            )
          }
          if (cfg.onionSkinEnabled) {
            Slider(
              value = cfg.onionSkinAlpha,
              onValueChange = { a -> onUpdateConfig { it.copy(onionSkinAlpha = a) } },
              valueRange = 0.1f..0.75f,
            )
          }
        }

        Text("معدل التشغيل: ${cfg.playbackFps} إطار/ثانية", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(12, 18, 24, 30, 60).forEach { fps ->
            FilterChip(
              selected = cfg.playbackFps == fps,
              onClick = { onUpdateConfig { it.copy(playbackFps = fps) } },
              label = { LtrTechnicalText("${fps}fps") },
            )
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_1_1).forEach { ratio ->
            FilterChip(
              selected = cfg.aspectRatio == ratio,
              onClick = { onUpdateConfig { it.copy(aspectRatio = ratio) } },
              label = { LtrTechnicalText(ratio.ratioTag) },
            )
          }
        }

        if (state.captureFrames.isNotEmpty()) {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(state.captureFrames, key = { _, f -> f.id }) { idx, frame ->
              Box(
                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)),
              ) {
                AsyncImage(
                  model = frame.uriString,
                  contentDescription = "إطار ${idx + 1}",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.fillMaxSize(),
                )
              }
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onImportFrames) { Text("+ صور") }
            OutlinedButton(onClick = onUndoFrame) {
              Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("تراجع")
            }
            OutlinedButton(onClick = onClearFrames) {
              Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
            }
          }
        } else {
          OutlinedButton(onClick = onImportFrames, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("أو استيراد سلسلة صور من المعرض")
          }
        }

        Button(
          onClick = onCompileVideo,
          enabled = state.captureFrames.size >= 2 && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("compile_timelapse_button"),
        ) {
          Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("تجميع ${state.captureFrames.size} إطار إلى فيديو MP4")
        }
      }
    }
  }
}

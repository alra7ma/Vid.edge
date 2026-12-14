package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.capture.ReactionLayoutMode
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.CaptureStudioUiState
import com.example.ui.viewmodel.CaptureStudioViewModel
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@kotlin.OptIn(ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@SuppressLint("MissingPermission")
@Composable
fun ReactionAndSlateTab(
  viewModel: CaptureStudioViewModel,
  state: CaptureStudioUiState,
  onPickLibraryReactionVideo: () -> Unit,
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

  val videoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.setReactionSource(uri.toString(), "فيديو ردة فعل")
      }
    }

  val exoPlayer = remember(context) { ExoPlayer.Builder(context).build() }
  DisposableEffect(exoPlayer) {
    onDispose { exoPlayer.release() }
  }
  LaunchedEffect(state.reactionSourceUri) {
    if (state.reactionSourceUri.isNotBlank()) {
      exoPlayer.setMediaItem(MediaItem.fromUri(state.reactionSourceUri.toUri()))
      exoPlayer.prepare()
    }
  }

  var frontVideoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
  var activeRecording by remember { mutableStateOf<Recording?>(null) }
  var isRecordingReaction by remember { mutableStateOf(false) }

  DisposableEffect(Unit) {
    onDispose {
      runCatching { activeRecording?.stop() }
      activeRecording = null
      runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
    }
  }

  // Clapperboard animation & flash state
  var clapperClosed by remember { mutableStateOf(false) }
  var whiteFlash by remember { mutableStateOf(false) }
  val clapperAngle by animateFloatAsState(
    targetValue = if (clapperClosed) 0f else -24f,
    animationSpec = tween(durationMillis = 120),
    label = "slate_arm",
  )

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // 1. Reaction Video Recorder
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("مسجل فيديو ردة الفعل (Reaction)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          }

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
              modifier = Modifier.weight(1f).testTag("reaction_pick_video_button"),
            ) {
              Text("اختر فيديو من الهاتف")
            }
            OutlinedButton(
              onClick = onPickLibraryReactionVideo,
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("من المكتبة")
            }
          }

          if (state.reactionSourceName.isNotBlank()) {
            TechnicalBadge(
              text = "الفيديو المحدد: ${state.reactionSourceName}",
              containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
              contentColor = MaterialTheme.colorScheme.primary,
            )
          }

          Box(
            modifier =
              Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black),
          ) {
            if (state.reactionSourceUri.isNotBlank()) {
              AndroidView(
                factory = { ctx ->
                  PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                  }
                },
                update = { pv ->
                  if (pv.player !== exoPlayer) pv.player = exoPlayer
                },
                onRelease = { pv ->
                  pv.player = null
                },
                modifier = Modifier.fillMaxSize(),
              )
            } else {
              Text(
                "اختر الفيديو المراد التفاعل معه أعلاه",
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.Center),
              )
            }

            if (hasCameraPerm) {
              Box(
                modifier =
                  Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(width = 88.dp, height = 116.dp)
                    .clip(RoundedCornerShape(12.dp)),
              ) {
                AndroidView(
                  factory = { ctx ->
                    val pv = PreviewView(ctx)
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                      val provider = future.get()
                      val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                      val rec = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD)).build()
                      val vc = VideoCapture.withOutput(rec)
                      frontVideoCapture = vc
                      runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, vc)
                      }
                    }, ContextCompat.getMainExecutor(ctx))
                    pv
                  },
                  modifier = Modifier.fillMaxSize(),
                )
              }
            }
          }

          Text("نمط الدمج", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ReactionLayoutMode.entries.forEach { mode ->
              FilterChip(
                selected = state.reactionLayoutMode == mode,
                onClick = { viewModel.setReactionLayout(mode) },
                label = { Text(mode.labelAr) },
              )
            }
          }

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isRecordingReaction) {
              Button(
                onClick = {
                  if (!hasCameraPerm || !hasMicPerm) {
                    permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                    return@Button
                  }
                  val vc = frontVideoCapture ?: return@Button
                  val tmpFile = File(context.cacheDir, "react_cam_${System.currentTimeMillis()}.mp4")
                  val outOpts = FileOutputOptions.Builder(tmpFile).build()
                  exoPlayer.seekTo(0L)
                  exoPlayer.playWhenReady = true
                  val rec =
                    vc.output
                      .prepareRecording(context, outOpts)
                      .apply { if (hasMicPerm) withAudioEnabled() }
                      .start(ContextCompat.getMainExecutor(context)) { ev ->
                        when (ev) {
                          is VideoRecordEvent.Start -> isRecordingReaction = true
                          is VideoRecordEvent.Finalize -> {
                            isRecordingReaction = false
                            exoPlayer.pause()
                            if (!ev.hasError()) {
                              viewModel.setReactionRecordedCamUri(ev.outputResults.outputUri.toString())
                            }
                          }
                        }
                      }
                  activeRecording = rec
                },
                enabled = state.reactionSourceUri.isNotBlank() && !state.isBusy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("reaction_record_button"),
              ) {
                Icon(Icons.Default.FiberManualRecord, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("تسجيل ردة الفعل")
              }
            } else {
              Button(
                onClick = { activeRecording?.stop() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.weight(1f).height(48.dp),
              ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("إيقاف التسجيل")
              }
            }

            OutlinedButton(
              onClick = { viewModel.mergeReactionVideo() },
              enabled = !isRecordingReaction && !state.isBusy && state.reactionSourceUri.isNotBlank() && state.reactionRecordedCamUri.isNotBlank(),
              modifier = Modifier.weight(1f).height(48.dp).testTag("reaction_merge_button"),
            ) {
              Icon(Icons.Default.Merge, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text("دمج وتصدير")
            }
          }
        }
      }
    }

    // 2. Digital Clapperboard / Slate Tool with 1kHz sync beep
    item {
      val slate = state.slateConfig
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.MovieCreation, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
              Text("اللوح السينمائي الرقمي (Slate)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            TechnicalBadge(text = "1kHz SYNC")
          }

          // Interactive Cinema Slate Board
          val primaryStripe = MaterialTheme.colorScheme.primary
          Box(
            modifier =
              Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (whiteFlash) Color.White else Color.Black)
                .clickable {
                  clapperClosed = true
                  whiteFlash = true
                  viewModel.triggerClapperSlateSnap()
                  scope.launch {
                    delay(120L)
                    whiteFlash = false
                    delay(260L)
                    clapperClosed = false
                  }
                }
                .padding(14.dp)
                .testTag("digital_clapper_slate_tap"),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              // Animated diagonal-striped clapper arm
              Canvas(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .graphicsLayer {
                      transformOrigin = TransformOrigin(0f, 1f)
                      rotationZ = clapperAngle
                    }
              ) {
                val stripeW = size.width / 8f
                for (i in 0 until 8) {
                  val x = i * stripeW
                  val p = Path().apply {
                    moveTo(x, size.height)
                    lineTo(x + stripeW * 0.55f, size.height)
                    lineTo(x + stripeW * 0.9f, 0f)
                    lineTo(x + stripeW * 0.35f, 0f)
                    close()
                  }
                  drawPath(p, color = if (i % 2 == 0) primaryStripe else Color.White)
                }
              }

              Text(slate.projectTitle, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                  Text("SCENE", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
                  LtrTechnicalText(slate.sceneNumber, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = primaryStripe, useMonospace = true)
                }
                Column {
                  Text("TAKE", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
                  LtrTechnicalText(slate.takeNumber.toString(), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = Color.White, useMonospace = true)
                }
                Column {
                  Text("FPS / CAM", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
                  LtrTechnicalText("${slate.fpsLabel} • ${slate.cameraLabel}", style = MaterialTheme.typography.titleSmall, color = Color.White, useMonospace = true)
                }
              }
              Text(
                "اضغط على اللوح لإطلاق نقرة التزامن الصوتية 1kHz والومضة الضوئية",
                color = primaryStripe,
                style = MaterialTheme.typography.labelMedium,
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = slate.projectTitle,
              onValueChange = { v -> viewModel.updateSlateConfig { it.copy(projectTitle = v) } },
              label = { Text("اسم الإنتاج") },
              singleLine = true,
              modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
              value = slate.sceneNumber,
              onValueChange = { v -> viewModel.updateSlateConfig { it.copy(sceneNumber = v) } },
              label = { Text("المشهد") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = slate.directorName,
              onValueChange = { v -> viewModel.updateSlateConfig { it.copy(directorName = v) } },
              label = { Text("المخرج") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = slate.fpsLabel,
              onValueChange = { v -> viewModel.updateSlateConfig { it.copy(fpsLabel = v) } },
              label = { Text("الإطارات") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }
  }
}

package com.example.ui.screens

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.Icon as AndroidIcon
import android.media.AudioManager
import android.os.Build
import android.util.Rational
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.viewmodel.PlayerAspectMode
import com.example.ui.viewmodel.ProPlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ACTION_PIP_CONTROL = "com.aistudio.videhatak.PIP_CONTROL"
private const val EXTRA_PIP_CMD = "pip_cmd"
private const val PIP_CMD_REWIND = 1
private const val PIP_CMD_PLAY_PAUSE = 2
private const val PIP_CMD_FORWARD = 3

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProPlayerScreen(
  viewModel: ProPlayerViewModel,
  initialUri: String,
  initialTitle: String,
  onSendToEditor: (uri: String, title: String) -> Unit = { _, _ -> },
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val eqState by viewModel.equalizerState.collectAsStateWithLifecycle()
  val skipSilence by viewModel.skipSilenceEnabled.collectAsStateWithLifecycle()
  val sleepTimerSec by viewModel.sleepTimerRemainingSec.collectAsStateWithLifecycle()
  val player by viewModel.playerFlow.collectAsStateWithLifecycle()

  var showControls by remember { mutableStateOf(true) }
  var zoomScale by remember { mutableFloatStateOf(1f) }
  var gestureFeedback by remember { mutableStateOf<String?>(null) }
  var isDraggingSlider by remember { mutableStateOf(false) }
  var sliderDragPosMs by remember { mutableFloatStateOf(0f) }

  var showAudioSheet by remember { mutableStateOf(false) }
  var showVisualSheet by remember { mutableStateOf(false) }
  var showTranscriptSheet by remember { mutableStateOf(false) }
  var showBookmarksSheet by remember { mutableStateOf(false) }
  var showPlaylistSheet by remember { mutableStateOf(false) }

  var isHoldingKidsUnlock by remember { mutableStateOf(false) }
  var kidsUnlockProgress by remember { mutableFloatStateOf(0f) }
  val scope = rememberCoroutineScope()

  val primarySubLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.loadSubtitleFromUri(uri, isSecondary = false)
    }
  val secondarySubLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.loadSubtitleFromUri(uri, isSecondary = true)
    }

  LaunchedEffect(initialUri) {
    if (initialUri.isNotBlank() && state.currentUri != initialUri) {
      viewModel.openMedia(initialUri, initialTitle)
    }
  }

  LaunchedEffect(gestureFeedback) {
    if (gestureFeedback != null) {
      delay(1200L)
      gestureFeedback = null
    }
  }

  val isVaultPlayback = initialUri.contains("vault_play") || state.currentUri.contains("vault_play")
  DisposableEffect(isVaultPlayback) {
    val window = context.findActivity()?.window
    if (isVaultPlayback) {
      window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    onDispose {
      if (isVaultPlayback) {
        window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
      }
    }
  }

  // Register Picture-in-Picture RemoteAction BroadcastReceiver
  DisposableEffect(player) {
    val receiver =
      object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
          if (intent?.action != ACTION_PIP_CONTROL) return
          when (intent.getIntExtra(EXTRA_PIP_CMD, 0)) {
            PIP_CMD_REWIND -> viewModel.seekRelative(-10_000L)
            PIP_CMD_PLAY_PAUSE -> viewModel.togglePlayPause()
            PIP_CMD_FORWARD -> viewModel.seekRelative(10_000L)
          }
        }
      }
    ContextCompat.registerReceiver(
      context,
      receiver,
      IntentFilter(ACTION_PIP_CONTROL),
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    onDispose { runCatching { context.unregisterReceiver(receiver) } }
  }

  val enterPipMode: () -> Unit = {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.findActivity()?.let { activity ->
        val actions = buildPipRemoteActions(context, state.isPlaying)
        val params =
          PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(actions)
            .build()
        activity.enterPictureInPictureMode(params)
      }
    }
  }

  val isInPip =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      context.findActivity()?.isInPictureInPictureMode == true
    } else false

  val ambientColor1 =
    if (state.ambientLightingEnabled) Color(state.ambientPalette.primaryGlow).copy(alpha = 0.42f)
    else Color.Transparent
  val ambientColor2 =
    if (state.ambientLightingEnabled) Color(state.ambientPalette.secondaryGlow).copy(alpha = 0.28f)
    else Color.Transparent

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(
          Brush.radialGradient(
            colors = listOf(ambientColor1, ambientColor2, Color(0xFF05070C)),
          )
        )
  ) {
    val totalWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
    val totalHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

    // Main video surface (or Audio-Only visualization)
    if (state.isAudioOnlyMode) {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .clickableNoRippleCompat { if (!state.isTouchLocked) showControls = !showControls },
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = CircleShape,
            modifier = Modifier.size(110.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = "وضع الصوت فقط",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
              )
            }
          }
          Text(
            text = "وضع الصوت فقط نشط",
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
          )
          Text(
            text = state.currentTitle,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFCBD5E1),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    } else {
      val colorFilterPaint =
        remember(state.colorBrightnessOffset, state.colorSaturation, state.eyeComfortEnabled) {
          val matrix = ColorMatrix().apply { setSaturation(state.colorSaturation) }
          val b = state.colorBrightnessOffset * 255f
          val warmR = if (state.eyeComfortEnabled) 22f else 0f
          val coolB = if (state.eyeComfortEnabled) -36f else 0f
          val offsetMatrix =
            ColorMatrix(
              floatArrayOf(
                1f, 0f, 0f, 0f, b + warmR,
                0f, 1f, 0f, 0f, b,
                0f, 0f, 1f, 0f, b + coolB,
                0f, 0f, 0f, 1f, 0f,
              )
            )
          matrix.postConcat(offsetMatrix)
          Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        }

      AndroidView(
        factory = { ctx ->
          (LayoutInflater.from(ctx).inflate(R.layout.videhatak_player_view, null, false) as PlayerView).apply {
            useController = false
            layoutParams =
              ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )
          }
        },
        update = { playerView ->
          if (playerView.player !== player) {
            playerView.player = player
          }
          playerView.resizeMode =
            when (state.aspectMode) {
              PlayerAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
              PlayerAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
              PlayerAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
              PlayerAspectMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
            }
          playerView.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, colorFilterPaint)
        },
        onRelease = { playerView ->
          playerView.player = null
        },
        modifier =
          Modifier.fillMaxSize()
            .graphicsLayer {
              scaleX = zoomScale * (if (state.isFlippedHorizontally) -1f else 1f)
              scaleY = zoomScale
              rotationZ = state.rotationDegrees.toFloat()
            }
            .pointerInput(state.isTouchLocked, state.eyedropperEnabled) {
              if (state.isTouchLocked) return@pointerInput
              detectTapGestures(
                onTap = { offset ->
                  if (state.eyedropperEnabled) {
                    viewModel.pickColorAtNormalizedPoint(
                      normX = offset.x / totalWidthPx,
                      normY = offset.y / totalHeightPx,
                    )
                  } else {
                    showControls = !showControls
                  }
                },
                onDoubleTap = { offset ->
                  if (offset.x < totalWidthPx * 0.45f) {
                    viewModel.seekRelative(-10_000L)
                    gestureFeedback = "تأخير 10 ثوانٍ"
                  } else {
                    viewModel.seekRelative(10_000L)
                    gestureFeedback = "تقديم 10 ثوانٍ"
                  }
                },
              )
            }
            .pointerInput(state.isTouchLocked) {
              if (state.isTouchLocked) return@pointerInput
              detectTransformGestures { _, _, zoom, _ ->
                if (zoom != 1f) {
                  zoomScale = (zoomScale * zoom).coerceIn(1f, 3f)
                  gestureFeedback = "التكبير: ${Formatters.wrapLtr(String.format("%.1fx", zoomScale))}"
                }
              }
            }
            .pointerInput(state.isTouchLocked) {
              if (state.isTouchLocked) return@pointerInput
              detectDragGestures { change, dragAmount ->
                val absX = kotlin.math.abs(dragAmount.x)
                val absY = kotlin.math.abs(dragAmount.y)
                if (absY > absX * 1.4f) {
                  change.consume()
                  val deltaPercent = -dragAmount.y / totalHeightPx
                  if (change.position.x < totalWidthPx * 0.5f) {
                    // Left half -> Window brightness
                    val activity = context.findActivity()
                    val lp = activity?.window?.attributes
                    if (lp != null) {
                      val current = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                      val next = (current + deltaPercent).coerceIn(0.05f, 1f)
                      lp.screenBrightness = next
                      activity.window.attributes = lp
                      gestureFeedback = "السطوع: ${Formatters.formatPercent((next * 100).toInt())}"
                    }
                  } else {
                    // Right half -> Media volume
                    val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val maxVol = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val curVol = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (kotlin.math.abs(dragAmount.y) > 16f) {
                      val step = if (dragAmount.y < 0) 1 else -1
                      val nextVol = (curVol + step).coerceIn(0, maxVol)
                      audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                      gestureFeedback =
                        "الصوت: ${Formatters.formatPercent((nextVol * 100) / maxVol)}"
                    }
                  }
                }
              }
            },
      )
    }

    // Night Eye Comfort soft amber tint
    if (state.eyeComfortEnabled && !state.isAudioOnlyMode) {
      Box(
        modifier = Modifier.fillMaxSize().background(Color(0x28FF9800))
      )
    }

    // Dual Subtitles Overlay
    if (!isInPip && (state.activePrimaryCue != null || state.activeSecondaryCue != null)) {
      Column(
        modifier =
          Modifier.align(Alignment.BottomCenter)
            .padding(bottom = if (showControls) 168.dp else 28.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        state.activeSecondaryCue?.let { cue ->
          Surface(color = Color(0xB3000000), shape = RoundedCornerShape(8.dp)) {
            Text(
              text = cue.text,
              style = MaterialTheme.typography.bodyMedium,
              color = Color(0xFFFFE4A3),
              textAlign = TextAlign.Center,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
          }
        }
        state.activePrimaryCue?.let { cue ->
          Surface(color = Color(0xCC000000), shape = RoundedCornerShape(8.dp)) {
            Text(
              text = cue.text,
              style = MaterialTheme.typography.titleMedium,
              color = Color.White,
              textAlign = TextAlign.Center,
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
          }
        }
      }
    }

    // Eyedropper Mode Banner
    if (state.eyedropperEnabled) {
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp),
      ) {
        Text(
          text = "اضغط على أي نقطة في الفيديو لالتقاط لونها بدقة",
          style = MaterialTheme.typography.labelLarge,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
      }
    }

    // Gesture OSD feedback
    gestureFeedback?.let { msg ->
      Surface(
        color = Color(0xCC090D16),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        modifier = Modifier.align(Alignment.Center),
      ) {
        Text(
          text = msg,
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        )
      }
    }

    // Touch Lock / Kids Lock Overlay
    if (state.isTouchLocked && !isInPip) {
      Box(
        modifier =
          Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(onTap = { gestureFeedback = if (state.isKidsLocked) "اضغط مطولاً لفك قفل الأطفال" else "الشاشة مقفلة" })
          }
      ) {
        if (state.isKidsLocked) {
          Surface(
            color = Color(0xCC090D16),
            shape = RoundedCornerShape(20.dp),
            modifier =
              Modifier.align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(18.dp)
                .pointerInput(Unit) {
                  detectTapGestures(
                    onPress = {
                      isHoldingKidsUnlock = true
                      val job =
                        scope.launch {
                          for (step in 1..20) {
                            delay(95L)
                            kidsUnlockProgress = step / 20f
                          }
                          viewModel.setKidsLock(false)
                          isHoldingKidsUnlock = false
                          kidsUnlockProgress = 0f
                        }
                      tryAwaitRelease()
                      job.cancel()
                      isHoldingKidsUnlock = false
                      kidsUnlockProgress = 0f
                    }
                  )
                },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (isHoldingKidsUnlock) {
                CircularProgressIndicator(
                  progress = { kidsUnlockProgress },
                  modifier = Modifier.size(20.dp),
                  strokeWidth = 2.5.dp,
                )
              } else {
                Icon(Icons.Default.ChildCare, contentDescription = null, tint = Color(0xFFE5B95C))
              }
              Text("اضغط مطولاً لفك قفل الأطفال", color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
          }
        } else {
          IconButton(
            onClick = { viewModel.toggleTouchLock() },
            modifier =
              Modifier.align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(18.dp)
                .background(Color(0x99000000), CircleShape),
          ) {
            Icon(Icons.Default.Lock, contentDescription = "فك القفل", tint = Color(0xFFE5B95C))
          }
        }
      }
    }

    // Player HUD Controls
    if (showControls && !state.isTouchLocked && !isInPip) {
      // Top Bar
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .align(Alignment.TopCenter)
            .background(
              Brush.verticalGradient(listOf(Color(0xDD05070C), Color.Transparent))
            )
            .statusBarsPadding()
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onBack, modifier = Modifier.testTag("player_back_btn")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = state.currentTitle,
              style = MaterialTheme.typography.titleMedium,
              color = Color.White,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            val loopStart = state.loopStartMs
            val loopEnd = state.loopEndMs
            if (state.isAbLoopEnabled && loopStart != null && loopEnd != null) {
              LtrTechnicalText(
                text = "A-B: ${Formatters.formatDuration(loopStart)} → ${Formatters.formatDuration(loopEnd)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFE5B95C),
              )
            }
          }
        }

        Row {
          if (state.currentUri.isNotBlank() && !state.currentUri.contains("vault_play")) {
            IconButton(
              onClick = { onSendToEditor(state.currentUri, state.currentTitle) },
              modifier = Modifier.testTag("player_send_to_editor_btn"),
            ) {
              Icon(
                Icons.Default.MovieCreation,
                contentDescription = "فتح في المحرر",
                tint = Color.White,
              )
            }
          }
          IconButton(onClick = { viewModel.toggleAudioOnlyMode() }) {
            Icon(
              Icons.Default.Headphones,
              contentDescription = "وضع الصوت فقط",
              tint = if (state.isAudioOnlyMode) Color(0xFFE5B95C) else Color.White,
            )
          }
          IconButton(onClick = enterPipMode, modifier = Modifier.testTag("player_pip_btn")) {
            Icon(Icons.Default.PictureInPictureAlt, contentDescription = "نافذة عائمة", tint = Color.White)
          }
          IconButton(onClick = { viewModel.setKidsLock(true) }) {
            Icon(Icons.Default.ChildCare, contentDescription = "قفل الأطفال", tint = Color.White)
          }
          IconButton(onClick = { viewModel.toggleTouchLock() }) {
            Icon(Icons.Default.LockOpen, contentDescription = "قفل اللمس", tint = Color.White)
          }
        }
      }

      // Center Playback Controls
      Row(
        modifier = Modifier.align(Alignment.Center),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = {
            if (state.currentPlaylistIndex > 0) {
              viewModel.playPlaylistIndex(state.currentPlaylistIndex - 1)
            }
          }
        ) {
          Icon(Icons.Default.SkipPrevious, contentDescription = "السابق", tint = Color.White, modifier = Modifier.size(34.dp))
        }
        IconButton(onClick = { viewModel.seekRelative(-10_000L) }) {
          Icon(Icons.Default.Replay10, contentDescription = "تأخير 10 ثوانٍ", tint = Color.White, modifier = Modifier.size(34.dp))
        }
        Surface(
          color = MaterialTheme.colorScheme.primary,
          shape = CircleShape,
          modifier = Modifier.size(64.dp),
        ) {
          IconButton(
            onClick = { viewModel.togglePlayPause() },
            modifier = Modifier.fillMaxSize().testTag("player_play_pause_btn"),
          ) {
            Icon(
              imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
              contentDescription = "تشغيل أو إيقاف",
              tint = MaterialTheme.colorScheme.onPrimary,
              modifier = Modifier.size(36.dp),
            )
          }
        }
        IconButton(onClick = { viewModel.seekRelative(10_000L) }) {
          Icon(Icons.Default.Forward10, contentDescription = "تقديم 10 ثوانٍ", tint = Color.White, modifier = Modifier.size(34.dp))
        }
        IconButton(
          onClick = {
            if (state.currentPlaylistIndex + 1 < state.playlist.size) {
              viewModel.playPlaylistIndex(state.currentPlaylistIndex + 1)
            }
          }
        ) {
          Icon(Icons.Default.SkipNext, contentDescription = "التالي", tint = Color.White, modifier = Modifier.size(34.dp))
        }
      }

      // Bottom Scrubber, Thumbnail Preview, and Pro Action Strip
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .align(Alignment.BottomCenter)
            .background(
              Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE05070C)))
            )
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        // Timeline Scrubbing Thumbnail Preview Bubble
        state.scrubPreviewTimeMs?.let { previewTimeMs ->
          Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xDD111827)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            modifier = Modifier.align(Alignment.CenterHorizontally),
          ) {
            Column(
              modifier = Modifier.padding(6.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              state.scrubPreviewBitmap?.let { bmp ->
                Image(
                  bitmap = bmp.asImageBitmap(),
                  contentDescription = "معاينة اللقطة",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.size(width = 144.dp, height = 82.dp).clip(RoundedCornerShape(8.dp)),
                )
              }
              LtrTechnicalText(
                text = Formatters.formatDuration(previewTimeMs),
                color = Color.White,
              )
            }
          }
        }

        val duration = state.durationMs.coerceAtLeast(1L)
        val currentSliderVal =
          if (isDraggingSlider) sliderDragPosMs else state.positionMs.toFloat().coerceIn(0f, duration.toFloat())

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          LtrTechnicalText(
            text = Formatters.formatDuration(currentSliderVal.toLong()),
            color = Color.White,
          )
          Slider(
            value = currentSliderVal,
            onValueChange = { value ->
              isDraggingSlider = true
              sliderDragPosMs = value
              viewModel.updateScrubPreview(value.toLong())
            },
            onValueChangeFinished = {
              isDraggingSlider = false
              viewModel.seekTo(sliderDragPosMs.toLong())
              viewModel.updateScrubPreview(null)
            },
            valueRange = 0f..duration.toFloat(),
            colors =
              SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
              ),
            modifier = Modifier.weight(1f),
          )
          LtrTechnicalText(
            text = Formatters.formatDuration(state.durationMs),
            color = Color(0xFFCBD5E1),
          )
        }

        // Pro Feature Quick Strip
        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          FilterChip(
            selected = false,
            onClick = { viewModel.cycleAspectMode() },
            label = { Text(state.aspectMode.labelAr) },
            leadingIcon = { Icon(Icons.Default.AspectRatio, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = state.rotationDegrees != 0,
            onClick = { viewModel.rotateTemporarily() },
            label = { Text("تدوير") },
            leadingIcon = { Icon(Icons.Default.ScreenRotation, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = state.isFlippedHorizontally,
            onClick = { viewModel.toggleHorizontalFlip() },
            label = { Text("قلب") },
            leadingIcon = { Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = state.loopStartMs != null,
            onClick = {
              when {
                state.loopStartMs == null -> viewModel.setLoopPointA()
                state.loopEndMs == null -> viewModel.setLoopPointB()
                else -> viewModel.clearAbLoop()
              }
            },
            label = {
              Text(
                when {
                  state.loopStartMs == null -> "تعيين A"
                  state.loopEndMs == null -> "تعيين B"
                  else -> "إلغاء A-B"
                }
              )
            },
            leadingIcon = { Icon(Icons.Default.Repeat, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = state.isExportingClip,
            onClick = { viewModel.captureInstantClip(asGif = false) },
            label = { Text("قص 15ث") },
            leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = state.isExportingClip,
            onClick = { viewModel.captureInstantClip(asGif = true) },
            label = { Text("GIF") },
            leadingIcon = { Icon(Icons.Default.Gif, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = false,
            onClick = { showAudioSheet = true },
            label = { Text("الصوت/EQ") },
            leadingIcon = { Icon(Icons.Default.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = false,
            onClick = { showVisualSheet = true },
            label = { Text("الألوان") },
            leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = state.primarySubtitles.isNotEmpty(),
            onClick = { showTranscriptSheet = true },
            label = { Text("الترجمة") },
            leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = state.bookmarks.isNotEmpty(),
            onClick = { showBookmarksSheet = true },
            label = { Text("العلامات") },
            leadingIcon = { Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
          FilterChip(
            selected = false,
            onClick = { showPlaylistSheet = true },
            label = { Text("القائمة") },
            leadingIcon = { Icon(Icons.Default.PlaylistPlay, contentDescription = null, modifier = Modifier.size(16.dp)) },
          )
        }
      }
    }

    // Toast banner inside player
    state.playerToast?.let { toast ->
      LaunchedEffect(toast) {
        delay(2200L)
        viewModel.clearPlayerToast()
      }
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp),
      ) {
        Text(
          text = toast,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
      }
    }
  }

  if (showAudioSheet) {
    AudioAndDspSheet(
      state = state,
      eqState = eqState,
      skipSilence = skipSilence,
      sleepTimerSec = sleepTimerSec,
      onDismiss = { showAudioSheet = false },
      onSkipSilenceChange = viewModel::setSkipSilence,
      onNightDialogueChange = viewModel::setNightDialogueBoost,
      onLoudnessGainChange = viewModel::setLoudnessGainMb,
      onPresetSelected = viewModel::applyEqualizerPreset,
      onBandLevelChange = viewModel::setEqualizerBand,
      onSpeedChange = viewModel::setPlaybackSpeed,
      onSelectAudioTrack = viewModel::selectAudioTrack,
      onStartSleepTimer = viewModel::startSleepTimer,
      onCancelSleepTimer = viewModel::cancelSleepTimer,
    )
  }

  if (showVisualSheet) {
    VisualAndPaletteSheet(
      state = state,
      onDismiss = { showVisualSheet = false },
      onToggleAmbient = viewModel::toggleAmbientLighting,
      onToggleEyeComfort = viewModel::toggleEyeComfort,
      onColorChange = viewModel::setColorAdjustments,
      onToggleEyedropper = viewModel::toggleEyedropper,
      onRefreshPalette = {
        if (state.currentUri.isNotBlank()) {
          viewModel.refreshAmbientPaletteAt(state.currentUri.toUri(), state.positionMs)
        }
      },
    )
  }

  if (showTranscriptSheet) {
    InteractiveTranscriptSheet(
      state = state,
      onDismiss = { showTranscriptSheet = false },
      onLoadPrimarySubtitle = {
        primarySubLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*"))
      },
      onLoadSecondarySubtitle = {
        secondarySubLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*"))
      },
      onAdjustSync = viewModel::adjustSubtitleSync,
      onSearchChange = viewModel::updateSubtitleSearch,
      onToggleStudyMode = viewModel::toggleStudyMode,
      onStudyRepeatChange = viewModel::setStudyRepeatCount,
      onJumpToCue = { ms -> viewModel.seekTo(ms) },
    )
  }

  if (showBookmarksSheet) {
    BookmarksAndClipsSheet(
      state = state,
      onDismiss = { showBookmarksSheet = false },
      onAddBookmark = viewModel::addBookmarkAtCurrentPosition,
      onJumpToPosition = { pos -> viewModel.seekTo(pos) },
      onExportBookmarkClip = { pos ->
        val start = (pos - 7_500L).coerceAtLeast(0L)
        val end = pos + 7_500L
        viewModel.captureInstantClip(asGif = false, customRange = start to end)
      },
      onExportAbLoopClip = { asGif -> viewModel.captureInstantClip(asGif = asGif) },
      onDeleteBookmark = viewModel::deleteBookmark,
    )
  }

  if (showPlaylistSheet) {
    PlaylistSheet(
      state = state,
      onDismiss = { showPlaylistSheet = false },
      onSelectIndex = viewModel::playPlaylistIndex,
    )
  }
}

private fun Modifier.clickableNoRippleCompat(onClick: () -> Unit): Modifier =
  pointerInput(Unit) { detectTapGestures(onTap = { onClick() }) }

private fun Context.findActivity(): Activity? {
  var current = this
  while (current is ContextWrapper) {
    if (current is Activity) return current
    current = current.baseContext
  }
  return null
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
private fun buildPipRemoteActions(context: Context, isPlaying: Boolean): List<RemoteAction> {
  fun makeAction(cmd: Int, iconRes: Int, title: String): RemoteAction {
    val intent =
      Intent(ACTION_PIP_CONTROL).apply {
        setPackage(context.packageName)
        putExtra(EXTRA_PIP_CMD, cmd)
      }
    val pi =
      PendingIntent.getBroadcast(
        context,
        cmd,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    return RemoteAction(
      AndroidIcon.createWithResource(context, iconRes),
      title,
      title,
      pi,
    )
  }

  return listOf(
    makeAction(PIP_CMD_REWIND, android.R.drawable.ic_media_rew, "تأخير 10ث"),
    makeAction(
      PIP_CMD_PLAY_PAUSE,
      if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
      if (isPlaying) "إيقاف" else "تشغيل",
    ),
    makeAction(PIP_CMD_FORWARD, android.R.drawable.ic_media_ff, "تقديم 10ث"),
  )
}

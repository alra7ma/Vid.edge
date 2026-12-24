package com.example.ui.screens

import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.AudioManager
import android.os.Build
import android.util.Rational
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.domain.util.Formatters
import com.example.ui.viewmodel.PlayerAspectMode
import com.example.ui.viewmodel.ProPlayerViewModel
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(UnstableApi::class)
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
    val window = context.findPlayerActivity()?.window
    if (isVaultPlayback) {
      window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    onDispose {
      if (isVaultPlayback) {
        window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
      }
    }
  }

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
      context.findPlayerActivity()?.let { activity ->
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
      context.findPlayerActivity()?.isInPictureInPictureMode == true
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

    if (state.isAudioOnlyMode) {
      ProPlayerAudioOnlyView(
        title = state.currentTitle,
        isTouchLocked = state.isTouchLocked,
        onTap = { showControls = !showControls },
      )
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
                    val activity = context.findPlayerActivity()
                    val lp = activity?.window?.attributes
                    if (lp != null) {
                      val current = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                      val next = (current + deltaPercent).coerceIn(0.05f, 1f)
                      lp.screenBrightness = next
                      activity.window.attributes = lp
                      gestureFeedback = "السطوع: ${Formatters.formatPercent((next * 100).toInt())}"
                    }
                  } else {
                    val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val maxVol = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val curVol = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (kotlin.math.abs(dragAmount.y) > 16f) {
                      val step = if (dragAmount.y < 0) 1 else -1
                      val nextVol = (curVol + step).coerceIn(0, maxVol)
                      audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                      gestureFeedback = "الصوت: ${Formatters.formatPercent((nextVol * 100) / maxVol)}"
                    }
                  }
                }
              }
            },
      )
    }

    if (state.eyeComfortEnabled && !state.isAudioOnlyMode) {
      Box(modifier = Modifier.fillMaxSize().background(Color(0x28FF9800)))
    }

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

    if (state.isTouchLocked && !isInPip) {
      ProPlayerTouchLockOverlay(
        isKidsLocked = state.isKidsLocked,
        isHoldingKidsUnlock = isHoldingKidsUnlock,
        kidsUnlockProgress = kidsUnlockProgress,
        scope = scope,
        onGestureFeedback = { gestureFeedback = it },
        onHoldingChange = { isHoldingKidsUnlock = it },
        onProgressChange = { kidsUnlockProgress = it },
        onUnlockKids = { viewModel.setKidsLock(false) },
        onUnlockTouch = { viewModel.toggleTouchLock() },
      )
    }

    if (showControls && !state.isTouchLocked && !isInPip) {
      ProPlayerTopHudBar(
        state = state,
        onBack = onBack,
        onSendToEditor = onSendToEditor,
        onToggleAudioOnly = { viewModel.toggleAudioOnlyMode() },
        onEnterPip = enterPipMode,
        onEnableKidsLock = { viewModel.setKidsLock(true) },
        onToggleTouchLock = { viewModel.toggleTouchLock() },
        modifier = Modifier.align(Alignment.TopCenter),
      )

      ProPlayerCenterControls(
        state = state,
        viewModel = viewModel,
        modifier = Modifier.align(Alignment.Center),
      )

      ProPlayerBottomControls(
        state = state,
        viewModel = viewModel,
        isDraggingSlider = isDraggingSlider,
        sliderDragPosMs = sliderDragPosMs,
        onSliderValueChange = { value ->
          isDraggingSlider = true
          sliderDragPosMs = value
          viewModel.updateScrubPreview(value.toLong())
        },
        onSliderFinished = {
          isDraggingSlider = false
          viewModel.seekTo(sliderDragPosMs.toLong())
          viewModel.updateScrubPreview(null)
        },
        onOpenAudioSheet = { showAudioSheet = true },
        onOpenVisualSheet = { showVisualSheet = true },
        onOpenTranscriptSheet = { showTranscriptSheet = true },
        onOpenBookmarksSheet = { showBookmarksSheet = true },
        onOpenPlaylistSheet = { showPlaylistSheet = true },
        modifier = Modifier.align(Alignment.BottomCenter),
      )
    }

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

  ProPlayerSheetsHost(
    state = state,
    eqState = eqState,
    skipSilence = skipSilence,
    sleepTimerSec = sleepTimerSec,
    showAudioSheet = showAudioSheet,
    showVisualSheet = showVisualSheet,
    showTranscriptSheet = showTranscriptSheet,
    showBookmarksSheet = showBookmarksSheet,
    showPlaylistSheet = showPlaylistSheet,
    onDismissAudio = { showAudioSheet = false },
    onDismissVisual = { showVisualSheet = false },
    onDismissTranscript = { showTranscriptSheet = false },
    onDismissBookmarks = { showBookmarksSheet = false },
    onDismissPlaylist = { showPlaylistSheet = false },
    onLoadPrimarySubtitle = {
      primarySubLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*"))
    },
    onLoadSecondarySubtitle = {
      secondarySubLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*"))
    },
    viewModel = viewModel,
  )
}

package com.example.ui.screens

import android.app.Activity
import android.app.PendingIntent
import android.app.RemoteAction
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.example.ui.viewmodel.ProPlayerUiState
import com.example.ui.viewmodel.ProPlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val ACTION_PIP_CONTROL = "com.aistudio.videhatak.PIP_CONTROL"
internal const val EXTRA_PIP_CMD = "pip_cmd"
internal const val PIP_CMD_REWIND = 1
internal const val PIP_CMD_PLAY_PAUSE = 2
internal const val PIP_CMD_FORWARD = 3

@Composable
internal fun ProPlayerAudioOnlyView(
  title: String,
  isTouchLocked: Boolean,
  onTap: () -> Unit,
) {
  Box(
    modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { if (!isTouchLocked) onTap() }) },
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
        text = title,
        style = MaterialTheme.typography.bodyMedium,
        color = Color(0xFFCBD5E1),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
internal fun ProPlayerTouchLockOverlay(
  isKidsLocked: Boolean,
  isHoldingKidsUnlock: Boolean,
  kidsUnlockProgress: Float,
  scope: CoroutineScope,
  onGestureFeedback: (String) -> Unit,
  onHoldingChange: (Boolean) -> Unit,
  onProgressChange: (Float) -> Unit,
  onUnlockKids: () -> Unit,
  onUnlockTouch: () -> Unit,
) {
  Box(
    modifier =
      Modifier.fillMaxSize().pointerInput(Unit) {
        detectTapGestures(onTap = { onGestureFeedback(if (isKidsLocked) "اضغط مطولاً لفك قفل الأطفال" else "الشاشة مقفلة") })
      }
  ) {
    if (isKidsLocked) {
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
                  onHoldingChange(true)
                  val job =
                    scope.launch {
                      for (step in 1..20) {
                        delay(95L)
                        onProgressChange(step / 20f)
                      }
                      onUnlockKids()
                      onHoldingChange(false)
                      onProgressChange(0f)
                    }
                  tryAwaitRelease()
                  job.cancel()
                  onHoldingChange(false)
                  onProgressChange(0f)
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
        onClick = onUnlockTouch,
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

@Composable
internal fun ProPlayerSheetsHost(
  state: ProPlayerUiState,
  eqState: com.example.player.EqualizerState,
  skipSilence: Boolean,
  sleepTimerSec: Int?,
  showAudioSheet: Boolean,
  showVisualSheet: Boolean,
  showTranscriptSheet: Boolean,
  showBookmarksSheet: Boolean,
  showPlaylistSheet: Boolean,
  onDismissAudio: () -> Unit,
  onDismissVisual: () -> Unit,
  onDismissTranscript: () -> Unit,
  onDismissBookmarks: () -> Unit,
  onDismissPlaylist: () -> Unit,
  onLoadPrimarySubtitle: () -> Unit,
  onLoadSecondarySubtitle: () -> Unit,
  viewModel: ProPlayerViewModel,
) {
  if (showAudioSheet) {
    AudioAndDspSheet(
      state = state,
      eqState = eqState,
      skipSilence = skipSilence,
      sleepTimerSec = sleepTimerSec,
      onDismiss = onDismissAudio,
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
      onDismiss = onDismissVisual,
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
      onDismiss = onDismissTranscript,
      onLoadPrimarySubtitle = onLoadPrimarySubtitle,
      onLoadSecondarySubtitle = onLoadSecondarySubtitle,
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
      onDismiss = onDismissBookmarks,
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
      onDismiss = onDismissPlaylist,
      onSelectIndex = viewModel::playPlaylistIndex,
    )
  }
}

internal fun Context.findPlayerActivity(): Activity? {
  var current = this
  while (current is ContextWrapper) {
    if (current is Activity) return current
    current = current.baseContext
  }
  return null
}

@RequiresApi(Build.VERSION_CODES.O)
internal fun buildPipRemoteActions(context: Context, isPlaying: Boolean): List<RemoteAction> {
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

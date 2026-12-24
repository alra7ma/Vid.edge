package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MovieCreation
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.viewmodel.ProPlayerUiState
import com.example.ui.viewmodel.ProPlayerViewModel

@Composable
internal fun ProPlayerTopHudBar(
  state: ProPlayerUiState,
  onBack: () -> Unit,
  onSendToEditor: (String, String) -> Unit,
  onToggleAudioOnly: () -> Unit,
  onEnterPip: () -> Unit,
  onEnableKidsLock: () -> Unit,
  onToggleTouchLock: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .background(Brush.verticalGradient(listOf(Color(0xDD05070C), Color.Transparent)))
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
          Icon(Icons.Default.MovieCreation, contentDescription = "فتح في المحرر", tint = Color.White)
        }
      }
      IconButton(onClick = onToggleAudioOnly) {
        Icon(
          Icons.Default.Headphones,
          contentDescription = "وضع الصوت فقط",
          tint = if (state.isAudioOnlyMode) Color(0xFFE5B95C) else Color.White,
        )
      }
      IconButton(onClick = onEnterPip, modifier = Modifier.testTag("player_pip_btn")) {
        Icon(Icons.Default.PictureInPictureAlt, contentDescription = "نافذة عائمة", tint = Color.White)
      }
      IconButton(onClick = onEnableKidsLock) {
        Icon(Icons.Default.ChildCare, contentDescription = "قفل الأطفال", tint = Color.White)
      }
      IconButton(onClick = onToggleTouchLock) {
        Icon(Icons.Default.LockOpen, contentDescription = "قفل اللمس", tint = Color.White)
      }
    }
  }
}

@Composable
internal fun ProPlayerCenterControls(
  state: ProPlayerUiState,
  viewModel: ProPlayerViewModel,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier,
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProPlayerBottomControls(
  state: ProPlayerUiState,
  viewModel: ProPlayerViewModel,
  isDraggingSlider: Boolean,
  sliderDragPosMs: Float,
  onSliderValueChange: (Float) -> Unit,
  onSliderFinished: () -> Unit,
  onOpenAudioSheet: () -> Unit,
  onOpenVisualSheet: () -> Unit,
  onOpenTranscriptSheet: () -> Unit,
  onOpenBookmarksSheet: () -> Unit,
  onOpenPlaylistSheet: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE05070C))))
        .navigationBarsPadding()
        .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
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
          LtrTechnicalText(text = Formatters.formatDuration(previewTimeMs), color = Color.White)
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
      LtrTechnicalText(text = Formatters.formatDuration(currentSliderVal.toLong()), color = Color.White)
      Slider(
        value = currentSliderVal,
        onValueChange = onSliderValueChange,
        onValueChangeFinished = onSliderFinished,
        valueRange = 0f..duration.toFloat(),
        colors =
          SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
          ),
        modifier = Modifier.weight(1f),
      )
      LtrTechnicalText(text = Formatters.formatDuration(state.durationMs), color = Color(0xFFCBD5E1))
    }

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
        onClick = onOpenAudioSheet,
        label = { Text("الصوت/EQ") },
        leadingIcon = { Icon(Icons.Default.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp)) },
      )
      FilterChip(
        selected = false,
        onClick = onOpenVisualSheet,
        label = { Text("الألوان") },
        leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp)) },
      )
      FilterChip(
        selected = state.primarySubtitles.isNotEmpty(),
        onClick = onOpenTranscriptSheet,
        label = { Text("الترجمة") },
        leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp)) },
      )
      FilterChip(
        selected = state.bookmarks.isNotEmpty(),
        onClick = onOpenBookmarksSheet,
        label = { Text("العلامات") },
        leadingIcon = { Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(16.dp)) },
      )
      FilterChip(
        selected = false,
        onClick = onOpenPlaylistSheet,
        label = { Text("القائمة") },
        leadingIcon = { Icon(Icons.Default.PlaylistPlay, contentDescription = null, modifier = Modifier.size(16.dp)) },
      )
    }
  }
}

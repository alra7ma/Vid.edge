package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.player.SubtitleParserAndStudyEngine
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.ProPlayerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InteractiveTranscriptSheet(
  state: ProPlayerUiState,
  onDismiss: () -> Unit,
  onLoadPrimarySubtitle: () -> Unit,
  onLoadSecondarySubtitle: () -> Unit,
  onAdjustSync: (Long) -> Unit,
  onSearchChange: (String) -> Unit,
  onToggleStudyMode: () -> Unit,
  onStudyRepeatChange: (Int) -> Unit,
  onJumpToCue: (Long) -> Unit,
) {
  val filteredCues =
    remember(state.primarySubtitles, state.subtitleSearchQuery) {
      SubtitleParserAndStudyEngine.searchCues(state.primarySubtitles, state.subtitleSearchQuery)
    }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text("الترجمة المزدوجة والمذاكرة التفاعلية", style = MaterialTheme.typography.headlineSmall)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(onClick = onLoadPrimarySubtitle, modifier = Modifier.weight(1f)) {
          Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("ترجمة أساسية", maxLines = 1)
        }
        OutlinedButton(onClick = onLoadSecondarySubtitle, modifier = Modifier.weight(1f)) {
          Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("ترجمة ثانوية", maxLines = 1)
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          "مزامنة التوقيت: ${Formatters.wrapLtr("${state.subtitleSyncOffsetMs} ms")}",
          style = MaterialTheme.typography.labelLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          OutlinedButton(onClick = { onAdjustSync(-500L) }) { LtrTechnicalText("-0.5s") }
          OutlinedButton(onClick = { onAdjustSync(500L) }) { LtrTechnicalText("+0.5s") }
        }
      }

      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Icon(Icons.Default.School, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text("وضع المذاكرة (تكرار كل جملة ${state.studyRepeatCount}×)", style = MaterialTheme.typography.titleSmall)
            }
            Switch(checked = state.studyModeEnabled, onCheckedChange = { onToggleStudyMode() })
          }
          if (state.studyModeEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              listOf(2, 3, 4).forEach { count ->
                FilterChip(
                  selected = state.studyRepeatCount == count,
                  onClick = { onStudyRepeatChange(count) },
                  label = { LtrTechnicalText("${count}x") },
                )
              }
            }
          }
        }
      }

      OutlinedTextField(
        value = state.subtitleSearchQuery,
        onValueChange = onSearchChange,
        label = { Text("بحث داخل نص الترجمة") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      if (filteredCues.isEmpty()) {
        Text(
          text = "حمّل ملف .SRT أو .VTT لعرض النص التفاعلي والقفز بالضغط على أي جملة.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 16.dp),
        )
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          items(filteredCues, key = { it.index }) { cue ->
            val isActive = state.activePrimaryCue?.index == cue.index
            Surface(
              color =
                if (isActive) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
              shape = RoundedCornerShape(10.dp),
              modifier =
                Modifier.fillMaxWidth().clickable {
                  onJumpToCue((cue.startMs + state.subtitleSyncOffsetMs).coerceAtLeast(0L))
                },
            ) {
              Row(
                modifier = Modifier.padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                TechnicalBadge(
                  text = SubtitleParserAndStudyEngine.formatCueTimestamp(cue.startMs),
                )
                Text(
                  text = cue.text,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
      }
      Spacer(Modifier.height(12.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksAndClipsSheet(
  state: ProPlayerUiState,
  onDismiss: () -> Unit,
  onAddBookmark: (String) -> Unit,
  onJumpToPosition: (Long) -> Unit,
  onExportBookmarkClip: (Long) -> Unit,
  onExportAbLoopClip: (Boolean) -> Unit,
  onDeleteBookmark: (Long) -> Unit,
) {
  var note by remember { mutableStateOf("") }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("العلامات المرجعية ومقاطع المراجعة (A-B)", style = MaterialTheme.typography.headlineSmall)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = note,
          onValueChange = { note = it },
          label = { Text("ملاحظة عند ${Formatters.formatDuration(state.positionMs)}") },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        Button(
          onClick = {
            onAddBookmark(note)
            note = ""
          }
        ) {
          Icon(Icons.Default.BookmarkAdd, contentDescription = "حفظ علامة")
        }
      }

      if (state.loopStartMs != null && state.loopEndMs != null) {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              "نطاق A-B محدد: ${Formatters.formatDuration(state.loopStartMs)} → ${Formatters.formatDuration(state.loopEndMs)}",
              style = MaterialTheme.typography.titleSmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(onClick = { onExportAbLoopClip(false) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("تصدير MP4 للمراجعة", maxLines = 1)
              }
              OutlinedButton(onClick = { onExportAbLoopClip(true) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Gif, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("تصدير GIF", maxLines = 1)
              }
            }
          }
        }
      }

      if (state.bookmarks.isEmpty()) {
        Text(
          text = "لا توجد إشارات مرجعية لهذا الفيديو بعد.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(state.bookmarks, key = { it.id }) { bm ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f).clickable { onJumpToPosition(bm.positionMs) }) {
                  TechnicalBadge(text = Formatters.formatDuration(bm.positionMs))
                  Spacer(Modifier.height(4.dp))
                  Text(bm.note, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                }
                Row {
                  IconButton(onClick = { onExportBookmarkClip(bm.positionMs) }) {
                    Icon(
                      Icons.Default.ContentCut,
                      contentDescription = "تصدير 15 ثانية حول العلامة",
                      tint = MaterialTheme.colorScheme.primary,
                    )
                  }
                  IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                    Icon(
                      Icons.Default.DeleteOutline,
                      contentDescription = "حذف العلامة",
                      tint = MaterialTheme.colorScheme.error,
                    )
                  }
                }
              }
            }
          }
        }
      }
      Spacer(Modifier.height(12.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistSheet(
  state: ProPlayerUiState,
  onDismiss: () -> Unit,
  onSelectIndex: (Int) -> Unit,
) {
  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text("قائمة التشغيل الذكية المتواصلة", style = MaterialTheme.typography.headlineSmall)
      LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        itemsIndexed(state.playlist) { idx, asset ->
          val active = idx == state.currentPlaylistIndex
          Surface(
            color =
              if (active) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(12.dp),
            modifier =
              Modifier.fillMaxWidth().clickable {
                onSelectIndex(idx)
                onDismiss()
              },
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = asset.displayName,
                  style = MaterialTheme.typography.titleSmall,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                LtrTechnicalText(
                  text = "${asset.resolutionLabel} · ${Formatters.formatDuration(asset.durationMs)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Icon(
                imageVector = if (active) Icons.Default.Check else Icons.Default.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.editor.AudioSyncResult
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import kotlin.math.roundToInt

internal fun LazyListScope.audioSyncTabItems(
  project: TimelineProjectState,
  isAnalyzing: Boolean,
  lastSyncResult: AudioSyncResult?,
  onSynchronizeClipAudio: (String) -> Unit,
) {
  item {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFF34D399))
          Text("مزامنة الكاميرات والمايك الخارجي (PCM Cross-Correlation)", style = MaterialTheme.typography.titleSmall)
        }
        Text(
          "يستخرج الغلاف الصوتي عبر MediaCodec ويحسب الترابط التلقائي لتوحيد وقت البداية مع المسار الرئيسي.",
          style = MaterialTheme.typography.bodySmall,
          color = Color(0xFF94A3B8),
        )
        lastSyncResult?.let { res ->
          TechnicalBadge(
            text = "آخر مزامنة: إزاحة ${res.offsetMs}ms · ثقة ${(res.confidence * 100).roundToInt()}%",
            containerColor = Color(0xFF0A3829),
            contentColor = Color(0xFF34D399),
          )
        }
      }
    }
  }

  val secondaryClips = project.clips.filter { it.trackType != TrackType.MAIN_VIDEO }
  if (secondaryClips.isEmpty()) {
    item {
      Text(
        "أضف كاميرا ثانية على المسار V2 أو مايكروفون خارجي على A1 لإجراء المزامنة التلقائية.",
        color = Color(0xFF94A3B8),
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  } else {
    items(secondaryClips, key = { it.id }) { secClip ->
      Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(secClip.displayName, fontWeight = FontWeight.Bold)
            Text(
              "${secClip.trackType.labelAr} · يبدأ: ${Formatters.formatDuration(secClip.timelineStartMs)}",
              style = MaterialTheme.typography.labelSmall,
              color = Color(0xFF94A3B8),
            )
          }
          Button(
            onClick = { onSynchronizeClipAudio(secClip.id) },
            enabled = !isAnalyzing,
            modifier = Modifier.testTag("sync_clip_audio_btn"),
          ) {
            Text("مزامنة الآن")
          }
        }
      }
    }
  }
}

internal fun LazyListScope.youtubeChaptersTabItems(
  project: TimelineProjectState,
  playheadMs: Long,
  newChapterTitle: String,
  onNewChapterTitleChange: (String) -> Unit,
  youtubeChaptersText: String,
  clipboard: ClipboardManager,
  onAddChapterAtPlayhead: (String) -> Unit,
  onRemoveChapter: (String) -> Unit,
  onToggleChapterBar: (Boolean) -> Unit,
) {
  item {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Bookmarks, contentDescription = null, tint = Color(0xFFE5B95C))
            Text("شريط تقدم الفصول داخل الفيديو", style = MaterialTheme.typography.titleSmall)
          }
          Switch(
            checked = project.chapterProgressBar.enabled,
            onCheckedChange = onToggleChapterBar,
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(
            value = newChapterTitle,
            onValueChange = onNewChapterTitleChange,
            label = { Text("عنوان الفصل عند ${Formatters.formatDuration(playheadMs)}") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("chapter_title_input"),
          )
          Button(
            onClick = {
              onAddChapterAtPlayhead(newChapterTitle.ifBlank { "فصل ${project.chapters.size + 1}" })
              onNewChapterTitleChange("")
            },
            modifier = Modifier.testTag("add_chapter_btn"),
          ) {
            Text("إضافة")
          }
        }
      }
    }
  }

  items(project.chapters, key = { it.id }) { ch ->
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column {
          Text(ch.title, fontWeight = FontWeight.Bold)
          LtrTechnicalText(
            text = Formatters.formatDuration(ch.startMs),
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFE5B95C),
          )
        }
        IconButton(onClick = { onRemoveChapter(ch.id) }) {
          Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الفصل", tint = Color(0xFFFB7185))
        }
      }
    }
  }

  if (youtubeChaptersText.isNotBlank()) {
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
        border = BorderStroke(1.dp, Color(0xFFE5B95C).copy(alpha = 0.4f)),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("صيغة فصول يوتيوب الجاهزة (00:00 العنوان)", fontWeight = FontWeight.Bold, color = Color(0xFFE5B95C))
            OutlinedButton(
              onClick = { clipboard.setText(AnnotatedString(youtubeChaptersText)) },
              modifier = Modifier.testTag("copy_youtube_chapters_btn"),
            ) {
              Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("نسخ")
            }
          }
          LtrTechnicalText(
            text = youtubeChaptersText,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFCBD5E1),
            useMonospace = true,
          )
        }
      }
    }
  }
}

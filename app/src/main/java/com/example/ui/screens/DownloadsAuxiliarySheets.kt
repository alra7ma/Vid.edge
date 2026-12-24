package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.domain.model.AppSettings
import com.example.domain.util.Formatters
import com.example.download.ExtractedMediaDetails
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtractedDetailsCard(
  details: ExtractedMediaDetails,
  defaultEditorReady: Boolean,
  onStartDownload: (
    formatId: String,
    qualityLabel: String,
    isAudioOnly: Boolean,
    audioFormat: String,
    editorReadyMode: Boolean,
    downloadAllSubtitles: Boolean,
    splitChapters: Boolean,
    clipRangeSpec: String,
  ) -> Unit,
  onSubscribePlaylist: () -> Unit,
  onSelectDescriptionUrl: (String) -> Unit,
) {
  val clipboardManager = LocalClipboardManager.current
  var selectedFormat by remember(details) { mutableStateOf(details.formats.firstOrNull()) }
  var isAudioOnly by remember(details) { mutableStateOf(selectedFormat?.isAudioOnly == true) }
  var audioFormat by remember { mutableStateOf("M4A") }
  var editorReadyMode by remember(details) { mutableStateOf(defaultEditorReady) }
  var downloadAllSubtitles by remember { mutableStateOf(details.subtitleTracks.isNotEmpty()) }
  var splitChapters by remember { mutableStateOf(false) }
  var clipRangeSpec by remember { mutableStateOf("") }
  var showDescLinks by remember { mutableStateOf(false) }

  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (details.thumbnailUrl.isNotBlank()) {
          AsyncImage(
            model = details.thumbnailUrl,
            contentDescription = details.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(88.dp, 62.dp).clip(RoundedCornerShape(10.dp)),
          )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = details.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TechnicalBadge(text = details.platform)
            if (details.durationSec > 0L) {
              TechnicalBadge(text = Formatters.formatDuration(details.durationSec * 1000L))
            }
            if (details.isPlaylist) {
              TechnicalBadge(
                text = "قائمة (${details.playlistEntries.size})",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              )
            }
          }
          if (details.uploader.isNotBlank()) {
            Text(
              details.uploader,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      if (details.expandedUrl != details.originalUrl) {
        Surface(
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
          shape = RoundedCornerShape(10.dp),
        ) {
          Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Text(
              "تم فك الرابط المختصر إلى:",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.secondary,
            )
            LtrTechnicalText(
              text = details.expandedUrl,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      // Options Switches: Editor-Ready + Audio-Only + Batch Subtitles
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(Icons.Default.MovieCreation, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Column {
              Text("صيغة جاهزة للمونتاج (H.264 + AAC)", style = MaterialTheme.typography.labelLarge)
              Text(
                "تتجنب بطء VP9 و AV1 على الخط الزمني",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Switch(checked = editorReadyMode, onCheckedChange = { editorReadyMode = it })
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
            Column {
              Text("تحميل الصوت فقط (توفير البيانات)", style = MaterialTheme.typography.labelLarge)
              Text(
                "M4A / MP3 / Opus أو استخراج بعد التنزيل",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Switch(checked = isAudioOnly, onCheckedChange = { isAudioOnly = it })
        }

        if (isAudioOnly) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("M4A", "MP3", "OPUS").forEach { fmt ->
              FilterChip(
                selected = audioFormat == fmt,
                onClick = { audioFormat = fmt },
                label = { LtrTechnicalText(fmt) },
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(Icons.Default.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
            Column {
              Text(
                "تحميل كل لغات الترجمة (${details.subtitleTracks.size})",
                style = MaterialTheme.typography.labelLarge,
              )
              Text(
                "تحويل تلقائي من VTT إلى SRT نظيف",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Switch(checked = downloadAllSubtitles, onCheckedChange = { downloadAllSubtitles = it })
        }
      }

      // Format picker
      if (!isAudioOnly && details.formats.isNotEmpty()) {
        Text("اختر الجودة والصيغة", style = MaterialTheme.typography.labelLarge)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          details.formats.take(8).forEach { fmt ->
            FilterChip(
              selected = selectedFormat?.formatId == fmt.formatId && selectedFormat?.label == fmt.label,
              onClick = { selectedFormat = fmt },
              leadingIcon = {
                if (fmt.isEditorReady) {
                  Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = "جاهز للمونتاج",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                  )
                }
              },
              label = {
                LtrTechnicalText(
                  text =
                    if (fmt.sizeBytes > 0L) "${fmt.label} · ${Formatters.formatBytes(fmt.sizeBytes)}"
                    else fmt.label,
                  style = MaterialTheme.typography.labelSmall,
                )
              },
            )
          }
        }
      }

      // Clip Range + Chapters
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        OutlinedTextField(
          value = clipRangeSpec,
          onValueChange = { clipRangeSpec = it },
          label = { Text("نطاق مقطع زمني محدد (اختياري مثال: 00:30-01:45)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      if (details.chapters.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("الفصول المستخرجة (${details.chapters.size})", style = MaterialTheme.typography.labelLarge)
            FilterChip(
              selected = splitChapters,
              onClick = { splitChapters = !splitChapters },
              label = { Text("تقسيم كل الفصول") },
            )
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            details.chapters.forEach { ch ->
              FilterChip(
                selected = clipRangeSpec == ch.rangeSpec,
                onClick = { clipRangeSpec = ch.rangeSpec },
                label = {
                  Text(
                    "${ch.title} (${Formatters.wrapLtr(ch.rangeSpec)})",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                },
              )
            }
          }
        }
      }

      // Description Link Extractor
      if (details.descriptionLinks.isNotEmpty()) {
        OutlinedButton(
          onClick = { showDescLinks = !showDescLinks },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("استخراج الروابط من الوصف (${details.descriptionLinks.size})")
        }
        if (showDescLinks) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            details.descriptionLinks.forEach { link ->
              Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  LtrTechnicalText(
                    text = link,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                  )
                  IconButton(onClick = { clipboardManager.setText(AnnotatedString(link)) }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "نسخ", modifier = Modifier.size(16.dp))
                  }
                  IconButton(onClick = { onSelectDescriptionUrl(link) }) {
                    Icon(Icons.Default.Download, contentDescription = "تحليل", modifier = Modifier.size(16.dp))
                  }
                }
              }
            }
          }
        }
      }

      // Action buttons
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = {
            onStartDownload(
              selectedFormat?.formatId.orEmpty(),
              selectedFormat?.resolution ?: "1080p",
              isAudioOnly,
              audioFormat,
              editorReadyMode,
              downloadAllSubtitles,
              splitChapters,
              clipRangeSpec,
            )
          },
          modifier = Modifier.weight(1f).testTag("start_extracted_download_btn"),
        ) {
          Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(
            if (details.isPlaylist) "تنزيل القائمة مرقمة (${details.playlistEntries.size})"
            else if (clipRangeSpec.isNotBlank()) "تنزيل المقطع المحدد"
            else if (isAudioOnly) "تنزيل الصوت ($audioFormat)"
            else "بدء التنزيل الآن",
          )
        }
        if (details.isPlaylist || details.uploader.isNotBlank()) {
          OutlinedButton(onClick = onSubscribePlaylist) {
            Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("متابعة")
          }
        }
      }
    }
  }
}


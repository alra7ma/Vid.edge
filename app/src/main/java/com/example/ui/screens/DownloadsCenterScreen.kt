package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.DownloadsUiState

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DownloadsCenterScreen(
  state: DownloadsUiState,
  onUrlChange: (String) -> Unit,
  onExtractMetadata: (String) -> Unit,
  onStartExtractedDownload: (
    formatId: String,
    qualityLabel: String,
    isAudioOnly: Boolean,
    audioFormat: String,
    editorReadyMode: Boolean,
    downloadAllSubtitles: Boolean,
    splitChapters: Boolean,
    clipRangeSpec: String,
  ) -> Unit,
  onImportBatchTxt: (Uri) -> Unit,
  onOpenSmartBrowser: (String) -> Unit,
  onStartLiveRecording: (url: String, title: String) -> Unit,
  onStopLiveRecording: () -> Unit,
  onCancelDownload: (DownloadRecordEntity) -> Unit,
  onRetryDownload: (DownloadRecordEntity) -> Unit,
  onDeleteDownload: (Long) -> Unit,
  onPlayDownloadedFile: (uri: String, title: String) -> Unit,
  onEditDownloadedFile: (uri: String, title: String) -> Unit = { _, _ -> },
  onDeleteClipboardItem: (Long) -> Unit,
  onClearClipboardHistory: () -> Unit,
  onSubscribeCurrentPlaylist: () -> Unit,
  onAddSubscription: (url: String, title: String, autoDownload: Boolean) -> Unit,
  onToggleSubscriptionAuto: (PlaylistSubscriptionEntity) -> Unit,
  onCheckSubscriptionNow: (PlaylistSubscriptionEntity) -> Unit,
  onDeleteSubscription: (Long) -> Unit,
  onSaveNetworkSettings: (
    wifiOnly: Boolean,
    editorReadyDefault: Boolean,
    maxConcurrent: Int,
    speedLimitKbps: Int,
    proxyHost: String,
    proxyPort: Int,
    dnsOverHttps: Boolean,
    userAgent: String,
    referer: String,
    filenameTemplate: String,
    organizeByFolderMode: String,
    scheduleEnabled: Boolean,
    scheduleHour: Int,
    scheduleMinute: Int,
  ) -> Unit,
  modifier: Modifier = Modifier,
) {
  val clipboardManager = LocalClipboardManager.current
  var selectedTab by rememberSaveable { mutableIntStateOf(0) }
  var showLiveDialog by rememberSaveable { mutableStateOf(false) }

  val txtBatchLauncher =
    rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onImportBatchTxt(uri)
    }

  val tabTitles = listOf("رابط وتحليل", "الطابور (${state.downloads.size})", "المتابعة", "الشبكة")

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(modifier = Modifier.fillMaxSize().widthIn(max = 760.dp)) {
      PrimaryTabRow(selectedTabIndex = selectedTab) {
        tabTitles.forEachIndexed { idx, title ->
          Tab(
            selected = selectedTab == idx,
            onClick = { selectedTab = idx },
            text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.testTag("downloads_tab_$idx"),
          )
        }
      }

      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        when (selectedTab) {
          0 -> {
            item {
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Text("منظومة التحميل الفائقة (yt-dlp + DASH + HLS)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                      value = state.urlInput,
                      onValueChange = onUrlChange,
                      label = { Text("أدخل أو الصق رابط الفيديو / القائمة / HLS / RTSP") },
                      placeholder = { Text("https://...") },
                      singleLine = true,
                      modifier = Modifier.fillMaxWidth().testTag("download_url_input"),
                    )
                  }
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    OutlinedButton(
                      onClick = {
                        val pasted = clipboardManager.getText()?.text.orEmpty().trim()
                        if (pasted.isNotEmpty()) {
                          onUrlChange(pasted)
                          onExtractMetadata(pasted)
                        }
                      },
                      modifier = Modifier.weight(1f).testTag("paste_clipboard_btn"),
                    ) {
                      Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("لصق وتحليل", maxLines = 1)
                    }
                    Button(
                      onClick = { onExtractMetadata(state.urlInput) },
                      enabled = !state.isExtracting,
                      modifier = Modifier.weight(1f).testTag("fetch_metadata_btn"),
                    ) {
                      if (state.isExtracting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                      } else {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                      }
                      Spacer(Modifier.width(4.dp))
                      Text(if (state.isExtracting) "جاري التحليل..." else "جلب التفاصيل", maxLines = 1)
                    }
                  }

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    OutlinedButton(
                      onClick = { onOpenSmartBrowser(state.urlInput) },
                      modifier = Modifier.weight(1f).testTag("open_sniffer_browser_btn"),
                    ) {
                      Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("المتصفح القانص", maxLines = 1)
                    }
                    OutlinedButton(
                      onClick = { txtBatchLauncher.launch(arrayOf("text/plain")) },
                      modifier = Modifier.weight(1f).testTag("import_txt_batch_btn"),
                    ) {
                      Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("دفعة .txt", maxLines = 1)
                    }
                  }

                  OutlinedButton(
                    onClick = { showLiveDialog = true },
                    modifier = Modifier.fillMaxWidth().testTag("open_live_recorder_btn"),
                  ) {
                    Icon(
                      Icons.Default.FiberManualRecord,
                      contentDescription = null,
                      tint = Color(0xFFEF4444),
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("مسجل البث المباشر (Live HLS / RTSP Stream Recorder)")
                  }
                }
              }
            }

            if (state.liveRecordingActive) {
              item {
                Card(
                  colors = CardDefaults.cardColors(containerColor = Color(0x33EF4444)),
                  border = BorderStroke(1.dp, Color(0xFFEF4444)),
                ) {
                  Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Text("جاري تسجيل البث المباشر...", style = MaterialTheme.typography.titleMedium, color = Color(0xFFFCA5A5))
                    LtrTechnicalText(state.liveRecordingUrl, style = MaterialTheme.typography.bodySmall)
                    LtrTechnicalText(state.liveRecordingLog, style = MaterialTheme.typography.labelSmall)
                    Button(
                      onClick = onStopLiveRecording,
                      colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                      Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(6.dp))
                      Text("إيقاف وحفظ البث كـ MP4")
                    }
                  }
                }
              }
            }

            if (state.extractedDetails != null) {
              item {
                ExtractedDetailsCard(
                  details = state.extractedDetails,
                  defaultEditorReady = state.settings.editorReadyFormatDefault,
                  onStartDownload = onStartExtractedDownload,
                  onSubscribePlaylist = onSubscribeCurrentPlaylist,
                  onSelectDescriptionUrl = { link ->
                    onUrlChange(link)
                    onExtractMetadata(link)
                  },
                )
              }
            }

            if (state.clipboardHistory.isNotEmpty()) {
              item {
                SectionHeader(
                  title = "سجل الروابط المنسوخة والمقتنصة",
                  subtitle = "اضغط على أي رابط لإعادة تحليله أو تنزيله",
                  actionLabel = "مسح السجل",
                  onActionClick = onClearClipboardHistory,
                )
              }
              items(state.clipboardHistory, key = { it.id }) { item ->
                Surface(
                  color = MaterialTheme.colorScheme.surfaceContainerLow,
                  shape = RoundedCornerShape(12.dp),
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(item.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                      LtrTechnicalText(item.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { onExtractMetadata(item.url) }) { Text("تحليل") }
                    IconButton(onClick = { onDeleteClipboardItem(item.id) }) {
                      Icon(Icons.Default.DeleteOutline, contentDescription = "حذف", modifier = Modifier.size(18.dp))
                    }
                  }
                }
              }
            }
          }

          1 -> {
            if (state.downloads.isEmpty()) {
              item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                  Text(
                    "طابور التنزيلات فارغ. الصق رابطاً أو استخدم المتصفح القانص لبدء التحميل في الخلفية.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                  )
                }
              }
            } else {
              items(state.downloads, key = { it.id }) { dl ->
                DownloadQueueRecordCard(
                  record = dl,
                  onCancel = { onCancelDownload(dl) },
                  onRetry = { onRetryDownload(dl) },
                  onDelete = { onDeleteDownload(dl.id) },
                  onPlay = { uri -> onPlayDownloadedFile(uri, dl.title) },
                  onEdit = { uri -> onEditDownloadedFile(uri, dl.title) },
                )
              }
            }
          }

          2 -> {
            item {
              PlaylistSubscriptionsTab(
                subscriptions = state.subscriptions,
                isChecking = state.isCheckingSubscriptions,
                onAddSubscription = onAddSubscription,
                onToggleAutoDownload = onToggleSubscriptionAuto,
                onCheckNow = onCheckSubscriptionNow,
                onDelete = onDeleteSubscription,
              )
            }
          }

          3 -> {
            item {
              DownloadNetworkSettingsTab(
                settings = state.settings,
                onSaveSettings = onSaveNetworkSettings,
              )
            }
          }
        }
      }
    }
  }

  if (showLiveDialog) {
    var liveUrl by remember { mutableStateOf(state.urlInput) }
    var liveTitle by remember { mutableStateOf("تسجيل بث مباشر") }
    AlertDialog(
      onDismissRequest = { showLiveDialog = false },
      title = { Text("مسجل البث المباشر (HLS / RTSP)") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
              value = liveUrl,
              onValueChange = { liveUrl = it },
              label = { Text("رابط البث (.m3u8 أو rtsp://)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          OutlinedTextField(
            value = liveTitle,
            onValueChange = { liveTitle = it },
            label = { Text("اسم التسجيل") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onStartLiveRecording(liveUrl, liveTitle)
            showLiveDialog = false
          }
        ) {
          Text("بدء التسجيل")
        }
      },
      dismissButton = { TextButton(onClick = { showLiveDialog = false }) { Text("إلغاء") } },
    )
  }
}

@Composable
private fun DownloadQueueRecordCard(
  record: DownloadRecordEntity,
  onCancel: () -> Unit,
  onRetry: () -> Unit,
  onDelete: () -> Unit,
  onPlay: (String) -> Unit,
  onEdit: (String) -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = record.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TechnicalBadge(text = record.platform)
            TechnicalBadge(text = "${record.qualityLabel} · ${record.format}")
            if (record.editorReadyMode) {
              TechnicalBadge(text = "H.264 Ready")
            }
          }
        }
        TechnicalBadge(
          text =
            when (record.status) {
              "DOWNLOADING" -> "${record.progressPercent}%"
              "MUXING" -> "دمج DASH"
              "COMPLETED" -> "مكتمل"
              "FAILED" -> "فشل"
              "CANCELLED" -> "ملغى"
              else -> "في الانتظار"
            },
          containerColor =
            when (record.status) {
              "COMPLETED" -> MaterialTheme.colorScheme.secondaryContainer
              "FAILED" -> MaterialTheme.colorScheme.errorContainer
              else -> MaterialTheme.colorScheme.primaryContainer
            },
          contentColor =
            when (record.status) {
              "COMPLETED" -> MaterialTheme.colorScheme.onSecondaryContainer
              "FAILED" -> MaterialTheme.colorScheme.onErrorContainer
              else -> MaterialTheme.colorScheme.onPrimaryContainer
            },
        )
      }

      if (record.status == "DOWNLOADING" || record.status == "MUXING" || record.status == "QUEUED") {
        LinearProgressIndicator(
          progress = { (record.progressPercent.coerceIn(0, 100)) / 100f },
          modifier = Modifier.fillMaxWidth().height(5.dp),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          LtrTechnicalText(
            text =
              "${Formatters.formatBytes(record.bytesDownloaded)} / ${
                if (record.totalBytes > 0L) Formatters.formatBytes(record.totalBytes) else "—"
              }",
            style = MaterialTheme.typography.labelSmall,
          )
          if (record.speedBytesPerSec > 0L) {
            LtrTechnicalText(
              text = "${Formatters.formatBytes(record.speedBytesPerSec)}/s",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }

      if (record.errorMessage.isNotBlank()) {
        Text(
          text = record.errorMessage,
          style = MaterialTheme.typography.bodySmall,
          color =
            if (record.status == "COMPLETED") MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.error,
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (record.status == "DOWNLOADING" || record.status == "QUEUED" || record.status == "MUXING") {
          OutlinedButton(onClick = onCancel) {
            Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إيقاف")
          }
        }
        if (record.status == "FAILED" || record.status == "CANCELLED") {
          OutlinedButton(onClick = onRetry) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إعادة")
          }
        }
        val uri = record.outputUri
        if (record.status == "COMPLETED" && !uri.isNullOrBlank()) {
          Button(onClick = { onPlay(uri) }) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("تشغيل")
          }
          OutlinedButton(
            onClick = { onEdit(uri) },
            modifier = Modifier.testTag("download_edit_btn_${record.id}"),
          ) {
            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("للمحرر")
          }
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onDelete) {
          Icon(Icons.Default.DeleteOutline, contentDescription = "حذف السجل", tint = MaterialTheme.colorScheme.error)
        }
      }
    }
  }
}

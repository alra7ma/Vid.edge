package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.domain.util.Formatters
import com.example.editor.AudioSyncResult
import com.example.editor.EditorSubtitleCue
import com.example.editor.SubtitleBurnInConfig
import com.example.editor.SubtitleEditorEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorSubtitlesAndSyncSheet(
  project: TimelineProjectState,
  playheadMs: Long,
  isAnalyzing: Boolean,
  lastSyncResult: AudioSyncResult?,
  youtubeChaptersText: String,
  onImportSrt: (Uri) -> Unit,
  onExportSrt: (Uri) -> Unit,
  onAddSubtitleAtPlayhead: (String) -> Unit,
  onUpdateSubtitleCue: (EditorSubtitleCue) -> Unit,
  onDeleteSubtitleCue: (String) -> Unit,
  onAutoBreakLines: () -> Unit,
  onFixOverlaps: () -> Unit,
  onUpdateSubtitleStyle: ((SubtitleBurnInConfig) -> SubtitleBurnInConfig) -> Unit,
  onSynchronizeClipAudio: (String) -> Unit,
  onAddChapterAtPlayhead: (String) -> Unit,
  onRemoveChapter: (String) -> Unit,
  onToggleChapterBar: (Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var tabIdx by remember { mutableIntStateOf(0) }

  var newCueText by remember { mutableStateOf("") }
  var newChapterTitle by remember { mutableStateOf("") }
  var isListening by remember { mutableStateOf(false) }
  var speechHint by remember { mutableStateOf("") }
  var hasRecordPerm by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    )
  }

  val speechRecognizer = remember {
    if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context)
    else null
  }

  DisposableEffect(Unit) {
    onDispose {
      runCatching { speechRecognizer?.destroy() }
    }
  }

  fun startArabicSpeechDictation() {
    val rec = speechRecognizer
    if (rec == null) {
      speechHint = "خدمة التعرف الصوتي غير متوفرة على هذا الجهاز"
      return
    }
    rec.setRecognitionListener(
      object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
          isListening = true
          speechHint = "تحدث الآن باللغة العربية..."
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
          isListening = false
        }
        override fun onError(error: Int) {
          isListening = false
          speechHint = "تعذّر التقاط الصوت (رمز $error)"
        }
        override fun onResults(results: Bundle?) {
          isListening = false
          val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
          if (spoken.isNotEmpty()) {
            onAddSubtitleAtPlayhead(spoken)
            speechHint = "تمت إضافة: $spoken"
          }
        }
        override fun onPartialResults(partialResults: Bundle?) {
          val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
          if (partial.isNotBlank()) speechHint = partial
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
      }
    )
    val intent =
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      }
    runCatching { rec.startListening(intent) }.onFailure {
      isListening = false
      speechHint = "تعذّر بدء الميكروفون"
    }
  }

  val recordPermLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasRecordPerm = granted
      if (granted) startArabicSpeechDictation()
      else speechHint = "يرجى منح إذن الميكروفون لاستخدام الإملاء الصوتي للترجمة"
    }

  val srtImporter =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onImportSrt(uri)
    }
  val srtExporter =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
      if (uri != null) onExportSrt(uri)
    }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = Color(0xFF0F172A),
    contentColor = Color.White,
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column {
          Text("الترجمة SRT، المزامنة الصوتية، والفصول", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
          Text("حرق الترجمة، تلوين الكاريوكي، Cross-Correlation، وفصول يوتيوب", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
        }
        TextButton(onClick = onDismiss) { Text("تم") }
      }

      if (isAnalyzing) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
      }

      TabRow(selectedTabIndex = tabIdx, containerColor = Color(0xFF111827), contentColor = Color(0xFFE5B95C)) {
        Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("الترجمة SRT") })
        Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("مزامنة الصوت") })
        Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("فصول يوتيوب") })
      }

      LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().height(440.dp),
      ) {
        when (tabIdx) {
          0 -> {
            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                      onClick = { srtImporter.launch(arrayOf("application/x-subrip", "text/plain", "*/*")) },
                      modifier = Modifier.weight(1f),
                    ) {
                      Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("استيراد SRT")
                    }
                    OutlinedButton(
                      onClick = { srtExporter.launch("${project.title.ifBlank { "subtitles" }}.srt") },
                      modifier = Modifier.weight(1f),
                    ) {
                      Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("تصدير SRT")
                    }
                  }

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text("حرق الترجمة داخل الفيديو (Burn-in)")
                    Switch(
                      checked = project.subtitleStyle.burnInEnabled,
                      onCheckedChange = { enabled -> onUpdateSubtitleStyle { it.copy(burnInEnabled = enabled) } },
                    )
                  }
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text("تلوين الكلمات بالوقت (Karaoke Highlight)")
                    Switch(
                      checked = project.subtitleStyle.karaokeWordHighlight,
                      onCheckedChange = { k -> onUpdateSubtitleStyle { it.copy(karaokeWordHighlight = k) } },
                    )
                  }

                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onAutoBreakLines, modifier = Modifier.weight(1f).testTag("srt_autobreak_btn")) {
                      Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("تقسيم السطور")
                    }
                    OutlinedButton(onClick = onFixOverlaps, modifier = Modifier.weight(1f).testTag("srt_fix_overlap_btn")) {
                      Text("إصلاح التداخل")
                    }
                  }
                }
              }
            }

            item {
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172033))) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                      value = newCueText,
                      onValueChange = { newCueText = it },
                      label = { Text("جملة ترجمة جديدة عند ${Formatters.formatDuration(playheadMs)}") },
                      modifier = Modifier.weight(1f).testTag("srt_cue_input"),
                    )
                    Button(
                      onClick = {
                        if (newCueText.isNotBlank()) {
                          onAddSubtitleAtPlayhead(newCueText)
                          newCueText = ""
                        }
                      },
                      modifier = Modifier.testTag("srt_add_cue_btn"),
                    ) {
                      Icon(Icons.Default.Add, contentDescription = "إضافة جملة")
                    }
                  }

                  Button(
                    onClick = {
                      if (isListening) {
                        runCatching { speechRecognizer?.stopListening() }
                        isListening = false
                      } else if (hasRecordPerm) {
                        startArabicSpeechDictation()
                      } else {
                        recordPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                      }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = if (isListening) Color(0xFFFB7185) else MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.fillMaxWidth().testTag("srt_speech_dictation_btn"),
                  ) {
                    Icon(if (isListening) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isListening) "إيقاف الإملاء الصوتي" else "إملاء الترجمة بالعربية (SpeechRecognizer)")
                  }
                  if (speechHint.isNotBlank()) {
                    Text(speechHint, style = MaterialTheme.typography.labelSmall, color = Color(0xFFE5B95C))
                  }
                }
              }
            }

            items(project.subtitles, key = { it.id }) { cue ->
              Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    LtrTechnicalText(
                      text = "${SubtitleEditorEngine.formatSrtTime(cue.startMs)} → ${SubtitleEditorEngine.formatSrtTime(cue.endMs)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = Color(0xFF38BDF8),
                    )
                    IconButton(onClick = { onDeleteSubtitleCue(cue.id) }, modifier = Modifier.size(48.dp)) {
                      Icon(Icons.Default.DeleteOutline, contentDescription = "حذف السطر", tint = Color(0xFFFB7185), modifier = Modifier.size(20.dp))
                    }
                  }
                  OutlinedTextField(
                    value = cue.text,
                    onValueChange = { onUpdateSubtitleCue(cue.copy(text = it)) },
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }
            }
          }

          1 -> {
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
                      Text("${secClip.trackType.labelAr} · يبدأ: ${Formatters.formatDuration(secClip.timelineStartMs)}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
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

          2 -> {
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
                      onValueChange = { newChapterTitle = it },
                      label = { Text("عنوان الفصل عند ${Formatters.formatDuration(playheadMs)}") },
                      singleLine = true,
                      modifier = Modifier.weight(1f).testTag("chapter_title_input"),
                    )
                    Button(
                      onClick = {
                        onAddChapterAtPlayhead(newChapterTitle.ifBlank { "فصل ${project.chapters.size + 1}" })
                        newChapterTitle = ""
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
        }
      }
    }
  }
}

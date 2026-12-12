package com.example.ui.screens

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.CaptureStudioUiState
import com.example.ui.viewmodel.CaptureStudioViewModel

@Composable
fun TeleprompterScriptsPanel(
  viewModel: CaptureStudioViewModel,
  state: CaptureStudioUiState,
  activeScript: TeleprompterScriptEntity?,
  activeScene: TeleprompterSceneEntity?,
  onMergeAndSendToEditor: () -> Unit,
) {
  val context = LocalContext.current
  var showNewScriptDialog by remember { mutableStateOf(false) }
  var showSceneDialog by remember { mutableStateOf<TeleprompterSceneEntity?>(null) }
  var creatingNewScene by remember { mutableStateOf(false) }

  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("السكريبتات والمشاهد (Multi-Take Room)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        TextButton(onClick = { showNewScriptDialog = true }, modifier = Modifier.testTag("new_script_button")) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("سكريبت جديد")
        }
      }

      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(state.scripts, key = { it.id }) { sc ->
          FilterChip(
            selected = sc.id == state.selectedScriptId,
            onClick = { viewModel.selectScript(sc.id) },
            label = { Text(sc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon =
              if (state.scripts.size > 1) {
                {
                  IconButton(
                    onClick = { viewModel.deleteScript(sc.id) },
                    modifier = Modifier.minimumInteractiveComponentSize().size(28.dp),
                  ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "حذف السكريبت", modifier = Modifier.size(16.dp))
                  }
                }
              } else null,
          )
        }
      }

      if (activeScript != null) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("مشاهد السكريبت (${state.scenes.size})", style = MaterialTheme.typography.labelLarge)
          OutlinedButton(
            onClick = {
              creatingNewScene = true
              showSceneDialog = TeleprompterSceneEntity(scriptId = activeScript.id, sceneOrder = state.scenes.size + 1, heading = "المشهد ${state.scenes.size + 1}", bodyText = "")
            },
            modifier = Modifier.testTag("add_scene_button"),
          ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("مشهد")
          }
        }

        state.scenes.forEach { scene ->
          val isSelected = scene.id == activeScene?.id
          Card(
            colors =
              CardDefaults.cardColors(
                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
              ),
            border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
            onClick = { viewModel.selectScene(scene.id) },
          ) {
            Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Text("${scene.sceneOrder}. ${scene.heading}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                  if (scene.takeCount > 0) {
                    TechnicalBadge(text = "لقطات: ${scene.takeCount}")
                  }
                }
                Text(scene.bodyText, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
              }
              IconButton(onClick = {
                creatingNewScene = false
                showSceneDialog = scene
              }) {
                Icon(Icons.Default.Edit, contentDescription = "تعديل وإملاء صوتي")
              }
              if (state.scenes.size > 1) {
                IconButton(onClick = { viewModel.deleteScene(scene.id) }) {
                  Icon(Icons.Default.DeleteOutline, contentDescription = "حذف المشهد", tint = MaterialTheme.colorScheme.error)
                }
              }
            }
          }
        }

        val recordedCount = state.scenes.count { it.recordedTakeUri.isNotBlank() }
        Button(
          onClick = onMergeAndSendToEditor,
          enabled = recordedCount > 0 && !state.isBusy,
          modifier = Modifier.fillMaxWidth().testTag("merge_scenes_to_editor_button"),
        ) {
          Icon(Icons.Default.Merge, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text("دمج المشاهد المصورة ($recordedCount/${state.scenes.size}) وإرسال للمحرر")
        }
      }
    }
  }

  if (showNewScriptDialog) {
    var title by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showNewScriptDialog = false },
      title = { Text("سكريبت تلقين جديد") },
      text = {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("عنوان السكريبت") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        Button(onClick = {
          viewModel.createScript(title)
          showNewScriptDialog = false
        }) { Text("إنشاء") }
      },
      dismissButton = {
        TextButton(onClick = { showNewScriptDialog = false }) { Text("إلغاء") }
      },
    )
  }

  showSceneDialog?.let { editing ->
    var heading by remember(editing) { mutableStateOf(editing.heading) }
    var body by remember(editing) { mutableStateOf(editing.bodyText) }
    var dictating by remember { mutableStateOf(false) }

    val recognizer = remember(context) {
      if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    DisposableEffect(recognizer) {
      onDispose { runCatching { recognizer?.destroy() } }
    }

    AlertDialog(
      onDismissRequest = { showSceneDialog = null },
      title = { Text(if (creatingNewScene) "إضافة مشهد + إملاء عربي" else "تعديل المشهد + إملاء عربي") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = heading,
            onValueChange = { heading = it },
            label = { Text("عنوان المشهد") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = body,
            onValueChange = { body = it },
            label = { Text("نص التلقين") },
            minLines = 4,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedButton(
            onClick = {
              if (recognizer == null) {
                viewModel.setStatusMessage("الإملاء الصوتي غير متوفر على هذا الجهاز")
                return@OutlinedButton
              }
              recognizer.setRecognitionListener(
                object : RecognitionListener {
                  override fun onReadyForSpeech(params: Bundle?) { dictating = true }
                  override fun onBeginningOfSpeech() {}
                  override fun onRmsChanged(rmsdB: Float) {}
                  override fun onBufferReceived(buffer: ByteArray?) {}
                  override fun onEndOfSpeech() { dictating = false }
                  override fun onError(error: Int) {
                    dictating = false
                    viewModel.setStatusMessage("تعذر التقاط الإملاء الصوتي ($error)")
                  }
                  override fun onResults(results: Bundle?) {
                    dictating = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!spoken.isNullOrBlank()) {
                      body = if (body.isBlank()) spoken else "$body $spoken"
                    }
                  }
                  override fun onPartialResults(partialResults: Bundle?) {}
                  override fun onEvent(eventType: Int, params: Bundle?) {}
                }
              )
              val intent =
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                  putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                  putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                }
              recognizer.startListening(intent)
            },
            modifier = Modifier.fillMaxWidth().testTag("arabic_dictation_button"),
          ) {
            Icon(Icons.Default.Mic, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(if (dictating) "جاري الاستماع بالعربية..." else "إملاء صوتي بالعربي")
          }
        }
      },
      confirmButton = {
        Button(onClick = {
          if (creatingNewScene) {
            viewModel.addScene(editing.scriptId, heading, body, editing.estimatedSeconds)
          } else {
            viewModel.updateScene(editing.copy(heading = heading, bodyText = body))
          }
          showSceneDialog = null
        }) { Text("حفظ") }
      },
      dismissButton = {
        TextButton(onClick = { showSceneDialog = null }) { Text("إلغاء") }
      },
    )
  }
}

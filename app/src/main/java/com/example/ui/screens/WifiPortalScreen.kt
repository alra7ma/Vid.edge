package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.ConnectivityAndTasksUiState

@Composable
fun WifiPortalScreen(
  state: ConnectivityAndTasksUiState,
  onToggleServer: () -> Unit,
  onAddRemoteDownload: (url: String, title: String, quality: String) -> Unit,
  onRemoveDownload: (Long) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var urlInput by remember { mutableStateOf("") }
  var titleInput by remember { mutableStateOf("") }
  var qualityInput by remember { mutableStateOf("1080p") }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
      onToggleServer()
    }

  val startOrStopWithPermission: () -> Unit = {
    if (!state.wifiStatus.isRunning && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      } else {
        onToggleServer()
      }
    } else {
      onToggleServer()
    }
  }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
          }
          SectionHeader(
            title = "بوابة النقل والربط اللاسلكي",
            subtitle = "خادم Wi-Fi محلي + QR Code + إرسال روابط التحميل من الكمبيوتر",
            modifier = Modifier.weight(1f),
          )
        }
      }

      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border =
            BorderStroke(
              1.dp,
              if (state.wifiStatus.isRunning) MaterialTheme.colorScheme.tertiary
              else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
            ),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector =
                    if (state.wifiStatus.isRunning) Icons.Default.Wifi else Icons.Default.WifiOff,
                  contentDescription = null,
                  tint =
                    if (state.wifiStatus.isRunning) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text =
                    if (state.wifiStatus.isRunning) "البوابة اللاسلكية نشطة"
                    else "البوابة متوقفة",
                  style = MaterialTheme.typography.titleMedium,
                )
              }
              TechnicalBadge(
                text =
                  if (state.wifiStatus.isRunning) "PORT ${state.wifiStatus.port}"
                  else "OFFLINE",
              )
            }

            if (state.wifiStatus.isRunning) {
              state.qrBitmap?.let { qr ->
                Box(
                  modifier =
                    Modifier.size(196.dp)
                      .clip(RoundedCornerShape(16.dp))
                      .background(Color.White)
                      .padding(10.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  Image(
                    bitmap = qr,
                    contentDescription = "رمز QR للبوابة اللاسلكية",
                    modifier = Modifier.fillMaxSize(),
                  )
                }
              }

              Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  val displayUrl = state.wifiStatus.portalAccessUrl.ifBlank { state.wifiStatus.serverUrl }
                  LtrTechnicalText(
                    text = displayUrl,
                    useMonospace = true,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                  )
                  IconButton(
                    onClick = {
                      val cm =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                      cm.setPrimaryClip(
                        ClipData.newPlainText("Videhatak WiFi URL", displayUrl)
                      )
                    }
                  ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "نسخ الرابط")
                  }
                }
              }

              Text(
                text =
                  "افتح الرابط على متصفح الكمبيوتر على نفس شبكة Wi-Fi لتنزيل الفيديوهات، رفع مقاطع جديدة للهاتف، أو إرسال روابط إلى طابور التنزيل عن بُعد.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Default.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                  text = "عند التشغيل سيظهر رمز QR ورابط مباشر مع إشعار خدمة أمامية مستمر.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }

            Button(
              onClick = startOrStopWithPermission,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor =
                    if (state.wifiStatus.isRunning) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                ),
              modifier = Modifier.fillMaxWidth().testTag("wifi_portal_toggle_btn"),
            ) {
              Text(
                if (state.wifiStatus.isRunning) "إيقاف البوابة اللاسلكية"
                else "تشغيل بوابة Wi-Fi + QR"
              )
            }
          }
        }
      }

      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
              Text("طابور التحميل عن بُعد (Remote Download Queue)", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedTextField(
              value = urlInput,
              onValueChange = { urlInput = it },
              label = { Text("رابط فيديو مباشر (http/https)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = titleInput,
              onValueChange = { titleInput = it },
              label = { Text("عنوان اختياري") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              listOf("4K", "1080p", "720p").forEach { q ->
                FilterChip(
                  selected = qualityInput == q,
                  onClick = { qualityInput = q },
                  label = { LtrTechnicalText(q) },
                )
              }
            }
            OutlinedButton(
              onClick = {
                onAddRemoteDownload(urlInput, titleInput, qualityInput)
                urlInput = ""
                titleInput = ""
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("إضافة إلى طابور التنزيل")
            }
          }
        }
      }

      if (state.downloadQueue.isNotEmpty()) {
        item {
          Text(
            "الروابط المنتظرة في الطابور (${state.downloadQueue.size})",
            style = MaterialTheme.typography.titleMedium,
          )
        }
        items(state.downloadQueue, key = { it.id }) { item ->
          Card(
            colors =
              CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.title,
                  style = MaterialTheme.typography.titleSmall,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                LtrTechnicalText(
                  text = "${item.qualityLabel} · ${item.platform} · ${item.sourceUrl}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Row(verticalAlignment = Alignment.CenterVertically) {
                TechnicalBadge(text = item.status)
                IconButton(onClick = { onRemoveDownload(item.id) }) {
                  Icon(Icons.Default.DeleteOutline, contentDescription = "حذف", tint = MaterialTheme.colorScheme.error)
                }
              }
            }
          }
        }
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }
}

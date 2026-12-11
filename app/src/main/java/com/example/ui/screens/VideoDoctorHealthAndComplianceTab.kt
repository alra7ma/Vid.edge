package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.util.Formatters
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.doctor.CheckSeverity
import com.example.editor.doctor.PlatformTarget
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import com.example.ui.viewmodel.VideoDoctorUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDoctorHealthAndComplianceTab(
  state: VideoDoctorUiState,
  onSelectPlatform: (PlatformTarget) -> Unit,
  onToggleSafeZone: () -> Unit,
  onRepairContainer: () -> Unit,
  onAutoFixPlatform: () -> Unit,
  onStripMetadata: () -> Unit,
) {
  val health = state.healthReport
  if (health == null) {
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(
          Icons.Default.VerifiedUser,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(36.dp),
        )
        Text("اختر فيديو من الأعلى لبدء الفحص الطبي وتوافق المنصات", style = MaterialTheme.typography.titleSmall)
      }
    }
    return
  }

  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    // 1. Media Inspector & Integrity Card
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("فاحص المواصفات وصحة الحاوية", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
          TechnicalBadge(
            text = if (health.isContainerHealthy) "حاوية سليمة" else "يحتاج إصلاح تغليف",
            containerColor =
              if (health.isContainerHealthy) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.errorContainer,
            contentColor =
              if (health.isContainerHealthy) MaterialTheme.colorScheme.onPrimaryContainer
              else MaterialTheme.colorScheme.onErrorContainer,
          )
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          TechnicalBadge("${health.containerFormat} • ${health.effectiveWidth}x${health.effectiveHeight}")
          TechnicalBadge("${health.fps.roundToInt()} FPS")
          TechnicalBadge(AutomationOutputStorage.formatClock(health.durationMs))
          TechnicalBadge(Formatters.formatBytes(health.sizeBytes))
          TechnicalBadge("${(health.totalBitrateBps / 1000L)} kbps")
        }

        LtrTechnicalText(
          text = "Video: ${health.videoCodecMime} | Audio: ${health.audioCodecMime.ifBlank { "None" }} (${health.audioSampleRateHz}Hz, ${health.audioChannelCount}ch)",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "موضع moov: ${health.moovPlacement.labelAr}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
        )

        health.integrityNotes.forEach { note ->
          Text("• $note", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (health.sha256Hex.isNotBlank()) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text("بصمة التكامل SHA-256", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
              LtrTechnicalText(
                text = health.sha256Hex,
                style = MaterialTheme.typography.labelSmall,
                useMonospace = true,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        if (health.metadataTags.isNotEmpty()) {
          HorizontalDivider()
          Text("البيانات الوصفية المكتشفة (${health.metadataTags.size})", style = MaterialTheme.typography.labelLarge)
          health.metadataTags.forEach { (k, v) ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              LtrTechnicalText(v, style = MaterialTheme.typography.bodySmall)
            }
          }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = onRepairContainer,
            enabled = !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_repair_container_btn"),
          ) {
            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إصلاح التغليف", maxLines = 1)
          }
          OutlinedButton(
            onClick = onStripMetadata,
            enabled = !state.isBusy,
            modifier = Modifier.weight(1f).testTag("doctor_strip_metadata_btn"),
          ) {
            Icon(Icons.Default.PrivacyTip, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("مسح البيانات الوصفية", maxLines = 1)
          }
        }
      }
    }

    // 2. Pre-Upload Platform Compliance Checker + Safe-Zone Preview
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مدقق توافق المنصات قبل النشر", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PlatformTarget.entries.forEach { platform ->
            FilterChip(
              selected = state.selectedPlatform == platform,
              onClick = { onSelectPlatform(platform) },
              label = { Text(platform.labelAr) },
              modifier = Modifier.testTag("doctor_platform_${platform.name.lowercase()}"),
            )
          }
        }

        val comp = state.complianceReport
        if (comp != null) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = if (comp.isReadyToUpload) "جاهز للنشر على ${comp.platform.labelAr}" else "توجد ملاحظات قبل النشر",
              style = MaterialTheme.typography.labelLarge,
              color = if (comp.isReadyToUpload) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            TechnicalBadge(text = "التوافق ${comp.scorePercent}%")
          }

          comp.checks.forEach { chk ->
            val (icon, tint) =
              when (chk.severity) {
                CheckSeverity.PASS -> Icons.Default.CheckCircle to MaterialTheme.colorScheme.primary
                CheckSeverity.WARN -> Icons.Default.Warning to MaterialTheme.colorScheme.tertiary
                CheckSeverity.FAIL -> Icons.Default.Error to MaterialTheme.colorScheme.error
              }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.Top,
            ) {
              Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(chk.titleAr, style = MaterialTheme.typography.labelLarge)
                Text(chk.detailsAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }

          Button(
            onClick = onAutoFixPlatform,
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth().testTag("doctor_autofix_platform_btn"),
          ) {
            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("إصلاح تلقائي للتوافق مع ${comp.platform.labelAr}")
          }

          HorizontalDivider()
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("معاينة مناطق الأمان (Safe-Zone Toggle)", style = MaterialTheme.typography.labelLarge)
              Text(comp.safeZoneHintAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
              checked = state.safeZoneOverlayEnabled,
              onCheckedChange = { onToggleSafeZone() },
              modifier = Modifier.testTag("doctor_safe_zone_switch"),
            )
          }

          val bmp = state.previewFrameBitmap
          if (bmp != null) {
            val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)
            val dangerTint = MaterialTheme.colorScheme.error.copy(alpha = 0.34f)
            val safeBorderColor = MaterialTheme.colorScheme.primary
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(12.dp)),
            ) {
              Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "معاينة مناطق الأمان",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
              if (state.safeZoneOverlayEnabled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                  val topH = size.height * comp.platform.topSafeFrac
                  val botH = size.height * comp.platform.bottomSafeFrac
                  val rightW = size.width * comp.platform.rightSafeFrac
                  // Top danger zone
                  drawRect(dangerTint, Offset.Zero, Size(size.width, topH))
                  // Bottom danger zone
                  drawRect(dangerTint, Offset(0f, size.height - botH), Size(size.width, botH))
                  // Right buttons strip
                  drawRect(dangerTint, Offset(size.width - rightW, topH), Size(rightW, size.height - topH - botH))
                  // Safe interior border
                  drawRect(
                    color = safeBorderColor,
                    topLeft = Offset(8f, topH),
                    size = Size((size.width - rightW - 8f).coerceAtLeast(10f), (size.height - topH - botH).coerceAtLeast(10f)),
                    style = Stroke(width = 3f),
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

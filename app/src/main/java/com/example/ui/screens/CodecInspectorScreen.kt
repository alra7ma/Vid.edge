package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.HardwareCodecInfo
import com.example.domain.util.Formatters
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.LuxuryKpiCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.TechnicalBadge
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodecInspectorScreen(
  codecs: List<HardwareCodecInfo>,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var modeFilter by remember { mutableIntStateOf(0) } // 0: All, 1: Decoders, 2: Encoders
  var hardwareOnly by remember { mutableStateOf(false) }

  val filteredCodecs =
    remember(codecs, modeFilter, hardwareOnly) {
      codecs.filter { codec ->
        val modeOk =
          when (modeFilter) {
            1 -> !codec.isEncoder
            2 -> codec.isEncoder
            else -> true
          }
        val hwOk = !hardwareOnly || codec.isHardwareAccelerated
        modeOk && hwOk
      }
    }

  val hwDecoders = codecs.count { it.isHardwareAccelerated && !it.isEncoder }
  val hwEncoders = codecs.count { it.isHardwareAccelerated && it.isEncoder }
  val av1Hardware = codecs.any { it.familyLabel == "AV1" && it.isHardwareAccelerated }
  val hevcHardware = codecs.any { it.familyLabel.startsWith("HEVC") && it.isHardwareAccelerated }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          SectionHeader(
            title = "فاحص قدرات الترميز بالعتاد",
            subtitle = "فحص فعلي عبر MediaCodecList لمعالجات H.264 و HEVC و AV1",
            modifier = Modifier.weight(1f),
          )
          IconButton(
            onClick = onRefresh,
            modifier = Modifier.testTag("codecs_refresh_btn"),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = "تحديث فحص العتاد")
          }
        }
      }

      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          LuxuryKpiCard(
            title = "فك تشفير بالعتاد",
            value = hwDecoders.toString(),
            icon = Icons.Default.Memory,
            accentColor = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f),
          )
          LuxuryKpiCard(
            title = "ترميز تصدير بالعتاد",
            value = hwEncoders.toString(),
            icon = Icons.Default.Speed,
            accentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
          )
        }
      }

      item {
        Card(
          colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text("ملخص جاهزية الهاتف للمونتاج والضغط", style = MaterialTheme.typography.titleSmall)
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              TechnicalBadge(
                text = if (hevcHardware) "HEVC HW Ready" else "HEVC SW Only",
                containerColor =
                  if (hevcHardware) MaterialTheme.colorScheme.tertiaryContainer
                  else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor =
                  if (hevcHardware) MaterialTheme.colorScheme.onTertiaryContainer
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
              TechnicalBadge(
                text = if (av1Hardware) "AV1 HW Ready" else "AV1 Software",
                containerColor =
                  if (av1Hardware) MaterialTheme.colorScheme.secondaryContainer
                  else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor =
                  if (av1Hardware) MaterialTheme.colorScheme.onSecondaryContainer
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
              val maxGlobalWidth = codecs.maxOfOrNull { it.maxWidth } ?: 0
              TechnicalBadge(
                text =
                  when {
                    maxGlobalWidth >= 7680 -> "MAX 8K"
                    maxGlobalWidth >= 3840 -> "MAX 4K"
                    maxGlobalWidth >= 1920 -> "MAX 1080p"
                    else -> "MAX SD"
                  },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              )
            }
          }
        }
      }

      item {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          FilterChip(
            selected = modeFilter == 0,
            onClick = { modeFilter = 0 },
            label = { Text("الكل (${codecs.size})") },
          )
          FilterChip(
            selected = modeFilter == 1,
            onClick = { modeFilter = 1 },
            label = { Text("فك التشفير") },
          )
          FilterChip(
            selected = modeFilter == 2,
            onClick = { modeFilter = 2 },
            label = { Text("الترميز (تصدير)") },
          )
          FilterChip(
            selected = hardwareOnly,
            onClick = { hardwareOnly = !hardwareOnly },
            label = { Text("العتاد الحقيقي فقط") },
          )
        }
      }

      items(filteredCodecs, key = { "${it.codecName}_${it.mimeType}_${it.isEncoder}" }) { codec ->
        CodecCapabilityCard(codec = codec)
      }

      item { Spacer(Modifier.height(16.dp)) }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodecCapabilityCard(codec: HardwareCodecInfo) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border =
      BorderStroke(
        1.dp,
        if (codec.isHardwareAccelerated) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
      ),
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
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            color =
              if (codec.isHardwareAccelerated) MaterialTheme.colorScheme.tertiaryContainer
              else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(10.dp),
          ) {
            LtrTechnicalText(
              text = codec.familyLabel,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color =
                if (codec.isHardwareAccelerated) MaterialTheme.colorScheme.onTertiaryContainer
                else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
          }
          TechnicalBadge(
            text = if (codec.isEncoder) "ENCODER" else "DECODER",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          )
        }

        TechnicalBadge(
          text = if (codec.isHardwareAccelerated) "عتاد حقيقي HW" else "برمجي SW",
          containerColor =
            if (codec.isHardwareAccelerated) MaterialTheme.colorScheme.tertiaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
          contentColor =
            if (codec.isHardwareAccelerated) MaterialTheme.colorScheme.onTertiaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      LtrTechnicalText(
        text = codec.codecName,
        useMonospace = true,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        TechnicalBadge(
          text = "${codec.maxResolutionTag} (${codec.maxWidth}×${codec.maxHeight})",
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        TechnicalBadge(text = "MAX ${codec.maxFrameRate} fps")
        if (codec.maxBitrateMbps > 0f) {
          TechnicalBadge(
            text = String.format(Locale.ENGLISH, "%.0f Mbps", codec.maxBitrateMbps)
          )
        }
        if (codec.supports10BitHdr) {
          TechnicalBadge(
            text = "10-bit HDR",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
          )
        }
      }
    }
  }
}

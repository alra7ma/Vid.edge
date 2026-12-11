package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.editor.BlendModeType
import com.example.editor.ChromaScreenPreset
import com.example.editor.ClipAttributes
import com.example.editor.ClipTransition
import com.example.editor.EasingCurve
import com.example.editor.GlslShaderType
import com.example.editor.PerspectiveWarpConfig
import com.example.editor.ProceduralBgType
import com.example.editor.ShapeMaskType
import com.example.editor.TimelineClip
import com.example.editor.TrackType
import com.example.editor.TransitionType
import com.example.editor.VideoScopeData
import com.example.ui.components.TechnicalBadge
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShadersFxSheet(
  clip: TimelineClip,
  onUpdateAttributes: ((ClipAttributes) -> ClipAttributes) -> Unit,
  onDismiss: () -> Unit,
) {
  val attr = clip.attributes
  val categories = remember { listOf("الكل", "حركة وعدسة", "عدسة وإضاءة", "تصحيح", "فني", "رؤية", "ريترو وأفلام") }
  var selectedCategory by remember { mutableStateOf("الكل") }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("مؤثرات OpenGL ES Shaders", style = MaterialTheme.typography.headlineSmall)
        TechnicalBadge(text = attr.shaderType.labelAr)
      }

      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        categories.forEach { cat ->
          FilterChip(
            selected = selectedCategory == cat,
            onClick = { selectedCategory = cat },
            label = { Text(cat) },
          )
        }
      }

      if (attr.shaderType != GlslShaderType.NONE) {
        Text("قوة المؤثر: ${(attr.shaderIntensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = attr.shaderIntensity,
          onValueChange = { inten -> onUpdateAttributes { it.copy(shaderIntensity = inten) } },
          valueRange = 0.05f..1.0f,
        )
      }

      val filtered =
        remember(selectedCategory) {
          GlslShaderType.entries.filter {
            selectedCategory == "الكل" || it == GlslShaderType.NONE || it.categoryAr.contains(selectedCategory)
          }
        }

      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        filtered.forEach { fx ->
          FilterChip(
            selected = attr.shaderType == fx,
            onClick = { onUpdateAttributes { it.copy(shaderType = fx) } },
            label = { Text(fx.labelAr) },
          )
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeyframesMasksAndChromaSheet(
  clip: TimelineClip,
  onAddKeyframe: (posX: Float, posY: Float, scale: Float, rotDeg: Float, opacity: Float, easing: EasingCurve) -> Unit,
  onRemoveKeyframe: (String) -> Unit,
  onUpdateAttributes: ((ClipAttributes) -> ClipAttributes) -> Unit,
  onDismiss: () -> Unit,
) {
  val attr = clip.attributes
  var tabIdx by remember { mutableIntStateOf(0) }

  var kfPosX by remember { mutableFloatStateOf(0f) }
  var kfPosY by remember { mutableFloatStateOf(0f) }
  var kfScale by remember { mutableFloatStateOf(1f) }
  var kfRot by remember { mutableFloatStateOf(0f) }
  var kfOpacity by remember { mutableFloatStateOf(1f) }
  var kfEasing by remember { mutableStateOf(EasingCurve.EASE_IN_OUT) }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("المفاتيح، الانتقالات، الكروما، والأقنعة", style = MaterialTheme.typography.headlineSmall)

      TabRow(selectedTabIndex = tabIdx) {
        Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("مفاتيح وانتقال") })
        Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("كروما ومنظور") })
        Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("قناع ومزج") })
      }

      when (tabIdx) {
        0 -> {
          Text("الانتقال عند دخول المقطع (Transition In)", style = MaterialTheme.typography.titleSmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TransitionType.entries.forEach { tType ->
              FilterChip(
                selected = attr.transitionIn.type == tType,
                onClick = {
                  onUpdateAttributes { it.copy(transitionIn = ClipTransition(tType, it.transitionIn.durationMs)) }
                },
                label = { Text(tType.labelAr) },
              )
            }
          }
          if (attr.transitionIn.type != TransitionType.NONE) {
            Text("مدة الانتقال: ${attr.transitionIn.durationMs}ms", style = MaterialTheme.typography.bodySmall)
            Slider(
              value = attr.transitionIn.durationMs.toFloat(),
              onValueChange = { d ->
                onUpdateAttributes { it.copy(transitionIn = it.transitionIn.copy(durationMs = d.toLong())) }
              },
              valueRange = 200f..2200f,
            )
          }

          HorizontalDivider()

          Text("محرك النقاط المفتاحية (Keyframes + Easing)", style = MaterialTheme.typography.titleSmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EasingCurve.entries.forEach { curve ->
              FilterChip(
                selected = kfEasing == curve,
                onClick = { kfEasing = curve },
                label = { Text(curve.labelAr) },
              )
            }
          }
          CompactSlider("الموضع الأفقي X (${String.format("%.2f", kfPosX)})", kfPosX, -0.8f..0.8f) { kfPosX = it }
          CompactSlider("الموضع الرأسي Y (${String.format("%.2f", kfPosY)})", kfPosY, -0.8f..0.8f) { kfPosY = it }
          CompactSlider("الحجم Scale (${String.format("%.2fx", kfScale)})", kfScale, 0.25f..2.2f) { kfScale = it }
          CompactSlider("الدوران (${kfRot.roundToInt()}°)", kfRot, -180f..180f) { kfRot = it }
          CompactSlider("الشفافية (${(kfOpacity * 100).roundToInt()}%)", kfOpacity, 0.05f..1.0f) { kfOpacity = it }

          Button(
            onClick = { onAddKeyframe(kfPosX, kfPosY, kfScale, kfRot, kfOpacity, kfEasing) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("إضافة Keyframe عند موضع المؤشر الحالي")
          }

          attr.transformKeyframes.forEach { kf ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "${(kf.timeFraction * 100).roundToInt()}% · ${kf.easing.labelAr} · ${String.format("%.1fx", kf.scale)}",
                  style = MaterialTheme.typography.bodySmall,
                )
                IconButton(onClick = { onRemoveKeyframe(kf.id) }) {
                  Icon(Icons.Default.DeleteOutline, contentDescription = "حذف النقطة", tint = MaterialTheme.colorScheme.error)
                }
              }
            }
          }
        }
        1 -> {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("إزالة الكروما (Chroma Key + Spill Suppression)", style = MaterialTheme.typography.titleSmall)
              Text("عزل الخلفية الخضراء/الزرقاء وتقليل انعكاس اللون على الحواف", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
              checked = attr.chromaKey.enabled,
              onCheckedChange = { en -> onUpdateAttributes { it.copy(chromaKey = it.chromaKey.copy(enabled = en)) } },
            )
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChromaScreenPreset.entries.forEach { preset ->
              FilterChip(
                selected = attr.chromaKey.preset == preset,
                onClick = {
                  onUpdateAttributes {
                    it.copy(
                      chromaKey =
                        it.chromaKey.copy(
                          enabled = true,
                          preset = preset,
                          keyR = preset.r,
                          keyG = preset.g,
                          keyB = preset.b,
                        )
                    )
                  }
                },
                label = { Text(preset.labelAr) },
              )
            }
          }
          if (attr.chromaKey.enabled) {
            CompactSlider("نطاق التشابه", attr.chromaKey.similarity, 0.1f..0.7f) { v ->
              onUpdateAttributes { it.copy(chromaKey = it.chromaKey.copy(similarity = v)) }
            }
            CompactSlider("تنعيم الحواف (Feather)", attr.chromaKey.edgeFeather, 0.02f..0.4f) { v ->
              onUpdateAttributes { it.copy(chromaKey = it.chromaKey.copy(edgeFeather = v)) }
            }
            CompactSlider("إزالة انعكاس اللون (Spill)", attr.chromaKey.spillSuppression, 0f..1f) { v ->
              onUpdateAttributes { it.copy(chromaKey = it.chromaKey.copy(spillSuppression = v)) }
            }
          }

          HorizontalDivider()

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("التشويه المنظوري بـ 4 زوايا (Keystone Warp)", style = MaterialTheme.typography.titleSmall)
            TextButton(
              onClick = { onUpdateAttributes { it.copy(perspectiveWarp = PerspectiveWarpConfig()) } }
            ) {
              Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
              Text("إعادة")
            }
          }
          FourCornerWarpPad(
            warp = attr.perspectiveWarp,
            onWarpChange = { nextWarp ->
              onUpdateAttributes { it.copy(perspectiveWarp = nextWarp.copy(enabled = true)) }
            },
          )
        }
        2 -> {
          Text("أقنعة القص الهندسية (Shape Masks)", style = MaterialTheme.typography.titleSmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ShapeMaskType.entries.forEach { mType ->
              FilterChip(
                selected = attr.shapeMask.type == mType,
                onClick = { onUpdateAttributes { it.copy(shapeMask = it.shapeMask.copy(type = mType)) } },
                label = { Text(mType.labelAr) },
              )
            }
          }
          if (attr.shapeMask.type != ShapeMaskType.NONE) {
            CompactSlider("حجم القناع", attr.shapeMask.radius, 0.12f..0.75f) { r ->
              onUpdateAttributes { it.copy(shapeMask = it.shapeMask.copy(radius = r)) }
            }
            CompactSlider("نعومة الحواف", attr.shapeMask.feather, 0.01f..0.25f) { f ->
              onUpdateAttributes { it.copy(shapeMask = it.shapeMask.copy(feather = f)) }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text("عكس القناع (Invert Mask)", style = MaterialTheme.typography.bodyMedium)
              Switch(
                checked = attr.shapeMask.invert,
                onCheckedChange = { inv -> onUpdateAttributes { it.copy(shapeMask = it.shapeMask.copy(invert = inv)) } },
              )
            }
          }

          HorizontalDivider()

          Text("وضع المزج السينمائي (Blend Mode لطبقة PIP)", style = MaterialTheme.typography.titleSmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BlendModeType.entries.forEach { bm ->
              FilterChip(
                selected = attr.blendMode == bm,
                onClick = { onUpdateAttributes { it.copy(blendMode = bm) } },
                label = { Text(bm.labelAr) },
              )
            }
          }
        }
      }

      Spacer(Modifier.height(14.dp))
    }
  }
}

@Composable
private fun CompactSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
  Column {
    Text(label, style = MaterialTheme.typography.bodySmall)
    Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range)
  }
}

@Composable
private fun FourCornerWarpPad(
  warp: PerspectiveWarpConfig,
  onWarpChange: (PerspectiveWarpConfig) -> Unit,
) {
  var activeCorner by remember { mutableIntStateOf(-1) }
  Box(
    modifier =
      Modifier.fillMaxWidth()
        .height(155.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(Color(0xFF0E1420))
        .pointerInput(warp) {
          detectDragGestures(
            onDragStart = { start ->
              val corners =
                listOf(
                  Offset(size.width * (0.2f + warp.topLeftX * 0.5f), size.height * (0.2f - warp.topLeftY * 0.5f)),
                  Offset(size.width * (0.8f + warp.topRightX * 0.5f), size.height * (0.2f - warp.topRightY * 0.5f)),
                  Offset(size.width * (0.2f + warp.bottomLeftX * 0.5f), size.height * (0.8f - warp.bottomLeftY * 0.5f)),
                  Offset(size.width * (0.8f + warp.bottomRightX * 0.5f), size.height * (0.8f - warp.bottomRightY * 0.5f)),
                )
              activeCorner = corners.indices.minByOrNull { hypot(corners[it].x - start.x, corners[it].y - start.y) } ?: 0
            },
            onDragEnd = { activeCorner = -1 },
          ) { change, drag ->
            change.consume()
            val dx = drag.x / (size.width * 0.5f)
            val dy = -drag.y / (size.height * 0.5f)
            val next =
              when (activeCorner) {
                0 -> warp.copy(topLeftX = (warp.topLeftX + dx).coerceIn(-0.35f, 0.35f), topLeftY = (warp.topLeftY + dy).coerceIn(-0.35f, 0.35f))
                1 -> warp.copy(topRightX = (warp.topRightX + dx).coerceIn(-0.35f, 0.35f), topRightY = (warp.topRightY + dy).coerceIn(-0.35f, 0.35f))
                2 -> warp.copy(bottomLeftX = (warp.bottomLeftX + dx).coerceIn(-0.35f, 0.35f), bottomLeftY = (warp.bottomLeftY + dy).coerceIn(-0.35f, 0.35f))
                else -> warp.copy(bottomRightX = (warp.bottomRightX + dx).coerceIn(-0.35f, 0.35f), bottomRightY = (warp.bottomRightY + dy).coerceIn(-0.35f, 0.35f))
              }
            onWarpChange(next)
          }
        },
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val tl = Offset(size.width * (0.2f + warp.topLeftX * 0.5f), size.height * (0.2f - warp.topLeftY * 0.5f))
      val tr = Offset(size.width * (0.8f + warp.topRightX * 0.5f), size.height * (0.2f - warp.topRightY * 0.5f))
      val bl = Offset(size.width * (0.2f + warp.bottomLeftX * 0.5f), size.height * (0.8f - warp.bottomLeftY * 0.5f))
      val br = Offset(size.width * (0.8f + warp.bottomRightX * 0.5f), size.height * (0.8f - warp.bottomRightY * 0.5f))

      val path =
        Path().apply {
          moveTo(tl.x, tl.y)
          lineTo(tr.x, tr.y)
          lineTo(br.x, br.y)
          lineTo(bl.x, bl.y)
          close()
        }
      drawPath(path, Color(0x33E5B95C))
      drawPath(path, Color(0xFFE5B95C), style = Stroke(width = 2.5f))
      listOf(tl, tr, bl, br).forEach { pt ->
        drawCircle(Color(0xFF38BDF8), radius = 9.dp.toPx(), center = pt)
        drawCircle(Color.White, radius = 4.dp.toPx(), center = pt)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProceduralBackgroundsSheet(
  isGenerating: Boolean,
  onAddBackgroundClip: (ProceduralBgType, Long, TrackType) -> Unit,
  onDismiss: () -> Unit,
) {
  var durationMs by remember { mutableLongStateOf(3000L) }
  var targetTrack by remember { mutableStateOf(TrackType.MAIN_VIDEO) }

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("مولّد الخلفيات المتحركة والعد التنازلي 3-2-1", style = MaterialTheme.typography.headlineSmall)

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(2000L to "2 ث", 3000L to "3 ث", 5000L to "5 ث", 8000L to "8 ث").forEach { (ms, lbl) ->
          FilterChip(selected = durationMs == ms, onClick = { durationMs = ms }, label = { Text(lbl) })
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = targetTrack == TrackType.MAIN_VIDEO,
          onClick = { targetTrack = TrackType.MAIN_VIDEO },
          label = { Text("مسار المقدمة V1") },
        )
        FilterChip(
          selected = targetTrack == TrackType.OVERLAY_VIDEO,
          onClick = { targetTrack = TrackType.OVERLAY_VIDEO },
          label = { Text("طبقة PIP (V2)") },
        )
      }

      ProceduralBgType.entries.filter { it != ProceduralBgType.NONE }.forEach { bgType ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          modifier =
            Modifier.fillMaxWidth().clickable(enabled = !isGenerating) {
              onAddBackgroundClip(bgType, durationMs, targetTrack)
              onDismiss()
            },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFFE5B95C))
              Text(bgType.labelAr, style = MaterialTheme.typography.titleSmall)
            }
            TechnicalBadge(text = "GLSL Shader")
          }
        }
      }
      Spacer(Modifier.height(14.dp))
    }
  }
}

@Composable
fun VideoScopesMonitorPanel(
  scopeData: VideoScopeData,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = Color(0xEE080C14),
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, Color(0xFF2B3954)),
    modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
  ) {
    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Video Scopes الحي (RGB Histogram + Waveform)", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE5B95C))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          val clipWarn = scopeData.clippedHighlightPercent > 3f
          TechnicalBadge(
            text = "حرق ${String.format("%.1f%%", scopeData.clippedHighlightPercent)}",
            containerColor = if (clipWarn) Color(0xFF5A1622) else Color(0xFF172033),
            contentColor = if (clipWarn) Color(0xFFFB7185) else Color(0xFFCBD5E1),
          )
          TechnicalBadge(
            text = "ظل ${String.format("%.1f%%", scopeData.crushedShadowPercent)}",
            containerColor = Color(0xFF172033),
            contentColor = Color(0xFF38BDF8),
          )
        }
      }

      Row(modifier = Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // RGB Histogram
        Canvas(modifier = Modifier.weight(1f).fillMaxSize().background(Color(0xFF04070D), RoundedCornerShape(6.dp))) {
          val n = scopeData.lumaBins.size
          val stepX = size.width / (n - 1).coerceAtLeast(1)
          fun drawChannel(bins: FloatArray, color: Color) {
            val p = Path()
            for (i in 0 until n) {
              val x = i * stepX
              val y = size.height - (bins[i].coerceIn(0f, 1f) * (size.height - 6f)) - 3f
              if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, color = color, style = Stroke(width = 2f))
          }
          drawChannel(scopeData.redBins, Color(0xCCFB7185))
          drawChannel(scopeData.greenBins, Color(0xCC34D399))
          drawChannel(scopeData.blueBins, Color(0xCC38BDF8))
        }

        // Luma Waveform Monitor
        Canvas(modifier = Modifier.weight(1f).fillMaxSize().background(Color(0xFF04070D), RoundedCornerShape(6.dp))) {
          val cols = scopeData.waveformCols
          val rows = scopeData.waveformRows
          val cw = size.width / cols
          val ch = size.height / rows
          // Broadcast Safe IRE lines
          drawLine(Color(0x44FB7185), Offset(0f, size.height * 0.1f), Offset(size.width, size.height * 0.1f), 1f)
          drawLine(Color(0x4438BDF8), Offset(0f, size.height * 0.9f), Offset(size.width, size.height * 0.9f), 1f)
          for (r in 0 until rows) {
            for (c in 0 until cols) {
              val v = scopeData.waveformGrid.getOrElse(r * cols + c) { 0f }
              if (v > 0.04f) {
                drawRect(
                  color = Color(0xFF34D399).copy(alpha = v.coerceIn(0.08f, 0.95f)),
                  topLeft = Offset(c * cw, r * ch),
                  size = Size(cw + 0.5f, ch + 0.5f),
                )
              }
            }
          }
        }
      }
    }
  }
}

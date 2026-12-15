package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.example.domain.util.Formatters
import com.example.editor.AspectRatioPreset
import com.example.editor.GuideOverlayMode
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.example.editor.NormalizedPoint
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import kotlin.math.roundToInt

@Composable
fun EditorPreviewViewport(
  player: Player,
  project: TimelineProjectState,
  playheadMs: Long,
  totalDurationMs: Long,
  isPlaying: Boolean,
  isProxyActive: Boolean,
  eyedropperMode: Boolean = false,
  drawingMode: Boolean = false,
  activeDrawingColorArgb: Long = 0xFFE5B95CL,
  splitCompareEnabled: Boolean = false,
  splitCompareX: Float = 0.5f,
  onTogglePlay: () -> Unit,
  onSeekRelativeMs: (Long) -> Unit,
  onAddClipClick: () -> Unit,
  onEyedropperPick: (Float, Float) -> Unit = { _, _ -> },
  onCommitDrawnPath: (List<NormalizedPoint>) -> Unit = {},
  onSplitCompareXChange: (Float) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val frameRatio =
    when (project.aspectRatio) {
      AspectRatioPreset.RATIO_16_9 -> 16f / 9f
      AspectRatioPreset.RATIO_9_16 -> 9f / 16f
      AspectRatioPreset.RATIO_1_1 -> 1f
      AspectRatioPreset.RATIO_4_5 -> 4f / 5f
      AspectRatioPreset.RATIO_235_1 -> 2.35f
      AspectRatioPreset.FREE -> 16f / 9f
    }

  Column(
    modifier = modifier.fillMaxWidth().background(Color(0xFF060910)),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(
      modifier = Modifier.fillMaxWidth().height(235.dp).padding(horizontal = 12.dp, vertical = 6.dp),
      contentAlignment = Alignment.Center,
    ) {
      if (project.clips.none { it.trackType == TrackType.MAIN_VIDEO }) {
        Surface(
          color = Color(0xFF111827),
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
          modifier =
            Modifier.fillMaxSize()
              .clickable(onClick = onAddClipClick)
              .testTag("editor_empty_add_clip_btn"),
        ) {
          Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Icon(
              imageVector = Icons.Default.Add,
              contentDescription = "أضف فيديو",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(38.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text("اضغط لإضافة فيديو أو صوت للخط الزمني", color = Color.White, style = MaterialTheme.typography.titleSmall)
          }
        }
      } else {
        Box(
          modifier =
            Modifier.fillMaxHeight()
              .aspectRatio(frameRatio.coerceIn(0.48f, 2.35f))
              .clip(RoundedCornerShape(10.dp))
              .background(Color.Black)
              .border(
                width = if (eyedropperMode) 2.dp else 1.dp,
                color = if (eyedropperMode) Color(0xFF38BDF8) else Color(0x44E5B95C),
                shape = RoundedCornerShape(10.dp),
              ),
        ) {
          AndroidView(
            factory = { ctx ->
              PlayerView(ctx).apply {
                useController = false
                this.player = player
              }
            },
            update = { view ->
              if (view.player !== player) view.player = player
            },
            onRelease = { view ->
              view.player = null
            },
            modifier = Modifier.fillMaxSize(),
          )

          GuideOverlayCanvas(mode = project.guideOverlay, modifier = Modifier.fillMaxSize())

          if (splitCompareEnabled) {
            Canvas(
              modifier =
                Modifier.fillMaxSize()
                  .pointerInput(splitCompareEnabled) {
                    detectHorizontalDragGestures { change, _ ->
                      change.consume()
                      val nextX = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0.05f, 0.95f)
                      onSplitCompareXChange(nextX)
                    }
                  },
            ) {
              val xPos = (splitCompareX.coerceIn(0.05f, 0.95f)) * size.width
              drawLine(
                color = Color(0xFFE5B95C),
                start = Offset(xPos, 0f),
                end = Offset(xPos, size.height),
                strokeWidth = 2.5.dp.toPx(),
              )
              drawCircle(
                color = Color(0xFF090D16),
                radius = 12.dp.toPx(),
                center = Offset(xPos, size.height * 0.5f),
              )
              drawCircle(
                color = Color(0xFFE5B95C),
                radius = 10.dp.toPx(),
                center = Offset(xPos, size.height * 0.5f),
                style = Stroke(width = 2.dp.toPx()),
              )
            }
            Row(
              modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              TechnicalBadge(
                text = "قبل (الأصل)",
                containerColor = Color(0xAA090D16),
                contentColor = Color(0xFFCBD5E1),
              )
              TechnicalBadge(
                text = "بعد (المُعدّل)",
                containerColor = Color(0xAA3A2D10),
                contentColor = Color(0xFFE5B95C),
              )
            }
          }

          if (eyedropperMode) {
            Box(
              modifier =
                Modifier.fillMaxSize()
                  .background(Color(0x22000000))
                  .pointerInput(eyedropperMode) {
                    detectTapGestures { offset ->
                      val nx = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                      val ny = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                      onEyedropperPick(nx, ny)
                    }
                  }
                  .testTag("editor_eyedropper_overlay"),
              contentAlignment = Alignment.Center,
            ) {
              TechnicalBadge(
                text = "قطّارة WB: اضغط على نقطة بيضاء/رمادية",
                containerColor = Color(0xDD090D16),
                contentColor = Color(0xFF38BDF8),
              )
            }
          }

          if (drawingMode) {
            val activePoints = remember { mutableStateListOf<NormalizedPoint>() }
            Box(
              modifier =
                Modifier.fillMaxSize()
                  .background(Color(0x18000000))
                  .testTag("editor_drawing_overlay"),
            ) {
              Canvas(
                modifier =
                  Modifier.fillMaxSize().pointerInput(drawingMode) {
                    detectDragGestures(
                      onDragStart = { offset ->
                        activePoints.clear()
                        activePoints += NormalizedPoint(
                          (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                          (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                        )
                      },
                      onDrag = { change, _ ->
                        change.consume()
                        activePoints += NormalizedPoint(
                          (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                          (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                        )
                      },
                      onDragEnd = {
                        if (activePoints.size >= 2) {
                          onCommitDrawnPath(activePoints.toList())
                        }
                        activePoints.clear()
                      },
                    )
                  }
              ) {
                if (activePoints.size >= 2) {
                  val path = Path().apply {
                    moveTo(activePoints.first().x * size.width, activePoints.first().y * size.height)
                    for (i in 1 until activePoints.size) {
                      lineTo(activePoints[i].x * size.width, activePoints[i].y * size.height)
                    }
                  }
                  drawPath(
                    path = path,
                    color = Color(activeDrawingColorArgb),
                    style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                  )
                }
              }
              TechnicalBadge(
                text = "وضع الرسم الحر: اسحب بإصبعك فوق الفيديو",
                containerColor = Color(0xDD090D16),
                contentColor = Color(0xFFE5B95C),
                modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
              )
            }
          }

          Row(
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            TechnicalBadge(
              text = project.aspectRatio.ratioTag,
              containerColor = Color(0xAA090D16),
              contentColor = Color(0xFFE5B95C),
            )
            if (isProxyActive) {
              TechnicalBadge(
                text = "Proxy 720p",
                containerColor = Color(0xAA0E344A),
                contentColor = Color(0xFF38BDF8),
              )
            }
            if (project.losslessFastTrim) {
              TechnicalBadge(
                text = "قص سريع",
                containerColor = Color(0xAA0A3829),
                contentColor = Color(0xFF34D399),
              )
            }
            if (project.broadcastZebraWarning) {
              TechnicalBadge(
                text = "Zebra IRE",
                containerColor = Color(0xBB5A1622),
                contentColor = Color(0xFFFB7185),
              )
            }
          }
        }
      }
    }

    // Transport Controls Bar
    Row(
      modifier = Modifier.fillMaxWidth().background(Color(0xFF0D131F)).padding(horizontal = 12.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      LtrTechnicalText(
        text = "${Formatters.formatDuration(playheadMs)} / ${Formatters.formatDuration(totalDurationMs)}",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        color = Color(0xFFE5B95C),
        useMonospace = true,
      )
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = { onSeekRelativeMs(-1000L) }, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Default.FastRewind, contentDescription = "رجوع 1ث", tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Surface(
          color = MaterialTheme.colorScheme.primary,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.size(48.dp).clickable(onClick = onTogglePlay).testTag("editor_play_pause_btn"),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
              contentDescription = if (isPlaying) "إيقاف" else "تشغيل",
              tint = MaterialTheme.colorScheme.onPrimary,
            )
          }
        }
        IconButton(onClick = { onSeekRelativeMs(1000L) }, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Default.FastForward, contentDescription = "تقديم 1ث", tint = Color.White, modifier = Modifier.size(20.dp))
        }
      }
      TechnicalBadge(
        text = "${project.targetFps}fps · ${if (project.exportOriginal4K) "4K/Orig" else "${project.targetHeightPx}p"}",
        containerColor = Color(0xFF172033),
        contentColor = Color(0xFFCBD5E1),
      )
    }
  }
}

@Composable
private fun GuideOverlayCanvas(mode: GuideOverlayMode, modifier: Modifier = Modifier) {
  if (mode == GuideOverlayMode.NONE) return
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val gridColor = Color(0xAAE5B95C)
    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)

    when (mode) {
      GuideOverlayMode.RULE_OF_THIRDS -> {
        for (i in 1..2) {
          drawLine(gridColor, Offset(w * i / 3f, 0f), Offset(w * i / 3f, h), strokeWidth = 1.4f)
          drawLine(gridColor, Offset(0f, h * i / 3f), Offset(w, h * i / 3f), strokeWidth = 1.4f)
        }
      }
      GuideOverlayMode.GOLDEN_RATIO -> {
        val phi1 = 0.382f
        val phi2 = 0.618f
        drawLine(Color(0xAA38BDF8), Offset(w * phi1, 0f), Offset(w * phi1, h), strokeWidth = 1.5f)
        drawLine(Color(0xAA38BDF8), Offset(w * phi2, 0f), Offset(w * phi2, h), strokeWidth = 1.5f)
        drawLine(Color(0xAA38BDF8), Offset(0f, h * phi1), Offset(w, h * phi1), strokeWidth = 1.5f)
        drawLine(Color(0xAA38BDF8), Offset(0f, h * phi2), Offset(w, h * phi2), strokeWidth = 1.5f)
      }
      GuideOverlayMode.SAFE_ZONES -> {
        drawRect(
          color = Color(0xAA34D399),
          topLeft = Offset(w * 0.05f, h * 0.05f),
          size = Size(w * 0.90f, h * 0.90f),
          style = Stroke(width = 1.6f, pathEffect = dash),
        )
        drawRect(
          color = Color(0xAAFB7185),
          topLeft = Offset(w * 0.10f, h * 0.12f),
          size = Size(w * 0.76f, h * 0.72f),
          style = Stroke(width = 1.6f, pathEffect = dash),
        )
      }
      GuideOverlayMode.NONE -> Unit
    }
  }
}

@Composable
fun MultiTrackTimelinePanel(
  project: TimelineProjectState,
  selectedClipId: String?,
  compoundSelectionIds: Set<String>,
  playheadMs: Long,
  totalDurationMs: Long,
  zoomScale: Float,
  clipThumbnails: Map<String, List<Bitmap>>,
  onZoomChange: (Float) -> Unit,
  onSeekTimelineTo: (Long) -> Unit,
  onSelectClip: (String) -> Unit,
  onToggleCompoundSelect: (String) -> Unit,
  onAddMainClip: () -> Unit,
  onAddOverlayClip: () -> Unit,
  onAddAudioClip: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val pxPerSecond = 44f * zoomScale
  val pxPerMs = pxPerSecond / 1000f
  val scrollState = rememberScrollState()
  val timelineWidthDp = (((totalDurationMs.coerceAtLeast(10_000L) + 4000L) * pxPerMs).coerceAtLeast(360f)).dp

  val zoomModifier =
    Modifier.transformable(
      state =
        rememberTransformableState { zoomChange, _, _ ->
          if (zoomChange != 1f) onZoomChange(zoomChange)
        }
    )

  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .background(Color(0xFF0A0F1A))
        .then(zoomModifier),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().background(Color(0xFF111827)).padding(horizontal = 12.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = "الخط الزمني متعدد المسارات",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
          color = Color.White,
        )
        if (project.beatGrid.enabled) {
          TechnicalBadge(
            text = "♪ ${project.beatGrid.bpm} BPM",
            containerColor = Color(0xFF3A2D10),
            contentColor = Color(0xFFE5B95C),
          )
        }
      }
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        IconButton(onClick = { onZoomChange(0.8f) }, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Default.ZoomOut, contentDescription = "تصغير الخط الزمني", tint = Color(0xFF94A3B8), modifier = Modifier.size(20.dp))
        }
        LtrTechnicalText(
          text = "${(zoomScale * 100).roundToInt()}%",
          style = MaterialTheme.typography.labelSmall,
          color = Color(0xFFCBD5E1),
        )
        IconButton(onClick = { onZoomChange(1.25f) }, modifier = Modifier.size(48.dp)) {
          Icon(Icons.Default.ZoomIn, contentDescription = "تكبير الخط الزمني", tint = Color(0xFF94A3B8), modifier = Modifier.size(20.dp))
        }
      }
    }

    Row(modifier = Modifier.fillMaxWidth()) {
      Column(
        modifier = Modifier.width(46.dp).background(Color(0xFF0E1420)).padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        TrackAddBadge(label = "V1", icon = Icons.Default.CameraAlt, tint = Color(0xFFE5B95C), onClick = onAddMainClip, modifier = Modifier.height(54.dp))
        TrackAddBadge(label = "V2", icon = Icons.Default.Layers, tint = Color(0xFF38BDF8), onClick = onAddOverlayClip, modifier = Modifier.height(34.dp))
        TrackAddBadge(label = "A1", icon = Icons.Default.Audiotrack, tint = Color(0xFF34D399), onClick = onAddAudioClip, modifier = Modifier.height(34.dp))
      }

      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
          modifier =
            Modifier.weight(1f)
              .horizontalScroll(scrollState)
              .padding(vertical = 4.dp),
        ) {
          Box(modifier = Modifier.width(timelineWidthDp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TimeRulerCanvas(
              totalDurationMs = totalDurationMs.coerceAtLeast(10_000L),
              pxPerMs = pxPerMs,
              beatIntervalMs = if (project.beatGrid.enabled) project.beatGrid.beatIntervalMs else 0L,
              onTapSeekMs = onSeekTimelineTo,
              modifier = Modifier.fillMaxWidth().height(20.dp),
            )

            Box(modifier = Modifier.fillMaxWidth().height(54.dp)) {
              project.clips
                .filter { it.trackType == TrackType.MAIN_VIDEO }
                .sortedBy { it.timelineStartMs }
                .forEach { clip ->
                  val leftDp = (clip.timelineStartMs * pxPerMs).dp
                  val widthDp = ((TimelineEngine.effectiveDurationMs(clip) * pxPerMs).coerceAtLeast(44f)).dp
                  TimelineClipBlock(
                    clip = clip,
                    thumbnails = clipThumbnails[clip.id].orEmpty(),
                    isSelected = clip.id == selectedClipId,
                    isCompoundSelected = clip.id in compoundSelectionIds,
                    onClick = { onSelectClip(clip.id) },
                    onLongClick = { onToggleCompoundSelect(clip.id) },
                    modifier = Modifier.offset(x = leftDp).width(widthDp).height(54.dp),
                  )
                }
            }

            Box(modifier = Modifier.fillMaxWidth().height(34.dp).background(Color(0x331E293B))) {
              val overlays = project.clips.filter { it.trackType == TrackType.OVERLAY_VIDEO }
              if (overlays.isEmpty()) {
                Text(
                  text = "+ اضغط V2 لإضافة طبقة أو فيديو B-Roll",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color(0xFF94A3B8),
                  modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp).clickable(onClick = onAddOverlayClip),
                )
              } else {
                overlays.forEach { clip ->
                  val leftDp = (clip.timelineStartMs * pxPerMs).dp
                  val widthDp = ((TimelineEngine.effectiveDurationMs(clip) * pxPerMs).coerceAtLeast(40f)).dp
                  SecondaryTrackBlock(
                    clip = clip,
                    isSelected = clip.id == selectedClipId,
                    color = Color(0xFF0E344A),
                    borderColor = Color(0xFF38BDF8),
                    onClick = { onSelectClip(clip.id) },
                    modifier = Modifier.offset(x = leftDp).width(widthDp).height(34.dp),
                  )
                }
              }
            }

            Box(modifier = Modifier.fillMaxWidth().height(34.dp).background(Color(0x330A3829))) {
              val audios = project.clips.filter { it.trackType == TrackType.AUDIO }
              if (audios.isEmpty()) {
                Text(
                  text = "+ اضغط A1 لإضافة موسيقى أو تعليق صوتي",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color(0xFF94A3B8),
                  modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp).clickable(onClick = onAddAudioClip),
                )
              } else {
                audios.forEach { clip ->
                  val leftDp = (clip.timelineStartMs * pxPerMs).dp
                  val widthDp = ((TimelineEngine.effectiveDurationMs(clip) * pxPerMs).coerceAtLeast(40f)).dp
                  SecondaryTrackBlock(
                    clip = clip,
                    isSelected = clip.id == selectedClipId,
                    color = Color(0xFF0A3829),
                    borderColor = Color(0xFF34D399),
                    onClick = { onSelectClip(clip.id) },
                    modifier = Modifier.offset(x = leftDp).width(widthDp).height(34.dp),
                  )
                }
              }
            }
          }

          if (project.beatGrid.enabled) {
            val beatStep = project.beatGrid.beatIntervalMs
            Canvas(modifier = Modifier.matchParentSize()) {
              var t = beatStep
              val maxT = totalDurationMs.coerceAtLeast(10_000L)
              while (t <= maxT) {
                val x = (t * pxPerMs).dp.toPx()
                drawLine(
                  color = Color(0x44E5B95C),
                  start = Offset(x, 20.dp.toPx()),
                  end = Offset(x, size.height),
                  strokeWidth = 1.2f,
                )
                t += beatStep
              }
            }
          }

          val playheadPx = (playheadMs * pxPerMs).dp
          Box(
            modifier =
              Modifier.offset { IntOffset(playheadPx.roundToPx(), 0) }
                .width(2.5.dp)
                .height(152.dp)
                .background(Color(0xFFFB7185))
          )
        }
        }
      }
    }
  }
}

@Composable
private fun TrackAddBadge(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  tint: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
    Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
  }
}

@Composable
private fun TimeRulerCanvas(
  totalDurationMs: Long,
  pxPerMs: Float,
  beatIntervalMs: Long,
  onTapSeekMs: (Long) -> Unit,
  modifier: Modifier = Modifier,
) {
  Canvas(
    modifier =
      modifier.pointerInput(pxPerMs) {
        detectTapGestures { offset ->
          val tappedMs = (offset.x / density / pxPerMs).roundToInt().toLong().coerceAtLeast(0L)
          onTapSeekMs(tappedMs)
        }
      }
  ) {
    var sec = 0L
    while (sec <= totalDurationMs + 2000L) {
      val x = (sec * pxPerMs).dp.toPx()
      if (x <= size.width) {
        drawLine(Color(0xFF64748B), Offset(x, size.height * 0.45f), Offset(x, size.height), strokeWidth = 1.5f)
      }
      sec += 1000L
    }
    if (beatIntervalMs > 0L) {
      var beat = beatIntervalMs
      while (beat <= totalDurationMs + 2000L) {
        val x = (beat * pxPerMs).dp.toPx()
        if (x <= size.width) {
          drawCircle(Color(0xFFE5B95C), radius = 3f, center = Offset(x, 6f))
        }
        beat += beatIntervalMs
      }
    }
  }
}

@Composable
private fun TimelineClipBlock(
  clip: TimelineClip,
  thumbnails: List<Bitmap>,
  isSelected: Boolean,
  isCompoundSelected: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val borderColor =
    when {
      isCompoundSelected -> Color(0xFF34D399)
      isSelected -> Color(0xFFE5B95C)
      clip.compoundGroupId != null -> Color(0xFF38BDF8)
      else -> Color(0xFF334155)
    }

  Surface(
    modifier =
      modifier
        .clip(RoundedCornerShape(8.dp))
        .pointerInput(clip.id) {
          detectTapGestures(
            onTap = { onClick() },
            onLongPress = { onLongClick() },
          )
        },
    shape = RoundedCornerShape(8.dp),
    color = Color(0xFF1E293B),
    border = BorderStroke(if (isSelected || isCompoundSelected) 2.dp else 1.dp, borderColor),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      if (thumbnails.isNotEmpty()) {
        Row(modifier = Modifier.fillMaxSize()) {
          thumbnails.forEach { bmp ->
            Image(
              bitmap = bmp.asImageBitmap(),
              contentDescription = null,
              contentScale = ContentScale.Crop,
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
          }
        }
      }
      Box(modifier = Modifier.fillMaxSize().background(Color(0x55090D16)))

      Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = clip.displayName,
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = Formatters.formatDuration(TimelineEngine.effectiveDurationMs(clip)),
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFE5B95C),
          )
          if (clip.attributes.speed != 1f) {
            Text("${clip.attributes.speed}x", style = MaterialTheme.typography.labelSmall, color = Color(0xFF38BDF8))
          }
          if (clip.attributes.stabilizeEis) {
            Text("EIS", style = MaterialTheme.typography.labelSmall, color = Color(0xFF34D399))
          }
          if (clip.attributes.isBoomerang) {
            Text("∞", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFB7185))
          } else if (clip.attributes.isReversed) {
            Text("↺", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFB7185))
          }
        }
      }
    }
  }
}

@Composable
private fun SecondaryTrackBlock(
  clip: TimelineClip,
  isSelected: Boolean,
  color: Color,
  borderColor: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick),
    color = color,
    border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) Color(0xFFE5B95C) else borderColor),
    shape = RoundedCornerShape(6.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = clip.displayName,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      Text(
        text = Formatters.formatDuration(TimelineEngine.effectiveDurationMs(clip)),
        style = MaterialTheme.typography.labelSmall,
        color = borderColor,
      )
    }
  }
}

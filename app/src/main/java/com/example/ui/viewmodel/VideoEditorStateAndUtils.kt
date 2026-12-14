package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.example.domain.model.MediaAsset
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.editor.AspectRatioPreset
import com.example.editor.AudioSyncResult
import com.example.editor.ColorLabEngine
import com.example.editor.PathBrushStyle
import com.example.editor.RenderEstimate
import com.example.editor.SmilingFrameCandidate
import com.example.editor.SubtitleEditorEngine
import com.example.editor.TimelineClip
import com.example.editor.TimelineEngine
import com.example.editor.TimelineProjectState
import com.example.editor.TrackType
import com.example.editor.VideoExportResult
import com.example.editor.VideoScopeData
import com.example.security.ExportSafetyDecision
import java.util.UUID
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class VideoEditorUiState(
  val project: TimelineProjectState = TimelineProjectState(),
  val selectedClipId: String? = null,
  val compoundSelectionIds: Set<String> = emptySet(),
  val playheadMs: Long = 0L,
  val totalDurationMs: Long = 0L,
  val isPlaying: Boolean = false,
  val zoomScale: Float = 1.0f,
  val clipThumbnails: Map<String, List<Bitmap>> = emptyMap(),
  val canUndo: Boolean = false,
  val canRedo: Boolean = false,
  val hasCopiedAttributes: Boolean = false,
  val isAnalyzing: Boolean = false,
  val isExporting: Boolean = false,
  val exportProgress: Int = 0,
  val exportStageLabel: String = "",
  val lastExportResult: VideoExportResult? = null,
  val renderEstimate: RenderEstimate = TimelineEngine.estimateRender(TimelineProjectState()),
  val personalTemplates: List<PersonalTemplateEntity> = emptyList(),
  val libraryMedia: List<MediaAsset> = emptyList(),
  val splitCompareEnabled: Boolean = false,
  val splitCompareX: Float = 0.5f,
  val eyedropperMode: Boolean = false,
  val showScopes: Boolean = false,
  val videoScopeData: VideoScopeData = VideoScopeData(),
  val smilingFrameCandidates: List<SmilingFrameCandidate> = emptyList(),
  val drawingMode: Boolean = false,
  val activeBrushStyle: PathBrushStyle = PathBrushStyle.NEON_HIGHLIGHT,
  val activeDrawingColorArgb: Long = 0xFFE5B95C,
  val lastAudioSyncResult: AudioSyncResult? = null,
  val isRecordingVoiceover: Boolean = false,
  val voiceoverMeterDb: Float = -60f,
  val voiceoverElapsedMs: Long = 0L,
  val exportGuardDecision: ExportSafetyDecision? = null,
  val statusMessage: String? = null,
) {
  val selectedClip: TimelineClip?
    get() = project.clips.firstOrNull { it.id == selectedClipId } ?: project.clips.firstOrNull()

  val youtubeChaptersText: String
    get() = SubtitleEditorEngine.formatYouTubeChapters(project.chapters)
}

internal object VideoEditorMediaHelper {

  suspend fun extractClipFromUri(app: Application, uri: Uri, trackType: TrackType): TimelineClip =
    withContext(Dispatchers.IO) {
      val cr = app.contentResolver
      var displayName = uri.lastPathSegment ?: "مقطع"
      runCatching {
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
          if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) displayName = c.getString(idx) ?: displayName
          }
        }
      }

      var durMs = 5000L
      var w = 1920
      var h = 1080
      var br = 8_000_000L
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(app, uri)
        durMs =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?: 5000L
        w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
        h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
        br = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 8_000_000L
      } catch (_: Exception) {
      } finally {
        runCatching { retriever.release() }
      }

      TimelineClip(
        id = UUID.randomUUID().toString(),
        trackType = trackType,
        sourceUri = uri.toString(),
        displayName = displayName,
        sourceDurationMs = durMs.coerceAtLeast(1000L),
        trimStartMs = 0L,
        trimEndMs = durMs.coerceAtLeast(1000L),
        sourceWidth = w,
        sourceHeight = h,
        sourceBitrateBps = br,
      )
    }

  suspend fun extractFrameBitmapAtPlayhead(
    app: Application,
    clip: TimelineClip,
    playheadMs: Long,
  ): Bitmap? =
    withContext(Dispatchers.IO) {
      if (clip.isFreezeFrame) {
        return@withContext ColorLabEngine.loadBitmapSampleFromUri(
          app,
          clip.activePlaybackUri.toUri(),
          maxDim = 256,
        )
      }
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(app, clip.activePlaybackUri.toUri())
        val eff = TimelineEngine.effectiveDurationMs(clip).coerceAtLeast(300L)
        val local = (playheadMs - clip.timelineStartMs).coerceIn(0L, eff)
        val srcPosMs =
          clip.trimStartMs +
            ((clip.trimEndMs - clip.trimStartMs) * (local.toDouble() / eff.toDouble())).roundToLong()
        retriever.getFrameAtTime(srcPosMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { retriever.release() }
      }
    }

  fun parseAspectRatio(tag: String): AspectRatioPreset =
    AspectRatioPreset.entries.firstOrNull { it.ratioTag.equals(tag, ignoreCase = true) }
      ?: AspectRatioPreset.RATIO_16_9

  fun parseHeight(res: String): Int =
    when {
      res.contains("4K", ignoreCase = true) || res.contains("2160") -> 2160
      res.contains("1440") -> 1440
      res.contains("720") -> 720
      else -> 1080
    }
}

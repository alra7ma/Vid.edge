package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Tracks
import com.example.data.local.db.entity.PlaybackProgressEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.model.MediaAsset
import com.example.domain.util.Formatters
import com.example.domain.util.NetworkAndMediaSafety
import com.example.player.ClipAndPaletteEngine
import com.example.player.SubtitleParserAndStudyEngine
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun ProPlayerViewModel.performOpenMedia(uriString: String, title: String) {
  viewModelScope.launch {
    if (!NetworkAndMediaSafety.isMediaUriAccessible(getApplication(), uriString)) {
      _uiState.update {
        it.copy(
          currentUri = uriString,
          currentTitle = title,
          playerToast = "تعذّر الوصول إلى ملف الفيديو — قد يكون نُقل أو حُذف",
        )
      }
      return@launch
    }
    val library = mediaRepository.allMediaFlow.first()
    val playlist =
      if (library.any { it.uriString == uriString }) {
        library
      } else {
        listOf(
          MediaAsset(
            id = 0L,
            uriString = uriString,
            displayName = title,
            mimeType = "video/mp4",
            formatLabel = "MP4",
            sizeBytes = 0L,
            durationMs = 0L,
            width = 0,
            height = 0,
            frameRate = 30f,
            bitrateBps = 0L,
            folderName = "",
            isFavorite = false,
            tags = emptyList(),
            sha256Hash = "",
            dHashes = emptyList(),
            dateAddedMs = System.currentTimeMillis(),
          )
        ) + library
      }

    val startIndex = playlist.indexOfFirst { it.uriString == uriString }.coerceAtLeast(0)
    _uiState.update {
      it.copy(
        currentUri = uriString,
        currentTitle = title,
        playlist = playlist,
        currentPlaylistIndex = startIndex,
      )
    }

    var attempts = 0
    while (_player.value == null && attempts < 60) {
      delay(50L)
      attempts++
    }

    val player = _player.value
    if (player == null) {
      _uiState.update { it.copy(playerToast = "تعذر الاتصال بخدمة التشغيل، أعد المحاولة") }
      return@launch
    }
    val mediaItems =
      playlist.map { asset ->
        MediaItem.Builder()
          .setUri(asset.uriString.toUri())
          .setMediaMetadata(MediaMetadata.Builder().setTitle(asset.displayName).build())
          .build()
      }
    val saved = mediaDao.getPlaybackProgress(uriString)
    val resumePos =
      if (saved != null && saved.durationMs > 0L && saved.positionMs < saved.durationMs - 3_000L) {
        saved.positionMs
      } else {
        0L
      }

    player.setMediaItems(mediaItems, startIndex, resumePos)
    player.prepare()
    player.playWhenReady = true
    if (saved != null && saved.playbackSpeed in 0.25f..3.0f) {
      player.setPlaybackSpeed(saved.playbackSpeed)
      _uiState.update { it.copy(playbackSpeed = saved.playbackSpeed) }
    }
    loadResumeAndBookmarksForUri(uriString)
    refreshAmbientPaletteAt(uriString.toUri(), resumePos)
  }
}

internal fun ProPlayerViewModel.performLoadResumeAndBookmarks(uriString: String) {
  bookmarkObserveJob?.cancel()
  bookmarkObserveJob = viewModelScope.launch {
    val saved = mediaDao.getPlaybackProgress(uriString)
    if (saved != null) {
      _uiState.update {
        it.copy(
          loopStartMs = saved.loopStartMs,
          loopEndMs = saved.loopEndMs,
          isAbLoopEnabled = saved.loopStartMs != null && saved.loopEndMs != null,
        )
      }
    }
    mediaDao.observeBookmarksForMedia(uriString).collect { list ->
      _uiState.update { it.copy(bookmarks = list) }
    }
  }
}

internal fun ProPlayerViewModel.performStartPositionPolling() {
  viewModelScope.launch {
    var tick = 0
    while (true) {
      val player = _player.value
      if (player != null) {
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it > 0L } ?: 0L
        val st = _uiState.value

        if (st.isAbLoopEnabled && st.loopStartMs != null && st.loopEndMs != null) {
          if (pos >= st.loopEndMs) {
            player.seekTo(st.loopStartMs)
          }
        }

        val activePrimary =
          SubtitleParserAndStudyEngine.findActiveCue(
            st.primarySubtitles,
            pos,
            st.subtitleSyncOffsetMs,
          )
        val activeSecondary =
          SubtitleParserAndStudyEngine.findActiveCue(
            st.secondarySubtitles,
            pos,
            st.subtitleSyncOffsetMs,
          )

        if (st.studyModeEnabled && activePrimary != null) {
          if (activePrimary.index != lastStudyCueId) {
            lastStudyCueId = activePrimary.index
            studyCueRepeatSoFar = 0
          } else if (pos >= activePrimary.endMs - 150L) {
            if (studyCueRepeatSoFar + 1 < st.studyRepeatCount) {
              studyCueRepeatSoFar++
              player.seekTo((activePrimary.startMs + st.subtitleSyncOffsetMs).coerceAtLeast(0L))
            }
          }
        }

        _uiState.update {
          it.copy(
            positionMs = pos,
            durationMs = dur,
            isPlaying = player.isPlaying,
            activePrimaryCue = activePrimary,
            activeSecondaryCue = activeSecondary,
          )
        }

        if (tick % 10 == 0 && player.isPlaying) {
          saveResumePosition()
        }
        if (st.ambientLightingEnabled && st.currentUri.isNotEmpty() && abs(pos - lastPaletteSampleTimeMs) > 12_000L) {
          lastPaletteSampleTimeMs = pos
          refreshAmbientPaletteAt(st.currentUri.toUri(), pos)
        }
        tick++
      }
      delay(250L)
    }
  }
}

internal fun ProPlayerViewModel.performSaveResumePosition(detachedForClear: Boolean) {
  val player = _player.value ?: return
  val st = _uiState.value
  if (st.currentUri.isBlank()) return
  val pos = player.currentPosition.coerceAtLeast(0L)
  val dur = player.duration.takeIf { it > 0L } ?: 0L
  val entry =
    PlaybackProgressEntity(
      mediaUri = st.currentUri,
      positionMs = pos,
      durationMs = dur,
      playbackSpeed = st.playbackSpeed,
      loopStartMs = st.loopStartMs,
      loopEndMs = st.loopEndMs,
    )
  val targetScope =
    if (detachedForClear) CoroutineScope(SupervisorJob() + Dispatchers.IO)
    else viewModelScope
  targetScope.launch {
    runCatching { mediaDao.upsertPlaybackProgress(entry) }
  }
}

internal fun ProPlayerViewModel.performUpdateAudioTrackList(tracks: Tracks) {
  val items = mutableListOf<AudioTrackItem>()
  tracks.groups.forEachIndexed { groupIdx, group ->
    if (group.type == C.TRACK_TYPE_AUDIO) {
      for (i in 0 until group.length) {
        val format = group.getTrackFormat(i)
        val lang = format.language ?: "und"
        val label = format.label ?: "مسار صوتي ${items.size + 1} ($lang)"
        items.add(
          AudioTrackItem(
            groupIndex = groupIdx,
            trackIndex = i,
            label = label,
            language = lang,
            isSelected = group.isTrackSelected(i),
          )
        )
      }
    }
  }
  _uiState.update { it.copy(audioTracks = items) }
}

internal fun ProPlayerViewModel.performPickColorAtNormalizedPoint(normX: Float, normY: Float) {
  val st = _uiState.value
  if (st.currentUri.isBlank()) return
  viewModelScope.launch {
    val bmp =
      ClipAndPaletteEngine.extractFrameAt(getApplication(), st.currentUri.toUri(), st.positionMs)
        ?: return@launch
    val argb = ClipAndPaletteEngine.samplePixelColor(bmp, normX, normY)
    val hex = Formatters.formatHexColor(argb)
    _uiState.update {
      it.copy(
        eyedropperPickedColorArgb = argb,
        eyedropperEnabled = false,
        playerToast = "تم التقاط اللون: $hex",
      )
    }
  }
}

internal fun ProPlayerViewModel.performLoadSubtitleFromUri(uri: Uri, isSecondary: Boolean) {
  viewModelScope.launch {
    val text =
      withContext(Dispatchers.IO) {
        getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use {
          it.readText()
        }
      }.orEmpty()
    val cues = SubtitleParserAndStudyEngine.parse(text)
    _uiState.update {
      if (isSecondary) {
        it.copy(
          secondarySubtitles = cues,
          playerToast = "تم تحميل الترجمة الثانوية (${cues.size} سطر)",
        )
      } else {
        it.copy(
          primarySubtitles = cues,
          playerToast = "تم تحميل الترجمة الأساسية (${cues.size} سطر)",
        )
      }
    }
  }
}

internal fun ProPlayerViewModel.performCaptureInstantClip(asGif: Boolean, customRange: Pair<Long, Long>?) {
  val st = _uiState.value
  if (st.currentUri.isBlank() || st.isExportingClip) return
  val currentPos = _player.value?.currentPosition ?: st.positionMs
  val (startMs, endMs) =
    when {
      customRange != null -> customRange
      st.isAbLoopEnabled && st.loopStartMs != null && st.loopEndMs != null ->
        st.loopStartMs to st.loopEndMs
      else -> (currentPos - 15_000L).coerceAtLeast(0L) to currentPos.coerceAtLeast(3_000L)
    }

  viewModelScope.launch {
    _uiState.update { it.copy(isExportingClip = true) }
    val saveFolder = settingsRepository.settingsFlow.first().saveFolderUri
    val baseTitle = "${st.currentTitle}_${startMs / 1000}"
    val result =
      if (asGif) {
        ClipAndPaletteEngine.exportAnimatedGif(
          context = getApplication(),
          sourceUri = st.currentUri.toUri(),
          startMs = startMs,
          endMs = endMs,
          clipTitle = baseTitle,
          saveFolderUriString = saveFolder,
        )
      } else {
        ClipAndPaletteEngine.exportMp4Clip(
          context = getApplication(),
          sourceUri = st.currentUri.toUri(),
          startMs = startMs,
          endMs = endMs,
          clipTitle = baseTitle,
          saveFolderUriString = saveFolder,
        )
      }

    if (result != null) {
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = if (asGif) "GIF" else "CLIP",
          title = if (asGif) "تصدير GIF لحظي" else "قص مقطع MP4 لحظي",
          details = result.displayName,
          status = "SUCCESS",
          bytesProcessed = result.sizeBytes,
        )
      )
    }

    _uiState.update {
      it.copy(
        isExportingClip = false,
        playerToast =
          if (result != null) "تم الحفظ: ${result.displayName}"
          else "تعذر تصدير المقطع من هذا المصدر",
      )
    }
  }
}

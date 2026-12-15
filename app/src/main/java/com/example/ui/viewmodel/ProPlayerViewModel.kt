package com.example.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.entity.PlaybackProgressEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.local.db.entity.VideoBookmarkEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.player.AmbientPaletteColors
import com.example.player.ClipAndPaletteEngine
import com.example.player.EqualizerPreset
import com.example.player.EqualizerState
import com.example.player.PlaybackEngineBridge
import com.example.player.SubtitleCue
import com.example.player.SubtitleParserAndStudyEngine
import com.example.player.VidehatakPlaybackService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PlayerAspectMode(val labelAr: String) {
  FIT("ملاءمة"),
  FILL("ملء الشاشة"),
  ZOOM("تكبير"),
  RATIO_16_9("16:9"),
}

data class AudioTrackItem(
  val groupIndex: Int,
  val trackIndex: Int,
  val label: String,
  val language: String,
  val isSelected: Boolean,
)

data class ProPlayerUiState(
  val currentUri: String = "",
  val currentTitle: String = "مشغل فيديوهاتك",
  val playlist: List<MediaAsset> = emptyList(),
  val currentPlaylistIndex: Int = 0,
  val isPlaying: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val playbackSpeed: Float = 1.0f,
  val aspectMode: PlayerAspectMode = PlayerAspectMode.FIT,
  val rotationDegrees: Int = 0,
  val isFlippedHorizontally: Boolean = false,
  val isTouchLocked: Boolean = false,
  val isKidsLocked: Boolean = false,
  val isAudioOnlyMode: Boolean = false,
  val ambientLightingEnabled: Boolean = true,
  val eyeComfortEnabled: Boolean = false,
  val colorBrightnessOffset: Float = 0f, // -0.3..0.3
  val colorSaturation: Float = 1f, // 0.5..1.6
  val loopStartMs: Long? = null,
  val loopEndMs: Long? = null,
  val isAbLoopEnabled: Boolean = false,
  val ambientPalette: AmbientPaletteColors = AmbientPaletteColors(),
  val eyedropperEnabled: Boolean = false,
  val eyedropperPickedColorArgb: Int? = null,
  val scrubPreviewBitmap: Bitmap? = null,
  val scrubPreviewTimeMs: Long? = null,
  val audioTracks: List<AudioTrackItem> = emptyList(),
  val primarySubtitles: List<SubtitleCue> = emptyList(),
  val secondarySubtitles: List<SubtitleCue> = emptyList(),
  val subtitleSyncOffsetMs: Long = 0L,
  val subtitleSearchQuery: String = "",
  val activePrimaryCue: SubtitleCue? = null,
  val activeSecondaryCue: SubtitleCue? = null,
  val studyModeEnabled: Boolean = false,
  val studyRepeatCount: Int = 2,
  val bookmarks: List<VideoBookmarkEntity> = emptyList(),
  val isExportingClip: Boolean = false,
  val playerToast: String? = null,
)

class ProPlayerViewModel(
  application: Application,
  private val mediaRepository: MediaRepository,
  private val mediaDao: MediaAndSystemDao,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val _uiState = MutableStateFlow(ProPlayerUiState())
  val uiState: StateFlow<ProPlayerUiState> = _uiState.asStateFlow()

  val equalizerState: StateFlow<EqualizerState> = PlaybackEngineBridge.equalizerState
  val skipSilenceEnabled: StateFlow<Boolean> = PlaybackEngineBridge.skipSilenceEnabled
  val sleepTimerRemainingSec: StateFlow<Int?> = PlaybackEngineBridge.sleepTimerRemainingSec

  val allBookmarksFlow: StateFlow<List<VideoBookmarkEntity>> =
    mediaDao
      .observeBookmarks()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  private var controllerFuture: ListenableFuture<MediaController>? = null
  private val _player = MutableStateFlow<Player?>(null)
  val playerFlow: StateFlow<Player?> = _player.asStateFlow()

  private var bookmarkObserveJob: Job? = null
  private var lastStudyCueId: Int = -1
  private var studyCueRepeatSoFar: Int = 0
  private var lastPaletteSampleTimeMs: Long = -10_000L

  init {
    connectMediaController()
    startPositionPolling()
  }

  private fun connectMediaController() {
    val ctx = getApplication<Application>()
    val token = SessionToken(ctx, ComponentName(ctx, VidehatakPlaybackService::class.java))
    val future = MediaController.Builder(ctx, token).buildAsync()
    controllerFuture = future
    future.addListener(
      {
        val controller = runCatching { future.get() }.getOrNull() ?: return@addListener
        _player.value = controller
        attachPlayerListeners(controller)
      },
      MoreExecutors.directExecutor(),
    )
  }

  private fun attachPlayerListeners(player: Player) {
    player.addListener(
      object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
          _uiState.update { it.copy(isPlaying = isPlaying) }
          if (!isPlaying) saveResumePosition()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
          val uri = mediaItem?.localConfiguration?.uri?.toString().orEmpty()
          val title = mediaItem?.mediaMetadata?.title?.toString() ?: "فيديو"
          _uiState.update {
            it.copy(
              currentUri = uri,
              currentTitle = title,
              currentPlaylistIndex = player.currentMediaItemIndex,
              loopStartMs = null,
              loopEndMs = null,
              isAbLoopEnabled = false,
            )
          }
          if (uri.isNotEmpty()) {
            loadResumeAndBookmarksForUri(uri)
          }
        }

        override fun onTracksChanged(tracks: Tracks) {
          updateAudioTrackList(tracks)
        }
      }
    )
  }

  fun openMedia(uriString: String, title: String) {
    viewModelScope.launch {
      if (!com.example.domain.util.NetworkAndMediaSafety.isMediaUriAccessible(getApplication(), uriString)) {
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

      // Wait briefly if controller is still connecting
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

  private fun loadResumeAndBookmarksForUri(uriString: String) {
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

  private fun startPositionPolling() {
    viewModelScope.launch {
      var tick = 0
      while (true) {
        val player = _player.value
        if (player != null) {
          val pos = player.currentPosition.coerceAtLeast(0L)
          val dur = player.duration.takeIf { it > 0L } ?: 0L
          val st = _uiState.value

          // A-B Loop enforcement
          if (st.isAbLoopEnabled && st.loopStartMs != null && st.loopEndMs != null) {
            if (pos >= st.loopEndMs) {
              player.seekTo(st.loopStartMs)
            }
          }

          // Active dual subtitle cues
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

          // Study Mode cue repeat logic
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
          if (st.ambientLightingEnabled && st.currentUri.isNotEmpty() && kotlin.math.abs(pos - lastPaletteSampleTimeMs) > 12_000L) {
            lastPaletteSampleTimeMs = pos
            refreshAmbientPaletteAt(st.currentUri.toUri(), pos)
          }
          tick++
        }
        delay(250L)
      }
    }
  }

  private fun saveResumePosition(detachedForClear: Boolean = false) {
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

  private fun updateAudioTrackList(tracks: Tracks) {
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

  fun selectAudioTrack(item: AudioTrackItem) {
    val player = _player.value ?: return
    val group = player.currentTracks.groups.getOrNull(item.groupIndex) ?: return
    val params =
      player.trackSelectionParameters
        .buildUpon()
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, item.trackIndex))
        .build()
    player.trackSelectionParameters = params
  }

  fun togglePlayPause() {
    val player = _player.value ?: return
    if (player.isPlaying) player.pause() else player.play()
  }

  fun seekTo(positionMs: Long) {
    _player.value?.seekTo(positionMs.coerceAtLeast(0L))
  }

  fun seekRelative(deltaMs: Long) {
    val player = _player.value ?: return
    val target = (player.currentPosition + deltaMs).coerceIn(0L, player.duration.coerceAtLeast(0L))
    player.seekTo(target)
  }

  fun playPlaylistIndex(index: Int) {
    val player = _player.value ?: return
    if (index in 0 until player.mediaItemCount) {
      player.seekTo(index, 0L)
      player.play()
    }
  }

  fun setPlaybackSpeed(speed: Float) {
    val clamped = speed.coerceIn(0.25f, 3.0f)
    _player.value?.setPlaybackSpeed(clamped)
    _uiState.update { it.copy(playbackSpeed = clamped) }
  }

  fun cycleAspectMode() {
    val next =
      when (_uiState.value.aspectMode) {
        PlayerAspectMode.FIT -> PlayerAspectMode.FILL
        PlayerAspectMode.FILL -> PlayerAspectMode.ZOOM
        PlayerAspectMode.ZOOM -> PlayerAspectMode.RATIO_16_9
        PlayerAspectMode.RATIO_16_9 -> PlayerAspectMode.FIT
      }
    _uiState.update { it.copy(aspectMode = next) }
  }

  fun rotateTemporarily() {
    _uiState.update { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
  }

  fun toggleHorizontalFlip() {
    _uiState.update { it.copy(isFlippedHorizontally = !it.isFlippedHorizontally) }
  }

  fun toggleTouchLock() {
    _uiState.update { it.copy(isTouchLocked = !it.isTouchLocked) }
  }

  fun setKidsLock(locked: Boolean) {
    _uiState.update { it.copy(isKidsLocked = locked, isTouchLocked = locked) }
  }

  fun toggleAudioOnlyMode() {
    _uiState.update { it.copy(isAudioOnlyMode = !it.isAudioOnlyMode) }
  }

  fun toggleAmbientLighting() {
    _uiState.update { it.copy(ambientLightingEnabled = !it.ambientLightingEnabled) }
  }

  fun toggleEyeComfort() {
    _uiState.update { it.copy(eyeComfortEnabled = !it.eyeComfortEnabled) }
  }

  fun setColorAdjustments(brightness: Float, saturation: Float) {
    _uiState.update {
      it.copy(
        colorBrightnessOffset = brightness.coerceIn(-0.3f, 0.3f),
        colorSaturation = saturation.coerceIn(0.4f, 1.6f),
      )
    }
  }

  fun setLoopPointA() {
    val pos = _player.value?.currentPosition ?: _uiState.value.positionMs
    _uiState.update { st ->
      val end = st.loopEndMs?.takeIf { it > pos }
      st.copy(loopStartMs = pos, loopEndMs = end, isAbLoopEnabled = end != null)
    }
  }

  fun setLoopPointB() {
    val pos = _player.value?.currentPosition ?: _uiState.value.positionMs
    _uiState.update { st ->
      val start = st.loopStartMs ?: 0L
      if (pos > start + 400L) {
        st.copy(loopStartMs = start, loopEndMs = pos, isAbLoopEnabled = true)
      } else {
        st
      }
    }
  }

  fun clearAbLoop() {
    _uiState.update { it.copy(loopStartMs = null, loopEndMs = null, isAbLoopEnabled = false) }
  }

  fun setSkipSilence(enabled: Boolean) = PlaybackEngineBridge.setSkipSilence(enabled)

  fun setNightDialogueBoost(enabled: Boolean) = PlaybackEngineBridge.setNightDialogueBoost(enabled)

  fun applyEqualizerPreset(preset: EqualizerPreset) =
    PlaybackEngineBridge.applyEqualizerPreset(preset)

  fun setEqualizerBand(index: Int, levelMb: Int) = PlaybackEngineBridge.setBandLevel(index, levelMb)

  fun setLoudnessGainMb(gainMb: Int) = PlaybackEngineBridge.setLoudnessGainMb(gainMb)

  fun startSleepTimer(minutes: Int) =
    PlaybackEngineBridge.startSleepTimer(minutes, viewModelScope)

  fun cancelSleepTimer() = PlaybackEngineBridge.cancelSleepTimer()

  fun updateScrubPreview(targetMs: Long?) {
    if (targetMs == null) {
      _uiState.update { it.copy(scrubPreviewBitmap = null, scrubPreviewTimeMs = null) }
      return
    }
    val uriStr = _uiState.value.currentUri
    if (uriStr.isBlank()) return
    _uiState.update { it.copy(scrubPreviewTimeMs = targetMs) }
    viewModelScope.launch {
      val bmp = ClipAndPaletteEngine.extractFrameAt(getApplication(), uriStr.toUri(), targetMs)
      if (_uiState.value.scrubPreviewTimeMs != null) {
        _uiState.update { it.copy(scrubPreviewBitmap = bmp) }
      }
    }
  }

  fun refreshAmbientPaletteAt(uri: Uri, positionMs: Long) {
    viewModelScope.launch {
      val bmp = ClipAndPaletteEngine.extractFrameAt(getApplication(), uri, positionMs) ?: return@launch
      val palette = ClipAndPaletteEngine.extractDominantPalette(bmp)
      _uiState.update { it.copy(ambientPalette = palette) }
    }
  }

  fun toggleEyedropper() {
    _uiState.update { it.copy(eyedropperEnabled = !it.eyedropperEnabled) }
  }

  fun pickColorAtNormalizedPoint(normX: Float, normY: Float) {
    val st = _uiState.value
    if (st.currentUri.isBlank()) return
    viewModelScope.launch {
      val bmp =
        ClipAndPaletteEngine.extractFrameAt(getApplication(), st.currentUri.toUri(), st.positionMs)
          ?: return@launch
      val argb = ClipAndPaletteEngine.samplePixelColor(bmp, normX, normY)
      val hex = com.example.domain.util.Formatters.formatHexColor(argb)
      _uiState.update {
        it.copy(
          eyedropperPickedColorArgb = argb,
          eyedropperEnabled = false,
          playerToast = "تم التقاط اللون: $hex",
        )
      }
    }
  }

  fun loadSubtitleFromUri(uri: Uri, isSecondary: Boolean) {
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

  fun adjustSubtitleSync(deltaMs: Long) {
    _uiState.update { it.copy(subtitleSyncOffsetMs = it.subtitleSyncOffsetMs + deltaMs) }
  }

  fun updateSubtitleSearch(query: String) {
    _uiState.update { it.copy(subtitleSearchQuery = query) }
  }

  fun toggleStudyMode() {
    _uiState.update { it.copy(studyModeEnabled = !it.studyModeEnabled) }
  }

  fun setStudyRepeatCount(count: Int) {
    _uiState.update { it.copy(studyRepeatCount = count.coerceIn(1, 5)) }
  }

  fun addBookmarkAtCurrentPosition(note: String) {
    val st = _uiState.value
    if (st.currentUri.isBlank()) return
    val pos = _player.value?.currentPosition ?: st.positionMs
    viewModelScope.launch {
      mediaDao.insertBookmark(
        VideoBookmarkEntity(
          mediaUri = st.currentUri,
          mediaTitle = st.currentTitle,
          positionMs = pos,
          note = note.ifBlank { "لقطة محفوظة" },
        )
      )
      _uiState.update { it.copy(playerToast = "تم حفظ الإشارة المرجعية") }
    }
  }

  fun deleteBookmark(id: Long) {
    viewModelScope.launch { mediaDao.deleteBookmark(id) }
  }

  fun captureInstantClip(asGif: Boolean, customRange: Pair<Long, Long>? = null) {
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

  fun clearPlayerToast() {
    _uiState.update { it.copy(playerToast = null) }
  }

  override fun onCleared() {
    saveResumePosition(detachedForClear = true)
    bookmarkObserveJob?.cancel()
    controllerFuture?.let { MediaController.releaseFuture(it) }
    controllerFuture = null
    super.onCleared()
  }

  class Factory(
    private val application: Application,
    private val mediaRepository: MediaRepository,
    private val mediaDao: MediaAndSystemDao,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return ProPlayerViewModel(application, mediaRepository, mediaDao, settingsRepository) as T
    }
  }
}

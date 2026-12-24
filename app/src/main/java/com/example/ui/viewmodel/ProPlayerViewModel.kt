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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.db.dao.MediaAndSystemDao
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
import com.example.player.VidehatakPlaybackService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
  val colorBrightnessOffset: Float = 0f,
  val colorSaturation: Float = 1f,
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
  internal val mediaRepository: MediaRepository,
  internal val mediaDao: MediaAndSystemDao,
  internal val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  internal val _uiState = MutableStateFlow(ProPlayerUiState())
  val uiState: StateFlow<ProPlayerUiState> = _uiState.asStateFlow()

  val equalizerState: StateFlow<EqualizerState> = PlaybackEngineBridge.equalizerState
  val skipSilenceEnabled: StateFlow<Boolean> = PlaybackEngineBridge.skipSilenceEnabled
  val sleepTimerRemainingSec: StateFlow<Int?> = PlaybackEngineBridge.sleepTimerRemainingSec

  val allBookmarksFlow: StateFlow<List<VideoBookmarkEntity>> =
    mediaDao
      .observeBookmarks()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  private var controllerFuture: ListenableFuture<MediaController>? = null
  internal val _player = MutableStateFlow<Player?>(null)
  val playerFlow: StateFlow<Player?> = _player.asStateFlow()

  internal var bookmarkObserveJob: Job? = null
  internal var lastStudyCueId: Int = -1
  internal var studyCueRepeatSoFar: Int = 0
  internal var lastPaletteSampleTimeMs: Long = -10_000L

  init {
    connectMediaController()
    performStartPositionPolling()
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
          performUpdateAudioTrackList(tracks)
        }
      }
    )
  }

  fun openMedia(uriString: String, title: String) = performOpenMedia(uriString, title)
  internal fun loadResumeAndBookmarksForUri(uriString: String) = performLoadResumeAndBookmarks(uriString)
  internal fun saveResumePosition(detachedForClear: Boolean = false) = performSaveResumePosition(detachedForClear)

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

  fun rotateTemporarily() { _uiState.update { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) } }
  fun toggleHorizontalFlip() { _uiState.update { it.copy(isFlippedHorizontally = !it.isFlippedHorizontally) } }
  fun toggleTouchLock() { _uiState.update { it.copy(isTouchLocked = !it.isTouchLocked) } }
  fun setKidsLock(locked: Boolean) { _uiState.update { it.copy(isKidsLocked = locked, isTouchLocked = locked) } }
  fun toggleAudioOnlyMode() { _uiState.update { it.copy(isAudioOnlyMode = !it.isAudioOnlyMode) } }
  fun toggleAmbientLighting() { _uiState.update { it.copy(ambientLightingEnabled = !it.ambientLightingEnabled) } }
  fun toggleEyeComfort() { _uiState.update { it.copy(eyeComfortEnabled = !it.eyeComfortEnabled) } }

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
      if (pos > start + 400L) st.copy(loopStartMs = start, loopEndMs = pos, isAbLoopEnabled = true) else st
    }
  }

  fun clearAbLoop() { _uiState.update { it.copy(loopStartMs = null, loopEndMs = null, isAbLoopEnabled = false) } }

  fun setSkipSilence(enabled: Boolean) = PlaybackEngineBridge.setSkipSilence(enabled)
  fun setNightDialogueBoost(enabled: Boolean) = PlaybackEngineBridge.setNightDialogueBoost(enabled)
  fun applyEqualizerPreset(preset: EqualizerPreset) = PlaybackEngineBridge.applyEqualizerPreset(preset)
  fun setEqualizerBand(index: Int, levelMb: Int) = PlaybackEngineBridge.setBandLevel(index, levelMb)
  fun setLoudnessGainMb(gainMb: Int) = PlaybackEngineBridge.setLoudnessGainMb(gainMb)
  fun startSleepTimer(minutes: Int) = PlaybackEngineBridge.startSleepTimer(minutes, viewModelScope)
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

  fun toggleEyedropper() { _uiState.update { it.copy(eyedropperEnabled = !it.eyedropperEnabled) } }
  fun pickColorAtNormalizedPoint(normX: Float, normY: Float) = performPickColorAtNormalizedPoint(normX, normY)
  fun loadSubtitleFromUri(uri: Uri, isSecondary: Boolean) = performLoadSubtitleFromUri(uri, isSecondary)
  fun adjustSubtitleSync(deltaMs: Long) { _uiState.update { it.copy(subtitleSyncOffsetMs = it.subtitleSyncOffsetMs + deltaMs) } }
  fun updateSubtitleSearch(query: String) { _uiState.update { it.copy(subtitleSearchQuery = query) } }
  fun toggleStudyMode() { _uiState.update { it.copy(studyModeEnabled = !it.studyModeEnabled) } }
  fun setStudyRepeatCount(count: Int) { _uiState.update { it.copy(studyRepeatCount = count.coerceIn(1, 5)) } }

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

  fun deleteBookmark(id: Long) { viewModelScope.launch { mediaDao.deleteBookmark(id) } }

  fun captureInstantClip(asGif: Boolean, customRange: Pair<Long, Long>? = null) =
    performCaptureInstantClip(asGif, customRange)

  fun clearPlayerToast() { _uiState.update { it.copy(playerToast = null) } }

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

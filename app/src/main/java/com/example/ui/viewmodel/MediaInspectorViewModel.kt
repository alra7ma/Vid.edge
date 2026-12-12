package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.db.entity.MediaTagEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.DurationTier
import com.example.domain.model.HardwareCodecInfo
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaFilterState
import com.example.domain.model.ResolutionTier
import com.example.domain.model.SmartAlbumSummary
import com.example.domain.model.SmartAlbumType
import com.example.domain.model.StorageDashboardStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MediaInspectorUiState(
  val allMedia: List<MediaAsset> = emptyList(),
  val filteredMedia: List<MediaAsset> = emptyList(),
  val smartAlbums: List<SmartAlbumSummary> = emptyList(),
  val filterState: MediaFilterState = MediaFilterState(),
  val tags: List<MediaTagEntity> = emptyList(),
  val duplicateGroups: List<DuplicateGroup> = emptyList(),
  val largeFiles: List<MediaAsset> = emptyList(),
  val storageStats: StorageDashboardStats = StorageDashboardStats(),
  val hardwareCodecs: List<HardwareCodecInfo> = emptyList(),
  val settings: AppSettings = AppSettings(),
  val isScanning: Boolean = false,
  val statusMessage: String? = null,
)

class MediaInspectorViewModel(
  private val mediaRepository: MediaRepository,
  private val studioRepository: StudioRepository,
  private val settingsRepository: SettingsRepository,
  private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

  private val filterState =
    MutableStateFlow(
      MediaFilterState(
        query = savedStateHandle.get<String>("gallery_query") ?: "",
        favoritesOnly = savedStateHandle.get<Boolean>("gallery_fav_only") ?: false,
      )
    )
  private val duplicateGroups = MutableStateFlow<List<DuplicateGroup>>(emptyList())
  private val storageStats = MutableStateFlow(StorageDashboardStats())
  private val hardwareCodecs = MutableStateFlow<List<HardwareCodecInfo>>(emptyList())
  private val isScanning = MutableStateFlow(false)
  private val statusMessage = MutableStateFlow<String?>(null)

  val codecsFlow: StateFlow<List<HardwareCodecInfo>> = hardwareCodecs.asStateFlow()

  val uiState: StateFlow<MediaInspectorUiState> =
    combine(
        mediaRepository.allMediaFlow,
        filterState,
        mediaRepository.tagsFlow,
        settingsRepository.settingsFlow,
        combine(
          duplicateGroups,
          storageStats,
          hardwareCodecs,
          isScanning,
          statusMessage,
        ) { dups, stats, codecs, scanning, msg ->
          InspectorSnapshot(dups, stats, codecs, scanning, msg)
        },
      ) { allMedia, filter, tags, settings, snapshot ->
        val filtered = mediaRepository.filterMedia(allMedia, filter, settings.largeFileThresholdMb)
        val albums = mediaRepository.buildSmartAlbums(allMedia, settings.largeFileThresholdMb)
        val thresholdBytes = settings.largeFileThresholdMb.toLong() * 1024L * 1024L
        val large =
          allMedia
            .filter { it.sizeBytes >= thresholdBytes }
            .sortedByDescending { it.sizeBytes }

        MediaInspectorUiState(
          allMedia = allMedia,
          filteredMedia = filtered,
          smartAlbums = albums,
          filterState = filter,
          tags = tags,
          duplicateGroups = snapshot.duplicates,
          largeFiles = large,
          storageStats = snapshot.storageStats,
          hardwareCodecs = snapshot.codecs,
          settings = settings,
          isScanning = snapshot.isScanning,
          statusMessage = snapshot.statusMessage,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MediaInspectorUiState(),
      )

  init {
    refreshHardwareCodecs(logAudit = false)
    observeMediaAndRecomputeDiagnostics()
  }

  private fun observeMediaAndRecomputeDiagnostics() {
    viewModelScope.launch {
      combine(mediaRepository.allMediaFlow, settingsRepository.settingsFlow) { media, settings ->
          media to settings
        }
        .collect { (media, settings) ->
          val dups = mediaRepository.computeDuplicates(media, settings.dHashHammingThreshold)
          duplicateGroups.value = dups
          storageStats.value =
            mediaRepository.buildStorageStats(media, dups, settings.largeFileThresholdMb)
        }
    }
  }

  fun importPickedVideos(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      isScanning.value = true
      val count = mediaRepository.importPickedVideos(uris)
      isScanning.value = false
      statusMessage.value =
        if (count > 0) "تم استيراد وفهرسة $count فيديو بنجاح"
        else "لم يتم العثور على مقاطع فيديو صالحة"
    }
  }

  fun addAndScanSafFolder(treeUri: Uri) {
    viewModelScope.launch {
      isScanning.value = true
      settingsRepository.addScanFolder(treeUri.toString())
      val count = mediaRepository.scanSafFolder(treeUri)
      isScanning.value = false
      statusMessage.value = "تم فحص المجلد وفهرسة $count مقطع فيديو"
    }
  }

  fun rescanAllFolders() {
    viewModelScope.launch {
      isScanning.value = true
      val count = mediaRepository.rescanAllConnectedFolders()
      isScanning.value = false
      statusMessage.value =
        if (count > 0) "تم تحديث الفهرس: $count فيديو"
        else "أضف مجلد فحص عبر SAF أولاً أو اختر مقاطع من المعرض"
    }
  }

  fun refreshHardwareCodecs(logAudit: Boolean = true) {
    viewModelScope.launch {
      val list = mediaRepository.inspectHardwareCodecs()
      hardwareCodecs.value = list
      if (logAudit) {
        studioRepository.logCodecAudit(list.count { it.isHardwareAccelerated })
        statusMessage.value = "تم تحديث تقرير قدرات الترميز بالعتاد"
      }
    }
  }

  fun updateQuery(query: String) {
    savedStateHandle["gallery_query"] = query
    filterState.update { it.copy(query = query) }
  }

  fun selectAlbum(album: SmartAlbumType) {
    filterState.update { it.copy(selectedAlbum = album) }
  }

  fun selectFormat(format: String) {
    filterState.update { it.copy(selectedFormat = format) }
  }

  fun selectResolutionTier(tier: ResolutionTier) {
    filterState.update { it.copy(resolutionTier = tier) }
  }

  fun selectDurationTier(tier: DurationTier) {
    filterState.update { it.copy(durationTier = tier) }
  }

  fun selectTag(tag: String?) {
    filterState.update { it.copy(selectedTag = if (it.selectedTag == tag) null else tag) }
  }

  fun toggleFavoritesOnly() {
    filterState.update {
      val next = !it.favoritesOnly
      savedStateHandle["gallery_fav_only"] = next
      it.copy(favoritesOnly = next)
    }
  }

  fun resetFilters() {
    savedStateHandle["gallery_query"] = ""
    savedStateHandle["gallery_fav_only"] = false
    filterState.value = MediaFilterState()
  }

  fun toggleFavorite(asset: MediaAsset) {
    viewModelScope.launch { mediaRepository.toggleFavorite(asset.id, !asset.isFavorite) }
  }

  fun addTag(asset: MediaAsset, tag: String) {
    viewModelScope.launch { mediaRepository.addTagToAsset(asset, tag) }
  }

  fun removeTag(asset: MediaAsset, tag: String) {
    viewModelScope.launch { mediaRepository.removeTagFromAsset(asset, tag) }
  }

  fun deleteAsset(asset: MediaAsset, deleteUnderlyingFile: Boolean) {
    viewModelScope.launch {
      val deletedPhysical = mediaRepository.deleteMediaEntry(asset, deleteUnderlyingFile)
      statusMessage.value =
        if (deletedPhysical) "تم حذف الملف من التخزين والفهرس"
        else "تمت إزالة السجل من فهرس التطبيق"
    }
  }

  fun clearStatusMessage() {
    statusMessage.value = null
  }

  private data class InspectorSnapshot(
    val duplicates: List<DuplicateGroup>,
    val storageStats: StorageDashboardStats,
    val codecs: List<HardwareCodecInfo>,
    val isScanning: Boolean,
    val statusMessage: String?,
  )

  class Factory(
    private val mediaRepository: MediaRepository,
    private val studioRepository: StudioRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
      return MediaInspectorViewModel(
        mediaRepository,
        studioRepository,
        settingsRepository,
        extras.createSavedStateHandle(),
      ) as T
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return MediaInspectorViewModel(mediaRepository, studioRepository, settingsRepository) as T
    }
  }
}

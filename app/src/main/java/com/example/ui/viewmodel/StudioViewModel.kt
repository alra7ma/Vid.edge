package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.entity.ProjectEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StudioUiState(
  val settings: AppSettings = AppSettings(),
  val projects: List<ProjectEntity> = emptyList(),
  val recentTasks: List<TaskLogEntity> = emptyList(),
  val totalVideos: Int = 0,
  val totalVideoBytes: Long = 0L,
  val favoriteCount: Int = 0,
  val templatesCount: Int = 0,
  val recipesCount: Int = 0,
  val scriptsCount: Int = 0,
)

class StudioViewModel(
  private val studioRepository: StudioRepository,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
) : ViewModel() {

  val uiState: StateFlow<StudioUiState> =
    combine(
        settingsRepository.settingsFlow,
        studioRepository.projectsFlow,
        studioRepository.taskLogsFlow,
        mediaRepository.allMediaFlow,
        combine(
          studioRepository.templatesFlow,
          studioRepository.recipesFlow,
          studioRepository.scriptsFlow,
        ) { templates, recipes, scripts ->
          Triple(templates.size, recipes.size, scripts.size)
        },
      ) { settings, projects, tasks, media, counts ->
        StudioUiState(
          settings = settings,
          projects = projects,
          recentTasks = tasks.take(6),
          totalVideos = media.size,
          totalVideoBytes = media.sumOf { it.sizeBytes },
          favoriteCount = media.count { it.isFavorite },
          templatesCount = counts.first,
          recipesCount = counts.second,
          scriptsCount = counts.third,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StudioUiState(),
      )

  fun createDraftProject(title: String, targetResolution: String, aspectRatio: String) {
    viewModelScope.launch {
      studioRepository.createDraftProject(title, targetResolution, aspectRatio)
    }
  }

  fun deleteProject(id: Long) {
    viewModelScope.launch { studioRepository.deleteProject(id) }
  }

  fun setThemeMode(mode: ThemeMode) {
    viewModelScope.launch { settingsRepository.setThemeMode(mode) }
  }

  fun setSaveFolder(uri: String, displayName: String) {
    viewModelScope.launch { settingsRepository.setSaveFolder(uri, displayName) }
  }

  fun setLargeFileThresholdMb(mb: Int) {
    viewModelScope.launch { settingsRepository.setLargeFileThresholdMb(mb) }
  }

  fun setDHashHammingThreshold(bits: Int) {
    viewModelScope.launch { settingsRepository.setDHashHammingThreshold(bits) }
  }

  fun setAutoComputeHashes(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.setAutoComputeHashes(enabled) }
  }

  fun setPreferredQuality(quality: String) {
    viewModelScope.launch { settingsRepository.setPreferredQuality(quality) }
  }

  fun removeScanFolder(uri: String) {
    viewModelScope.launch { settingsRepository.removeScanFolder(uri) }
  }

  fun setAppLanguage(lang: String) {
    viewModelScope.launch { settingsRepository.setAppLanguage(lang) }
  }

  fun setDefaultExportPreferences(fps: Int, bitrateMbps: Int, hdrToSdr: Boolean) {
    viewModelScope.launch { settingsRepository.setDefaultExportPreferences(fps, bitrateMbps, hdrToSdr) }
  }

  fun setThermalAndBatteryGuard(thermalEnabled: Boolean, requireCharging: Boolean) {
    viewModelScope.launch { settingsRepository.setThermalAndBatteryGuard(thermalEnabled, requireCharging) }
  }

  fun setFloatingToolboxEnabled(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.setFloatingToolboxEnabled(enabled) }
  }

  fun updateQuickNetworkPrefs(
    wifiOnly: Boolean,
    dnsOverHttps: Boolean,
    proxyHost: String,
    proxyPort: Int,
  ) {
    viewModelScope.launch {
      val cur = uiState.value.settings
      settingsRepository.updateDownloadNetworkSettings(
        wifiOnly = wifiOnly,
        editorReadyDefault = cur.editorReadyFormatDefault,
        maxConcurrent = cur.maxConcurrentDownloads,
        speedLimitKbps = cur.speedLimitKbps,
        proxyHost = proxyHost.trim(),
        proxyPort = proxyPort.coerceIn(0, 65535),
        dnsOverHttps = dnsOverHttps,
        userAgent = cur.customUserAgent,
        referer = cur.customReferer,
        filenameTemplate = cur.filenameTemplate,
        organizeByFolderMode = cur.organizeByFolderMode,
        scheduleEnabled = cur.scheduledDownloadEnabled,
        scheduleHour = cur.scheduledHour,
        scheduleMinute = cur.scheduledMinute,
      )
    }
  }

  class Factory(
    private val studioRepository: StudioRepository,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return StudioViewModel(studioRepository, mediaRepository, settingsRepository) as T
    }
  }
}

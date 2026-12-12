package com.example.data.repository

import com.example.data.local.datastore.SettingsDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

class SettingsRepository(private val dataStore: SettingsDataStore) {
  val settingsFlow: Flow<AppSettings> = dataStore.settingsFlow

  suspend fun setThemeMode(mode: ThemeMode) = dataStore.setThemeMode(mode)

  suspend fun setSaveFolder(uri: String, displayName: String) =
    dataStore.setSaveFolder(uri, displayName)

  suspend fun addScanFolder(uri: String) = dataStore.addScanFolder(uri)

  suspend fun removeScanFolder(uri: String) = dataStore.removeScanFolder(uri)

  suspend fun setLargeFileThresholdMb(mb: Int) = dataStore.setLargeFileThresholdMb(mb)

  suspend fun setDHashHammingThreshold(bits: Int) = dataStore.setDHashHammingThreshold(bits)

  suspend fun setPreferredQuality(quality: String) = dataStore.setPreferredQuality(quality)

  suspend fun setAutoComputeHashes(enabled: Boolean) = dataStore.setAutoComputeHashes(enabled)

  suspend fun addNetworkBytesTracked(delta: Long) = dataStore.addNetworkBytesTracked(delta)

  suspend fun updateDownloadNetworkSettings(
    wifiOnly: Boolean,
    editorReadyDefault: Boolean,
    maxConcurrent: Int,
    speedLimitKbps: Int,
    proxyHost: String,
    proxyPort: Int,
    dnsOverHttps: Boolean,
    userAgent: String,
    referer: String,
    filenameTemplate: String,
    organizeByFolderMode: String,
    scheduleEnabled: Boolean,
    scheduleHour: Int,
    scheduleMinute: Int,
  ) =
    dataStore.updateDownloadNetworkSettings(
      wifiOnly,
      editorReadyDefault,
      maxConcurrent,
      speedLimitKbps,
      proxyHost,
      proxyPort,
      dnsOverHttps,
      userAgent,
      referer,
      filenameTemplate,
      organizeByFolderMode,
      scheduleEnabled,
      scheduleHour,
      scheduleMinute,
    )

  suspend fun setLiveWallpaperConfig(videoUri: String, muted: Boolean, scaleCrop: Boolean) =
    dataStore.setLiveWallpaperConfig(videoUri, muted, scaleCrop)

  suspend fun setAppLanguage(lang: String) = dataStore.setAppLanguage(lang)

  suspend fun setVaultPinHash(hash: String) = dataStore.setVaultPinHash(hash)

  suspend fun setThermalAndBatteryGuard(thermalEnabled: Boolean, requireCharging: Boolean) =
    dataStore.setThermalAndBatteryGuard(thermalEnabled, requireCharging)

  suspend fun setFloatingToolboxEnabled(enabled: Boolean) =
    dataStore.setFloatingToolboxEnabled(enabled)

  suspend fun setDefaultExportPreferences(fps: Int, bitrateMbps: Int, hdrToSdr: Boolean) =
    dataStore.setDefaultExportPreferences(fps, bitrateMbps, hdrToSdr)
}

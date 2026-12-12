package com.example.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.videhatakDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "videhatak_settings")

class SettingsDataStore(private val context: Context) {

  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val SAVE_FOLDER_URI = stringPreferencesKey("save_folder_uri")
    val SAVE_FOLDER_NAME = stringPreferencesKey("save_folder_name")
    val SCAN_FOLDER_URIS = stringSetPreferencesKey("scan_folder_uris")
    val LARGE_FILE_THRESHOLD_MB = intPreferencesKey("large_file_threshold_mb")
    val DHASH_HAMMING_THRESHOLD = intPreferencesKey("dhash_hamming_threshold")
    val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
    val AUTO_COMPUTE_HASHES = booleanPreferencesKey("auto_compute_hashes")
    val NETWORK_BYTES_TRACKED = longPreferencesKey("network_bytes_tracked")
    val LAST_SCAN_TIMESTAMP = longPreferencesKey("last_scan_timestamp")
    val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
    val EDITOR_READY_DEFAULT = booleanPreferencesKey("editor_ready_default")
    val MAX_CONCURRENT_DOWNLOADS = intPreferencesKey("max_concurrent_downloads")
    val SPEED_LIMIT_KBPS = intPreferencesKey("speed_limit_kbps")
    val PROXY_HOST = stringPreferencesKey("proxy_host")
    val PROXY_PORT = intPreferencesKey("proxy_port")
    val DOH_ENABLED = booleanPreferencesKey("doh_enabled")
    val CUSTOM_USER_AGENT = stringPreferencesKey("custom_user_agent")
    val CUSTOM_REFERER = stringPreferencesKey("custom_referer")
    val FILENAME_TEMPLATE = stringPreferencesKey("filename_template")
    val ORGANIZE_FOLDER_MODE = stringPreferencesKey("organize_folder_mode")
    val SCHEDULE_ENABLED = booleanPreferencesKey("schedule_download_enabled")
    val SCHEDULE_HOUR = intPreferencesKey("schedule_hour")
    val SCHEDULE_MINUTE = intPreferencesKey("schedule_minute")
    val LIVE_WALLPAPER_URI = stringPreferencesKey("live_wallpaper_uri")
    val LIVE_WALLPAPER_MUTED = booleanPreferencesKey("live_wallpaper_muted")
    val LIVE_WALLPAPER_CROP = booleanPreferencesKey("live_wallpaper_crop")
    val APP_LANGUAGE = stringPreferencesKey("app_language")
    val VAULT_PIN_HASH = stringPreferencesKey("vault_pin_hash")
    val THERMAL_GUARD_ENABLED = booleanPreferencesKey("thermal_guard_enabled")
    val REQUIRE_CHARGING_HEAVY = booleanPreferencesKey("require_charging_heavy")
    val FLOATING_TOOLBOX_ENABLED = booleanPreferencesKey("floating_toolbox_enabled")
    val DEFAULT_EXPORT_FPS = intPreferencesKey("default_export_fps")
    val DEFAULT_EXPORT_BITRATE_MBPS = intPreferencesKey("default_export_bitrate_mbps")
    val DEFAULT_EXPORT_HDR_TO_SDR = booleanPreferencesKey("default_export_hdr_to_sdr")
  }

  val settingsFlow: Flow<AppSettings> =
    context.videhatakDataStore.data.map { prefs ->
      val modeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
      val themeMode = runCatching { ThemeMode.valueOf(modeStr) }.getOrDefault(ThemeMode.DARK)
      AppSettings(
        themeMode = themeMode,
        saveFolderUri = prefs[Keys.SAVE_FOLDER_URI],
        saveFolderName = prefs[Keys.SAVE_FOLDER_NAME] ?: "غير محدد بعد",
        scanFolderUris = prefs[Keys.SCAN_FOLDER_URIS] ?: emptySet(),
        largeFileThresholdMb = prefs[Keys.LARGE_FILE_THRESHOLD_MB] ?: 100,
        dHashHammingThreshold = prefs[Keys.DHASH_HAMMING_THRESHOLD] ?: 10,
        preferredQuality = prefs[Keys.PREFERRED_QUALITY] ?: "1080p",
        autoComputeHashes = prefs[Keys.AUTO_COMPUTE_HASHES] ?: true,
        networkBytesTracked = prefs[Keys.NETWORK_BYTES_TRACKED] ?: 0L,
        lastScanTimestamp = prefs[Keys.LAST_SCAN_TIMESTAMP] ?: 0L,
        wifiOnlyDownloads = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: false,
        editorReadyFormatDefault = prefs[Keys.EDITOR_READY_DEFAULT] ?: false,
        maxConcurrentDownloads = prefs[Keys.MAX_CONCURRENT_DOWNLOADS] ?: 2,
        speedLimitKbps = prefs[Keys.SPEED_LIMIT_KBPS] ?: 0,
        proxyHost = prefs[Keys.PROXY_HOST] ?: "",
        proxyPort = prefs[Keys.PROXY_PORT] ?: 0,
        dnsOverHttpsEnabled = prefs[Keys.DOH_ENABLED] ?: false,
        customUserAgent = prefs[Keys.CUSTOM_USER_AGENT] ?: "",
        customReferer = prefs[Keys.CUSTOM_REFERER] ?: "",
        filenameTemplate = prefs[Keys.FILENAME_TEMPLATE] ?: "{index} - {title} [{quality}]",
        organizeByFolderMode = prefs[Keys.ORGANIZE_FOLDER_MODE] ?: "BY_PLATFORM",
        scheduledDownloadEnabled = prefs[Keys.SCHEDULE_ENABLED] ?: false,
        scheduledHour = prefs[Keys.SCHEDULE_HOUR] ?: 2,
        scheduledMinute = prefs[Keys.SCHEDULE_MINUTE] ?: 0,
        liveWallpaperVideoUri = prefs[Keys.LIVE_WALLPAPER_URI] ?: "",
        liveWallpaperMuted = prefs[Keys.LIVE_WALLPAPER_MUTED] ?: true,
        liveWallpaperScaleCrop = prefs[Keys.LIVE_WALLPAPER_CROP] ?: true,
        appLanguage = prefs[Keys.APP_LANGUAGE] ?: "ar",
        vaultPinHash = prefs[Keys.VAULT_PIN_HASH] ?: "",
        thermalGuardEnabled = prefs[Keys.THERMAL_GUARD_ENABLED] ?: true,
        requireChargingForHeavyExports = prefs[Keys.REQUIRE_CHARGING_HEAVY] ?: false,
        floatingToolboxEnabled = prefs[Keys.FLOATING_TOOLBOX_ENABLED] ?: false,
        defaultExportFps = prefs[Keys.DEFAULT_EXPORT_FPS] ?: 30,
        defaultExportBitrateMbps = prefs[Keys.DEFAULT_EXPORT_BITRATE_MBPS] ?: 8,
        defaultExportHdrToSdr = prefs[Keys.DEFAULT_EXPORT_HDR_TO_SDR] ?: true,
      )
    }

  suspend fun setThemeMode(mode: ThemeMode) {
    context.videhatakDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun setSaveFolder(uri: String, displayName: String) {
    context.videhatakDataStore.edit {
      it[Keys.SAVE_FOLDER_URI] = uri
      it[Keys.SAVE_FOLDER_NAME] = displayName
    }
  }

  suspend fun addScanFolder(uri: String) {
    context.videhatakDataStore.edit { prefs ->
      val current = prefs[Keys.SCAN_FOLDER_URIS] ?: emptySet()
      prefs[Keys.SCAN_FOLDER_URIS] = current + uri
    }
  }

  suspend fun removeScanFolder(uri: String) {
    context.videhatakDataStore.edit { prefs ->
      val current = prefs[Keys.SCAN_FOLDER_URIS] ?: emptySet()
      prefs[Keys.SCAN_FOLDER_URIS] = current - uri
    }
  }

  suspend fun setLargeFileThresholdMb(mb: Int) {
    context.videhatakDataStore.edit { it[Keys.LARGE_FILE_THRESHOLD_MB] = mb.coerceIn(25, 2048) }
  }

  suspend fun setDHashHammingThreshold(bits: Int) {
    context.videhatakDataStore.edit { it[Keys.DHASH_HAMMING_THRESHOLD] = bits.coerceIn(2, 20) }
  }

  suspend fun setPreferredQuality(quality: String) {
    context.videhatakDataStore.edit { it[Keys.PREFERRED_QUALITY] = quality }
  }

  suspend fun setAutoComputeHashes(enabled: Boolean) {
    context.videhatakDataStore.edit { it[Keys.AUTO_COMPUTE_HASHES] = enabled }
  }

  suspend fun updateLastScanTimestamp(timestampMs: Long) {
    context.videhatakDataStore.edit { it[Keys.LAST_SCAN_TIMESTAMP] = timestampMs }
  }

  suspend fun addNetworkBytesTracked(delta: Long) {
    if (delta <= 0L) return
    context.videhatakDataStore.edit { prefs ->
      val current = prefs[Keys.NETWORK_BYTES_TRACKED] ?: 0L
      prefs[Keys.NETWORK_BYTES_TRACKED] = current + delta
    }
  }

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
  ) {
    context.videhatakDataStore.edit {
      it[Keys.WIFI_ONLY_DOWNLOADS] = wifiOnly
      it[Keys.EDITOR_READY_DEFAULT] = editorReadyDefault
      it[Keys.MAX_CONCURRENT_DOWNLOADS] = maxConcurrent.coerceIn(1, 4)
      it[Keys.SPEED_LIMIT_KBPS] = speedLimitKbps.coerceAtLeast(0)
      it[Keys.PROXY_HOST] = proxyHost.trim()
      it[Keys.PROXY_PORT] = proxyPort.coerceIn(0, 65535)
      it[Keys.DOH_ENABLED] = dnsOverHttps
      it[Keys.CUSTOM_USER_AGENT] = userAgent.trim()
      it[Keys.CUSTOM_REFERER] = referer.trim()
      it[Keys.FILENAME_TEMPLATE] = filenameTemplate.ifBlank { "{index} - {title} [{quality}]" }
      it[Keys.ORGANIZE_FOLDER_MODE] = organizeByFolderMode
      it[Keys.SCHEDULE_ENABLED] = scheduleEnabled
      it[Keys.SCHEDULE_HOUR] = scheduleHour.coerceIn(0, 23)
      it[Keys.SCHEDULE_MINUTE] = scheduleMinute.coerceIn(0, 59)
    }
  }

  suspend fun setLiveWallpaperConfig(videoUri: String, muted: Boolean, scaleCrop: Boolean) {
    context.videhatakDataStore.edit {
      it[Keys.LIVE_WALLPAPER_URI] = videoUri
      it[Keys.LIVE_WALLPAPER_MUTED] = muted
      it[Keys.LIVE_WALLPAPER_CROP] = scaleCrop
    }
  }

  suspend fun setAppLanguage(lang: String) {
    context.videhatakDataStore.edit { it[Keys.APP_LANGUAGE] = lang }
  }

  suspend fun setVaultPinHash(hash: String) {
    context.videhatakDataStore.edit { it[Keys.VAULT_PIN_HASH] = hash }
  }

  suspend fun setThermalAndBatteryGuard(thermalEnabled: Boolean, requireCharging: Boolean) {
    context.videhatakDataStore.edit {
      it[Keys.THERMAL_GUARD_ENABLED] = thermalEnabled
      it[Keys.REQUIRE_CHARGING_HEAVY] = requireCharging
    }
  }

  suspend fun setFloatingToolboxEnabled(enabled: Boolean) {
    context.videhatakDataStore.edit { it[Keys.FLOATING_TOOLBOX_ENABLED] = enabled }
  }

  suspend fun setDefaultExportPreferences(fps: Int, bitrateMbps: Int, hdrToSdr: Boolean) {
    context.videhatakDataStore.edit {
      it[Keys.DEFAULT_EXPORT_FPS] = fps.coerceIn(24, 60)
      it[Keys.DEFAULT_EXPORT_BITRATE_MBPS] = bitrateMbps.coerceIn(2, 50)
      it[Keys.DEFAULT_EXPORT_HDR_TO_SDR] = hdrToSdr
    }
  }
}

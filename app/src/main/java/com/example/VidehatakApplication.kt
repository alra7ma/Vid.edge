package com.example

import android.app.Application
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.local.db.VidehatakDatabase
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudioRepository
import com.example.domain.analyzer.MediaScannerAnalyzer

class VidehatakApplication : Application() {

  val database: VidehatakDatabase by lazy { VidehatakDatabase.getInstance(this) }

  val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(this) }

  val settingsRepository: SettingsRepository by lazy { SettingsRepository(settingsDataStore) }

  val scannerAnalyzer: MediaScannerAnalyzer by lazy { MediaScannerAnalyzer(this) }

  val mediaRepository: MediaRepository by lazy {
    MediaRepository(
      context = this,
      mediaDao = database.mediaAndSystemDao(),
      studioDao = database.studioDao(),
      settingsDataStore = settingsDataStore,
      scannerAnalyzer = scannerAnalyzer,
    )
  }

  val studioRepository: StudioRepository by lazy {
    StudioRepository(
      studioDao = database.studioDao(),
      mediaAndSystemDao = database.mediaAndSystemDao(),
    )
  }

  val wifiHttpServer: com.example.network.LocalWifiHttpServer by lazy {
    com.example.network.LocalWifiHttpServer(
      context = this,
      mediaRepository = mediaRepository,
      studioDao = database.studioDao(),
      mediaDao = database.mediaAndSystemDao(),
      settingsRepository = settingsRepository,
    )
  }

  override fun onCreate() {
    super.onCreate()
    // Heavy runtime packs (Python/yt-dlp, FFmpeg) are intentionally NOT initialized on startup.
    // They are downloaded individually on demand via RuntimePackManager.
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    com.example.domain.util.PerformanceAndMemoryManager.onTrimMemory(level)
  }

  override fun onLowMemory() {
    super.onLowMemory()
    com.example.domain.util.PerformanceAndMemoryManager.clearAllCaches()
  }
}

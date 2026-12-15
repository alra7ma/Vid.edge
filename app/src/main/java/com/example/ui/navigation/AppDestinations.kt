package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute {
  @Serializable data object StudioHome : AppRoute

  @Serializable data object SmartGallery : AppRoute

  @Serializable data class InspectorHub(val initialTab: Int = 0) : AppRoute

  @Serializable data object CodecInspector : AppRoute

  @Serializable data object SettingsPermissions : AppRoute

  @Serializable data class ProPlayer(val uriString: String, val title: String) : AppRoute

  @Serializable data object WifiPortal : AppRoute

  @Serializable data object DlnaCaster : AppRoute

  @Serializable data class TaskCenter(val initialTab: Int = 0) : AppRoute

  @Serializable data object DownloadsCenter : AppRoute

  @Serializable data class MediaSnifferBrowser(val initialUrl: String = "") : AppRoute

  @Serializable data class VideoEditor(val projectId: Long = 0L, val initialTitle: String = "", val seedMediaUri: String = "") : AppRoute

  @Serializable data object AudioStudio : AppRoute

  @Serializable data class AutomationStudio(val initialTab: Int = 0) : AppRoute

  @Serializable data class VideoDoctor(val initialTab: Int = 0) : AppRoute

  @Serializable data class CaptureStudio(val initialTab: Int = 0) : AppRoute

  @Serializable data class SecurityVault(val initialTab: Int = 0) : AppRoute
}

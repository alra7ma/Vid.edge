package com.example

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.util.DeepLinkRouter
import com.example.domain.util.NetworkAndMediaSafety
import com.example.domain.util.ParsedDeepLink
import com.example.ui.navigation.VidehatakAppShell
import com.example.ui.theme.VidehatakTheme
import com.example.ui.viewmodel.AudioStudioViewModel
import com.example.ui.viewmodel.AutomationStudioViewModel
import com.example.ui.viewmodel.CaptureStudioViewModel
import com.example.ui.viewmodel.ConnectivityAndTasksViewModel
import com.example.ui.viewmodel.DownloadsViewModel
import com.example.ui.viewmodel.MediaInspectorViewModel
import com.example.ui.viewmodel.ProPlayerViewModel
import com.example.ui.viewmodel.SecurityAndAdminViewModel
import com.example.ui.viewmodel.StudioViewModel
import com.example.ui.viewmodel.VideoDoctorViewModel
import com.example.ui.viewmodel.VideoEditorViewModel
import java.util.Locale

class MainActivity : FragmentActivity() {

  override fun attachBaseContext(newBase: Context) {
    val lang =
      newBase
        .getSharedPreferences("videhatak_locale", MODE_PRIVATE)
        .getString("app_language", "ar") ?: "ar"
    if (lang == "ar" || lang == "en") {
      val locale = Locale.forLanguageTag(lang)
      val config = Configuration(newBase.resources.configuration)
      config.setLocale(locale)
      config.setLayoutDirection(locale)
      super.attachBaseContext(newBase.createConfigurationContext(config))
    } else {
      super.attachBaseContext(newBase)
    }
  }

  private var pendingShortcutAction by mutableStateOf<String?>(null)
  private var pendingSharedText by mutableStateOf<String?>(null)
  private var pendingSharedMediaUris by mutableStateOf<List<Uri>>(emptyList())
  private var pendingSharedMediaMime by mutableStateOf<String?>(null)
  private var pendingDeepLink by mutableStateOf<ParsedDeepLink?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    consumeLaunchIntent(intent)

    val app = application as VidehatakApplication

    setContent {
      val studioVm: StudioViewModel =
        viewModel(
          factory =
            StudioViewModel.Factory(
              app.studioRepository,
              app.mediaRepository,
              app.settingsRepository,
            )
        )
      val inspectorVm: MediaInspectorViewModel =
        viewModel(
          factory =
            MediaInspectorViewModel.Factory(
              app.mediaRepository,
              app.studioRepository,
              app.settingsRepository,
            )
        )
      val playerVm: ProPlayerViewModel =
        viewModel(
          factory =
            ProPlayerViewModel.Factory(
              app,
              app.mediaRepository,
              app.database.mediaAndSystemDao(),
              app.settingsRepository,
            )
        )
      val connectivityVm: ConnectivityAndTasksViewModel =
        viewModel(
          factory =
            ConnectivityAndTasksViewModel.Factory(
              app,
              app.mediaRepository,
              app.database.studioDao(),
              app.database.mediaAndSystemDao(),
              app.settingsRepository,
            )
        )
      val downloadsVm: DownloadsViewModel =
        viewModel(
          factory =
            DownloadsViewModel.Factory(
              app,
              app.database.studioDao(),
              app.database.mediaAndSystemDao(),
              app.mediaRepository,
              app.settingsRepository,
            )
        )
      val editorVm: VideoEditorViewModel =
        viewModel(
          factory =
            VideoEditorViewModel.Factory(
              app,
              app.database.studioDao(),
              app.database.mediaAndSystemDao(),
              app.mediaRepository,
              app.settingsRepository,
            )
        )
      val audioVm: AudioStudioViewModel =
        viewModel(
          factory =
            AudioStudioViewModel.Factory(
              app,
              app.database.mediaAndSystemDao(),
              app.mediaRepository,
              app.settingsRepository,
            )
        )
      val automationVm: AutomationStudioViewModel =
        viewModel(
          factory =
            AutomationStudioViewModel.Factory(
              app,
              app.database.mediaAndSystemDao(),
              app.mediaRepository,
              app.settingsRepository,
            )
        )
      val doctorVm: VideoDoctorViewModel =
        viewModel(
          factory =
            VideoDoctorViewModel.Factory(
              app,
              app.database.mediaAndSystemDao(),
              app.mediaRepository,
              app.settingsRepository,
            )
        )
      val captureVm: CaptureStudioViewModel =
        viewModel(
          factory =
            CaptureStudioViewModel.Factory(
              app,
              app.studioRepository,
              app.mediaRepository,
              app.settingsRepository,
              app.database.mediaAndSystemDao(),
            )
        )
      val securityVm: SecurityAndAdminViewModel =
        viewModel(
          factory =
            SecurityAndAdminViewModel.Factory(
              app,
              app.database.studioDao(),
              app.database.mediaAndSystemDao(),
              app.mediaRepository,
              app.settingsRepository,
            )
        )

      val studioState by studioVm.uiState.collectAsStateWithLifecycle()
      val inspectorState by inspectorVm.uiState.collectAsStateWithLifecycle()
      val connectivityState by connectivityVm.uiState.collectAsStateWithLifecycle()
      val downloadsState by downloadsVm.uiState.collectAsStateWithLifecycle()
      val editorState by editorVm.uiState.collectAsStateWithLifecycle()

      VidehatakTheme(
        themeMode = studioState.settings.themeMode,
        appLanguage = studioState.settings.appLanguage,
      ) {
        VidehatakAppShell(
          studioVm = studioVm,
          inspectorVm = inspectorVm,
          playerVm = playerVm,
          connectivityVm = connectivityVm,
          downloadsVm = downloadsVm,
          editorVm = editorVm,
          audioVm = audioVm,
          automationVm = automationVm,
          doctorVm = doctorVm,
          captureVm = captureVm,
          securityVm = securityVm,
          studioState = studioState,
          inspectorState = inspectorState,
          connectivityState = connectivityState,
          downloadsState = downloadsState,
          editorState = editorState,
          shortcutAction = pendingShortcutAction,
          sharedText = pendingSharedText,
          sharedMediaUris = pendingSharedMediaUris,
          sharedMediaMime = pendingSharedMediaMime,
          deepLink = pendingDeepLink,
          onShortcutConsumed = { pendingShortcutAction = null },
          onSharedTextConsumed = { pendingSharedText = null },
          onSharedMediaConsumed = {
            pendingSharedMediaUris = emptyList()
            pendingSharedMediaMime = null
          },
          onDeepLinkConsumed = { pendingDeepLink = null },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    consumeLaunchIntent(intent)
  }

  private fun consumeLaunchIntent(intent: Intent?) {
    if (intent == null) return
    when (intent.action) {
      Intent.ACTION_VIEW -> {
        val data = intent.data ?: return
        if (data.scheme.equals("videhatak", ignoreCase = true)) {
          pendingDeepLink = DeepLinkRouter.parseDeepLinkUri(data)
        } else if (!NetworkAndMediaSafety.isInternalPrivateUri(this, data)) {
          pendingSharedMediaUris = listOf(data)
          pendingSharedMediaMime = intent.type
        }
      }
      Intent.ACTION_SEND -> {
        if (intent.type == "text/plain") {
          val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
          if (!shared.isNullOrBlank()) {
            pendingSharedText = shared
          }
        } else {
          val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
          if (streamUri != null && !NetworkAndMediaSafety.isInternalPrivateUri(this, streamUri)) {
            pendingSharedMediaUris = listOf(streamUri)
            pendingSharedMediaMime = intent.type
          }
        }
      }
      Intent.ACTION_SEND_MULTIPLE -> {
        val uris =
          IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            .orEmpty()
            .filter { !NetworkAndMediaSafety.isInternalPrivateUri(this, it) }
        if (uris.isNotEmpty()) {
          pendingSharedMediaUris = uris
          pendingSharedMediaMime = intent.type
        }
      }
      else -> {
        val action = intent.action
        if (
          action != null &&
            (action.startsWith("com.aistudio.videhatak.") ||
              action.startsWith("com.example.security.ACTION_TOOLBOX_"))
        ) {
          pendingShortcutAction = action
        }
      }
    }
  }
}

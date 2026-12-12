package com.example

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.domain.util.DeepLinkDestination
import com.example.domain.util.DeepLinkRouter
import com.example.domain.util.ParsedDeepLink
import com.example.editor.TrackType
import com.example.security.FloatingToolboxService
import com.example.security.PrivateVaultEngine
import com.example.ui.navigation.AppRoute
import com.example.ui.screens.AudioStudioScreen
import com.example.ui.screens.AutomationStudioScreen
import com.example.ui.screens.CaptureStudioScreen
import com.example.ui.screens.CodecInspectorScreen
import com.example.ui.screens.DlnaCasterScreen
import com.example.ui.screens.DownloadsCenterScreen
import com.example.ui.screens.InspectorHubScreen
import com.example.ui.screens.MediaSnifferWebViewScreen
import com.example.ui.screens.ProPlayerScreen
import com.example.ui.screens.RoadmapModulePreviewScreen
import com.example.ui.screens.SecurityVaultAndBackupScreen
import com.example.ui.screens.SettingsPermissionsScreen
import com.example.ui.screens.SmartGalleryScreen
import com.example.ui.screens.StudioHomeScreen
import com.example.ui.screens.TaskCenterAndRecipesScreen
import com.example.ui.screens.VideoDoctorScreen
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.screens.WifiPortalScreen
import com.example.ui.theme.VidehatakTheme
import com.example.ui.viewmodel.AudioStudioViewModel
import com.example.ui.viewmodel.AutomationStudioViewModel
import com.example.ui.viewmodel.CaptureStudioViewModel
import com.example.ui.viewmodel.ConnectivityAndTasksViewModel
import com.example.ui.viewmodel.DownloadsUiState
import com.example.ui.viewmodel.DownloadsViewModel
import com.example.ui.viewmodel.MediaInspectorViewModel
import com.example.ui.viewmodel.ProPlayerViewModel
import com.example.ui.viewmodel.SecurityAndAdminViewModel
import com.example.ui.viewmodel.StudioViewModel
import com.example.ui.viewmodel.VideoDoctorViewModel
import com.example.ui.viewmodel.VideoEditorUiState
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
    val action = intent.action
    when (action) {
      Intent.ACTION_VIEW -> {
        val data = intent.data ?: return
        if (data.scheme.equals("videhatak", ignoreCase = true)) {
          pendingDeepLink = DeepLinkRouter.parseDeepLinkUri(data)
        } else {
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
          if (streamUri != null) {
            pendingSharedMediaUris = listOf(streamUri)
            pendingSharedMediaMime = intent.type
          }
        }
      }
      Intent.ACTION_SEND_MULTIPLE -> {
        val uris = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        if (uris.isNotEmpty()) {
          pendingSharedMediaUris = uris
          pendingSharedMediaMime = intent.type
        }
      }
      else -> {
        if (action != null && action.startsWith("com.aistudio.videhatak.")) {
          pendingShortcutAction = action
        }
      }
    }
  }
}

private data class TopNavItem(
  val label: String,
  val route: AppRoute,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

@Composable
private fun VidehatakAppShell(
  studioVm: StudioViewModel,
  inspectorVm: MediaInspectorViewModel,
  playerVm: ProPlayerViewModel,
  connectivityVm: ConnectivityAndTasksViewModel,
  downloadsVm: DownloadsViewModel,
  editorVm: VideoEditorViewModel,
  audioVm: AudioStudioViewModel,
  automationVm: AutomationStudioViewModel,
  doctorVm: VideoDoctorViewModel,
  captureVm: CaptureStudioViewModel,
  securityVm: SecurityAndAdminViewModel,
  studioState: com.example.ui.viewmodel.StudioUiState,
  inspectorState: com.example.ui.viewmodel.MediaInspectorUiState,
  connectivityState: com.example.ui.viewmodel.ConnectivityAndTasksUiState,
  downloadsState: DownloadsUiState,
  editorState: VideoEditorUiState,
  shortcutAction: String?,
  sharedText: String?,
  sharedMediaUris: List<Uri>,
  sharedMediaMime: String?,
  deepLink: ParsedDeepLink?,
  onShortcutConsumed: () -> Unit,
  onSharedTextConsumed: () -> Unit,
  onSharedMediaConsumed: () -> Unit,
  onDeepLinkConsumed: () -> Unit,
) {
  val context = LocalContext.current
  val navController = rememberNavController()
  val snackbarHostState = remember { SnackbarHostState() }

  val photoPickerLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
      if (uris.isNotEmpty()) {
        inspectorVm.importPickedVideos(uris)
      }
    }

  val directPlayPickerLauncher =
    rememberLauncherForActivityResult(contract = ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        inspectorVm.importPickedVideos(listOf(uri))
        navController.navigate(
          AppRoute.ProPlayer(uriString = uri.toString(), title = "تشغيل فيديو")
        )
      }
    }

  val safScanFolderLauncher =
    rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) {
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        }.onFailure {
          runCatching {
            context.contentResolver.takePersistableUriPermission(
              uri,
              Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
          }
        }
        inspectorVm.addAndScanSafFolder(uri)
      }
    }

  val safSaveFolderLauncher =
    rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) {
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        }
        val docName = DocumentFile.fromTreeUri(context, uri)?.name ?: "مجلد الحفظ"
        studioVm.setSaveFolder(uri.toString(), docName)
      }
    }

  val launchVideoPicker: () -> Unit = {
    photoPickerLauncher.launch(
      PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
    )
  }

  val launchScanFolderPicker: () -> Unit = { safScanFolderLauncher.launch(null) }
  val launchSaveFolderPicker: () -> Unit = { safSaveFolderLauncher.launch(null) }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

  val ensureNotificationPermission: () -> Unit = {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  LaunchedEffect(inspectorState.statusMessage) {
    val msg = inspectorState.statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    inspectorVm.clearStatusMessage()
  }

  LaunchedEffect(connectivityState.message) {
    val msg = connectivityState.message ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    connectivityVm.clearMessage()
  }

  LaunchedEffect(downloadsState.statusMessage) {
    val msg = downloadsState.statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    downloadsVm.clearMessage()
  }

  LaunchedEffect(editorState.statusMessage) {
    val msg = editorState.statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    editorVm.clearMessage()
  }

  LaunchedEffect(sharedText) {
    val shared = sharedText ?: return@LaunchedEffect
    downloadsVm.onIncomingSharedText(shared)
    navController.navigate(AppRoute.DownloadsCenter) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
    }
    onSharedTextConsumed()
  }

  LaunchedEffect(sharedMediaUris, sharedMediaMime) {
    if (sharedMediaUris.isEmpty()) return@LaunchedEffect
    val uris = sharedMediaUris
    val mime = sharedMediaMime.orEmpty().lowercase()
    if (uris.size == 1 && mime.startsWith("audio/")) {
      audioVm.loadMediaFromUri(uris.first(), "صوت خارجي")
      navController.navigate(AppRoute.AudioStudio) { launchSingleTop = true }
    } else if (uris.size == 1) {
      inspectorVm.importPickedVideos(uris)
      navController.navigate(
        AppRoute.ProPlayer(uriString = uris.first().toString(), title = uris.first().lastPathSegment ?: "فيديو خارجي")
      ) { launchSingleTop = true }
    } else {
      inspectorVm.importPickedVideos(uris)
      editorVm.addClipsFromUris(uris, TrackType.MAIN_VIDEO)
      navController.navigate(AppRoute.VideoEditor(projectId = 0L, initialTitle = "مقاطع مستوردة (${uris.size})")) {
        launchSingleTop = true
      }
    }
    onSharedMediaConsumed()
  }

  LaunchedEffect(deepLink) {
    val link = deepLink ?: return@LaunchedEffect
    val route: AppRoute =
      when (link.destination) {
        DeepLinkDestination.STUDIO_HOME -> AppRoute.StudioHome
        DeepLinkDestination.SMART_GALLERY -> AppRoute.SmartGallery
        DeepLinkDestination.DOWNLOADS_CENTER -> {
          if (link.urlParam.isNotBlank()) {
            downloadsVm.onIncomingSharedText(link.urlParam)
          }
          AppRoute.DownloadsCenter
        }
        DeepLinkDestination.VIDEO_EDITOR ->
          AppRoute.VideoEditor(
            projectId = 0L,
            initialTitle = link.mediaTitle.ifBlank { "مشروع مونتاج" },
            seedMediaUri = link.mediaUri,
          )
        DeepLinkDestination.PRO_PLAYER ->
          AppRoute.ProPlayer(
            uriString = link.mediaUri,
            title = link.mediaTitle.ifBlank { "تشغيل فيديو" },
          )
        DeepLinkDestination.VIDEO_DOCTOR -> AppRoute.VideoDoctor(initialTab = link.initialTab)
        DeepLinkDestination.CAPTURE_STUDIO -> AppRoute.CaptureStudio(initialTab = link.initialTab)
        DeepLinkDestination.AUDIO_STUDIO -> AppRoute.AudioStudio
        DeepLinkDestination.SECURITY_VAULT -> AppRoute.SecurityVault(initialTab = link.initialTab)
      }
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
    }
    onDeepLinkConsumed()
  }

  LaunchedEffect(shortcutAction) {
    val targetRoute =
      when (shortcutAction) {
        "com.aistudio.videhatak.ACTION_GALLERY" -> AppRoute.SmartGallery
        "com.aistudio.videhatak.ACTION_DOWNLOADS" -> AppRoute.DownloadsCenter
        "com.aistudio.videhatak.ACTION_DUPLICATES" -> AppRoute.InspectorHub(initialTab = 0)
        "com.aistudio.videhatak.ACTION_CODECS" -> AppRoute.CodecInspector
        "com.aistudio.videhatak.ACTION_STUDIO" -> AppRoute.StudioHome
        FloatingToolboxService.ACTION_TOOLBOX_SCREEN_REC -> AppRoute.CaptureStudio(initialTab = 1)
        FloatingToolboxService.ACTION_TOOLBOX_CAPTURE -> AppRoute.CaptureStudio(initialTab = 0)
        FloatingToolboxService.ACTION_TOOLBOX_DOWNLOAD_CLIP -> {
          val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
          if (clipText.startsWith("http://") || clipText.startsWith("https://")) {
            downloadsVm.onIncomingSharedText(clipText)
          }
          AppRoute.DownloadsCenter
        }
        else -> null
      }
    if (targetRoute != null) {
      navController.navigate(targetRoute) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
      }
      onShortcutConsumed()
    }
  }

  val topNavItems = remember {
    listOf(
      TopNavItem("الاستوديو", AppRoute.StudioHome, Icons.Filled.Home, Icons.Outlined.Home, "nav_studio"),
      TopNavItem("التنزيلات", AppRoute.DownloadsCenter, Icons.Filled.Download, Icons.Outlined.Download, "nav_downloads"),
      TopNavItem("المعرض", AppRoute.SmartGallery, Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary, "nav_gallery"),
      TopNavItem("الفحص", AppRoute.InspectorHub(0), Icons.Filled.Analytics, Icons.Outlined.Analytics, "nav_inspector"),
      TopNavItem("الإعدادات", AppRoute.SettingsPermissions, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings"),
    )
  }

  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = backStackEntry?.destination
  val isPlayerFullscreen = currentDestination?.hasRoute<AppRoute.ProPlayer>() == true
  val isBrowserFullscreen = currentDestination?.hasRoute<AppRoute.MediaSnifferBrowser>() == true
  val isEditorFullscreen = currentDestination?.hasRoute<AppRoute.VideoEditor>() == true
  val isAudioStudioFullscreen = currentDestination?.hasRoute<AppRoute.AudioStudio>() == true
  val isAutomationFullscreen = currentDestination?.hasRoute<AppRoute.AutomationStudio>() == true
  val isDoctorFullscreen = currentDestination?.hasRoute<AppRoute.VideoDoctor>() == true
  val isCaptureFullscreen = currentDestination?.hasRoute<AppRoute.CaptureStudio>() == true
  val isSecurityVaultFullscreen = currentDestination?.hasRoute<AppRoute.SecurityVault>() == true
  val hideChrome = isPlayerFullscreen || isBrowserFullscreen || isEditorFullscreen || isAudioStudioFullscreen || isAutomationFullscreen || isDoctorFullscreen || isCaptureFullscreen || isSecurityVaultFullscreen

  val navigateTop: (AppRoute) -> Unit = { route ->
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 700.dp && !hideChrome

    Scaffold(
      contentWindowInsets = if (isPlayerFullscreen) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      containerColor = MaterialTheme.colorScheme.background,
      bottomBar = {
        if (!useRail && !hideChrome) {
          NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            topNavItems.forEach { item ->
              val selected =
                when (item.route) {
                  is AppRoute.StudioHome -> currentDestination?.hasRoute<AppRoute.StudioHome>() == true
                  is AppRoute.DownloadsCenter -> currentDestination?.hasRoute<AppRoute.DownloadsCenter>() == true
                  is AppRoute.SmartGallery -> currentDestination?.hasRoute<AppRoute.SmartGallery>() == true
                  is AppRoute.InspectorHub -> currentDestination?.hasRoute<AppRoute.InspectorHub>() == true
                  is AppRoute.SettingsPermissions ->
                    currentDestination?.hasRoute<AppRoute.SettingsPermissions>() == true
                  else -> false
                }
              NavigationBarItem(
                selected = selected,
                onClick = { navigateTop(item.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                    contentDescription = item.label,
                  )
                },
                label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag(item.testTag),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useRail) {
          NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
            topNavItems.forEach { item ->
              val selected =
                when (item.route) {
                  is AppRoute.StudioHome -> currentDestination?.hasRoute<AppRoute.StudioHome>() == true
                  is AppRoute.DownloadsCenter -> currentDestination?.hasRoute<AppRoute.DownloadsCenter>() == true
                  is AppRoute.SmartGallery -> currentDestination?.hasRoute<AppRoute.SmartGallery>() == true
                  is AppRoute.InspectorHub -> currentDestination?.hasRoute<AppRoute.InspectorHub>() == true
                  is AppRoute.SettingsPermissions ->
                    currentDestination?.hasRoute<AppRoute.SettingsPermissions>() == true
                  else -> false
                }
              NavigationRailItem(
                selected = selected,
                onClick = { navigateTop(item.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                    contentDescription = item.label,
                  )
                },
                label = { Text(item.label, maxLines = 1) },
                modifier = Modifier.testTag(item.testTag),
              )
            }
          }
        }

        NavHost(
          navController = navController,
          startDestination = AppRoute.StudioHome,
          modifier = Modifier.weight(1f),
        ) {
          composable<AppRoute.StudioHome> {
            StudioHomeScreen(
              studioState = studioState,
              hardwareCodecCount =
                inspectorState.hardwareCodecs.count { it.isHardwareAccelerated },
              duplicateCount = inspectorState.duplicateGroups.size,
              onPickVideos = launchVideoPicker,
              onPickScanFolder = launchScanFolderPicker,
              onOpenGallery = { navigateTop(AppRoute.SmartGallery) },
              onOpenInspectorTab = { tab ->
                navController.navigate(AppRoute.InspectorHub(initialTab = tab)) {
                  launchSingleTop = true
                }
              },
              onOpenCodecs = { navigateTop(AppRoute.CodecInspector) },
              onOpenSettings = { navigateTop(AppRoute.SettingsPermissions) },
              onOpenWifiPortal = { navController.navigate(AppRoute.WifiPortal) },
              onOpenDlnaCaster = { navController.navigate(AppRoute.DlnaCaster) },
              onOpenTaskCenter = { navController.navigate(AppRoute.TaskCenter(0)) },
              onOpenDownloadsCenter = { navigateTop(AppRoute.DownloadsCenter) },
              onOpenSmartBrowser = { navController.navigate(AppRoute.MediaSnifferBrowser()) },
              onOpenVideoEditor = {
                navController.navigate(AppRoute.VideoEditor(projectId = 0L, initialTitle = "مشروع مونتاج جديد"))
              },
              onOpenAudioStudio = {
                navController.navigate(AppRoute.AudioStudio)
              },
              onOpenAutomationStudio = { tab ->
                ensureNotificationPermission()
                navController.navigate(AppRoute.AutomationStudio(initialTab = tab))
              },
              onOpenVideoDoctor = { tab ->
                navController.navigate(AppRoute.VideoDoctor(initialTab = tab))
              },
              onOpenCaptureStudio = { tab ->
                ensureNotificationPermission()
                navController.navigate(AppRoute.CaptureStudio(initialTab = tab))
              },
              onOpenSecurityVault = { tab ->
                navController.navigate(AppRoute.SecurityVault(initialTab = tab))
              },
              onOpenProjectInEditor = { proj ->
                navController.navigate(AppRoute.VideoEditor(projectId = proj.id, initialTitle = proj.title))
              },
              onOpenProPlayerLatest = {
                val firstAsset = inspectorState.allMedia.firstOrNull()
                if (firstAsset != null) {
                  navController.navigate(
                    AppRoute.ProPlayer(
                      uriString = firstAsset.uriString,
                      title = firstAsset.displayName,
                    )
                  )
                } else {
                  directPlayPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                  )
                }
              },
              onCreateProject = { title, res, ratio ->
                studioVm.createDraftProject(title, res, ratio)
              },
              onDeleteProject = { id -> studioVm.deleteProject(id) },
              onOpenRoadmapModule = { phase ->
                navController.navigate(
                  AppRoute.RoadmapModulePreview(
                    phaseNumber = phase.phaseNumber,
                    title = phase.title,
                    description = phase.description,
                  )
                )
              },
            )
          }

          composable<AppRoute.SmartGallery> {
            SmartGalleryScreen(
              state = inspectorState,
              onPickVideos = launchVideoPicker,
              onPickSafFolder = launchScanFolderPicker,
              onRescanFolders = { inspectorVm.rescanAllFolders() },
              onQueryChange = inspectorVm::updateQuery,
              onSelectAlbum = inspectorVm::selectAlbum,
              onSelectFormat = inspectorVm::selectFormat,
              onSelectResolutionTier = inspectorVm::selectResolutionTier,
              onSelectDurationTier = inspectorVm::selectDurationTier,
              onSelectTag = inspectorVm::selectTag,
              onToggleFavoritesOnly = inspectorVm::toggleFavoritesOnly,
              onResetFilters = inspectorVm::resetFilters,
              onToggleFavorite = inspectorVm::toggleFavorite,
              onAddTag = inspectorVm::addTag,
              onRemoveTag = inspectorVm::removeTag,
              onDeleteAsset = inspectorVm::deleteAsset,
              onPlayAsset = { asset ->
                navController.navigate(
                  AppRoute.ProPlayer(uriString = asset.uriString, title = asset.displayName)
                )
              },
              onEditAsset = { asset ->
                editorVm.addMediaAsset(asset)
                navController.navigate(AppRoute.VideoEditor(projectId = 0L, initialTitle = asset.displayName))
              },
            )
          }

          composable<AppRoute.InspectorHub> { backStack ->
            val route = backStack.toRoute<AppRoute.InspectorHub>()
            InspectorHubScreen(
              state = inspectorState,
              initialTab = route.initialTab,
              onPickVideos = launchVideoPicker,
              onPickSafFolder = launchScanFolderPicker,
              onLargeThresholdChange = studioVm::setLargeFileThresholdMb,
              onDeleteAsset = inspectorVm::deleteAsset,
            )
          }

          composable<AppRoute.CodecInspector> {
            CodecInspectorScreen(
              codecs = inspectorState.hardwareCodecs,
              onRefresh = { inspectorVm.refreshHardwareCodecs(logAudit = true) },
            )
          }

          composable<AppRoute.SettingsPermissions> {
            SettingsPermissionsScreen(
              settings = studioState.settings,
              onThemeModeChange = studioVm::setThemeMode,
              onPickSaveFolder = launchSaveFolderPicker,
              onAddScanFolder = launchScanFolderPicker,
              onRemoveScanFolder = studioVm::removeScanFolder,
              onRescanFolders = { inspectorVm.rescanAllFolders() },
              onLaunchPhotoPicker = launchVideoPicker,
              onLargeThresholdChange = studioVm::setLargeFileThresholdMb,
              onHammingThresholdChange = studioVm::setDHashHammingThreshold,
              onAutoComputeHashesChange = studioVm::setAutoComputeHashes,
              onPreferredQualityChange = studioVm::setPreferredQuality,
              onLanguageChange = { lang ->
                studioVm.setAppLanguage(lang)
                context.getSharedPreferences("videhatak_locale", Context.MODE_PRIVATE)
                  .edit()
                  .putString("app_language", lang)
                  .apply()
                (context as? Activity)?.recreate()
              },
              onExportDefaultsChange = studioVm::setDefaultExportPreferences,
              onThermalAndChargingChange = studioVm::setThermalAndBatteryGuard,
              onToggleFloatingToolbox = { enable ->
                if (enable) {
                  if (Settings.canDrawOverlays(context)) {
                    ensureNotificationPermission()
                    studioVm.setFloatingToolboxEnabled(true)
                    FloatingToolboxService.start(context)
                  } else {
                    val overlayIntent =
                      Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                      )
                    context.startActivity(overlayIntent)
                  }
                } else {
                  studioVm.setFloatingToolboxEnabled(false)
                  FloatingToolboxService.stop(context)
                }
              },
              onSaveNetworkPrefs = { wifi, doh, host, port ->
                studioVm.updateQuickNetworkPrefs(wifi, doh, host, port)
              },
              onOpenSecurityVault = { tab ->
                navController.navigate(AppRoute.SecurityVault(initialTab = tab))
              },
            )
          }

          composable<AppRoute.SecurityVault> { backStack ->
            val args = backStack.toRoute<AppRoute.SecurityVault>()
            SecurityVaultAndBackupScreen(
              viewModel = securityVm,
              initialTab = args.initialTab,
              onPlayVaultVideo = { uri, title ->
                navController.navigate(AppRoute.ProPlayer(uriString = uri, title = title))
              },
              onUpdateThermalAndCharging = studioVm::setThermalAndBatteryGuard,
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.ProPlayer> { backStack ->
            val args = backStack.toRoute<AppRoute.ProPlayer>()
            ProPlayerScreen(
              viewModel = playerVm,
              initialUri = args.uriString,
              initialTitle = args.title,
              onSendToEditor = { uri, title ->
                navController.navigate(
                  AppRoute.VideoEditor(projectId = 0L, initialTitle = title, seedMediaUri = uri)
                )
              },
              onBack = {
                if (args.uriString.contains("vault_play")) {
                  PrivateVaultEngine.clearDecryptedPlaybackCache(context)
                }
                navController.popBackStack()
              },
            )
          }

          composable<AppRoute.WifiPortal> {
            WifiPortalScreen(
              state = connectivityState,
              onToggleServer = connectivityVm::toggleWifiPortal,
              onAddRemoteDownload = connectivityVm::addRemoteDownloadUrl,
              onRemoveDownload = connectivityVm::removeDownloadRecord,
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.DlnaCaster> {
            DlnaCasterScreen(
              state = connectivityState,
              onDiscoverTvs = connectivityVm::discoverSmartTvs,
              onSelectTv = connectivityVm::selectDlnaDevice,
              onCastAsset = connectivityVm::castAssetToSelectedTv,
              onControlTv = connectivityVm::controlTvPlayback,
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.TaskCenter> { backStack ->
            val args = backStack.toRoute<AppRoute.TaskCenter>()
            TaskCenterAndRecipesScreen(
              state = connectivityState,
              initialTab = args.initialTab,
              onRunRecipe = connectivityVm::runPipelineRecipe,
              onCreateRecipe = connectivityVm::createCustomRecipe,
              onDeleteRecipe = connectivityVm::deleteRecipe,
              onClearTasks = connectivityVm::clearTaskHistory,
              onRemoveDownload = connectivityVm::removeDownloadRecord,
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.DownloadsCenter> {
            DownloadsCenterScreen(
              state = downloadsState,
              onUrlChange = { downloadsVm.updateUrlInput(it) },
              onExtractMetadata = { downloadsVm.extractMetadata(it) },
              onStartExtractedDownload = { fid, q, audio, afmt, ed, subs, splitCh, range ->
                ensureNotificationPermission()
                downloadsVm.enqueueExtractedDownload(
                  formatId = fid,
                  qualityLabel = q,
                  isAudioOnly = audio,
                  audioFormat = afmt,
                  editorReadyMode = ed,
                  downloadAllSubtitles = subs,
                  splitChapters = splitCh,
                  clipRangeSpec = range,
                )
              },
              onImportBatchTxt = { uri ->
                ensureNotificationPermission()
                downloadsVm.importBatchTxt(uri)
              },
              onOpenSmartBrowser = { url ->
                navController.navigate(AppRoute.MediaSnifferBrowser(initialUrl = url))
              },
              onStartLiveRecording = { url, title ->
                ensureNotificationPermission()
                downloadsVm.startLiveStreamRecording(url, title)
              },
              onStopLiveRecording = { downloadsVm.stopLiveStreamRecording() },
              onCancelDownload = downloadsVm::cancelDownload,
              onRetryDownload = { rec ->
                ensureNotificationPermission()
                downloadsVm.retryDownload(rec)
              },
              onDeleteDownload = downloadsVm::deleteDownloadRecord,
              onPlayDownloadedFile = { uri, title ->
                navController.navigate(AppRoute.ProPlayer(uriString = uri, title = title))
              },
              onEditDownloadedFile = { uri, title ->
                navController.navigate(
                  AppRoute.VideoEditor(projectId = 0L, initialTitle = title, seedMediaUri = uri)
                )
              },
              onDeleteClipboardItem = downloadsVm::deleteClipboardHistoryItem,
              onClearClipboardHistory = downloadsVm::clearClipboardHistory,
              onSubscribeCurrentPlaylist = { downloadsVm.subscribeCurrentPlaylist() },
              onAddSubscription = downloadsVm::addSubscriptionUrl,
              onToggleSubscriptionAuto = downloadsVm::toggleSubscriptionAutoDownload,
              onCheckSubscriptionNow = downloadsVm::checkSubscriptionNow,
              onDeleteSubscription = downloadsVm::deleteSubscription,
              onSaveNetworkSettings = downloadsVm::saveNetworkSettings,
            )
          }

          composable<AppRoute.MediaSnifferBrowser> { backStack ->
            val args = backStack.toRoute<AppRoute.MediaSnifferBrowser>()
            MediaSnifferWebViewScreen(
              initialUrl = args.initialUrl,
              onDownloadSniffedItem = { item ->
                ensureNotificationPermission()
                downloadsVm.enqueueSniffedMedia(item)
                navController.popBackStack()
              },
              onInspectUrlInDownloader = { url, cookie ->
                downloadsVm.extractMetadata(url, cookie)
                navController.popBackStack()
              },
              onRecordLiveStream = { url, title, cookie ->
                ensureNotificationPermission()
                downloadsVm.startLiveStreamRecording(url, title, cookie)
                navController.popBackStack()
              },
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.VideoEditor> { backStack ->
            val args = backStack.toRoute<AppRoute.VideoEditor>()
            VideoEditorScreen(
              viewModel = editorVm,
              projectId = args.projectId,
              initialTitle = args.initialTitle.takeIf { it.isNotBlank() },
              seedMediaUri = args.seedMediaUri.takeIf { it.isNotBlank() },
              onPlayExportedVideo = { uri, title ->
                navController.navigate(AppRoute.ProPlayer(uriString = uri, title = title))
              },
              onOpenAudioStudio = {
                navController.navigate(AppRoute.AudioStudio)
              },
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.AudioStudio> {
            AudioStudioScreen(
              viewModel = audioVm,
              onPlayVideo = { uri, title ->
                navController.navigate(AppRoute.ProPlayer(uriString = uri, title = title))
              },
              onSendAudioToEditor = { uri, title ->
                editorVm.addExternalAudioToDraft(uri, title)
                navController.navigate(AppRoute.VideoEditor(projectId = 0L, initialTitle = "مشروع صوتي"))
              },
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.AutomationStudio> { backStack ->
            val args = backStack.toRoute<AppRoute.AutomationStudio>()
            AutomationStudioScreen(
              viewModel = automationVm,
              initialTab = args.initialTab,
              onPlayVideo = { uri, title ->
                navController.navigate(AppRoute.ProPlayer(uriString = uri, title = title))
              },
              onSendVideoToEditor = { uri, title ->
                navController.navigate(
                  AppRoute.VideoEditor(projectId = 0L, initialTitle = title, seedMediaUri = uri)
                )
              },
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.VideoDoctor> { backStack ->
            val args = backStack.toRoute<AppRoute.VideoDoctor>()
            VideoDoctorScreen(
              viewModel = doctorVm,
              initialTab = args.initialTab,
              onPlayVideo = { uri, title ->
                navController.navigate(AppRoute.ProPlayer(uriString = uri, title = title))
              },
              onSendVideoToEditor = { uri, title ->
                navController.navigate(
                  AppRoute.VideoEditor(projectId = 0L, initialTitle = title, seedMediaUri = uri)
                )
              },
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.CaptureStudio> { backStack ->
            val args = backStack.toRoute<AppRoute.CaptureStudio>()
            CaptureStudioScreen(
              viewModel = captureVm,
              initialTab = args.initialTab,
              onPlayVideo = { uri, title ->
                navController.navigate(AppRoute.ProPlayer(uriString = uri, title = title))
              },
              onSendVideoToEditor = { uri, title ->
                navController.navigate(
                  AppRoute.VideoEditor(projectId = 0L, initialTitle = title, seedMediaUri = uri)
                )
              },
              onBack = { navController.popBackStack() },
            )
          }

          composable<AppRoute.RoadmapModulePreview> { backStack ->
            val args = backStack.toRoute<AppRoute.RoadmapModulePreview>()
            RoadmapModulePreviewScreen(
              phaseNumber = args.phaseNumber,
              title = args.title,
              description = args.description,
              onBack = { navController.popBackStack() },
            )
          }
        }
      }
    }
  }
}

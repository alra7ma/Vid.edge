package com.example.ui.navigation

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.domain.util.DeepLinkDestination
import com.example.domain.util.ParsedDeepLink
import com.example.editor.TrackType
import com.example.security.FloatingToolboxService
import com.example.ui.viewmodel.AudioStudioViewModel
import com.example.ui.viewmodel.AutomationStudioViewModel
import com.example.ui.viewmodel.CaptureStudioViewModel
import com.example.ui.viewmodel.ConnectivityAndTasksUiState
import com.example.ui.viewmodel.ConnectivityAndTasksViewModel
import com.example.ui.viewmodel.DownloadsUiState
import com.example.ui.viewmodel.DownloadsViewModel
import com.example.ui.viewmodel.MediaInspectorUiState
import com.example.ui.viewmodel.MediaInspectorViewModel
import com.example.ui.viewmodel.ProPlayerViewModel
import com.example.ui.viewmodel.SecurityAndAdminViewModel
import com.example.ui.viewmodel.StudioUiState
import com.example.ui.viewmodel.StudioViewModel
import com.example.ui.viewmodel.VideoDoctorViewModel
import com.example.ui.viewmodel.VideoEditorUiState
import com.example.ui.viewmodel.VideoEditorViewModel

private data class TopNavItem(
  val label: String,
  val route: AppRoute,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

@Composable
fun VidehatakAppShell(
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
  studioState: StudioUiState,
  inspectorState: MediaInspectorUiState,
  connectivityState: ConnectivityAndTasksUiState,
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
  val hideChrome =
    isPlayerFullscreen ||
      currentDestination?.hasRoute<AppRoute.MediaSnifferBrowser>() == true ||
      currentDestination?.hasRoute<AppRoute.VideoEditor>() == true ||
      currentDestination?.hasRoute<AppRoute.AudioStudio>() == true ||
      currentDestination?.hasRoute<AppRoute.AutomationStudio>() == true ||
      currentDestination?.hasRoute<AppRoute.VideoDoctor>() == true ||
      currentDestination?.hasRoute<AppRoute.CaptureStudio>() == true ||
      currentDestination?.hasRoute<AppRoute.SecurityVault>() == true

  val navigateTop: (AppRoute) -> Unit = { route ->
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 700.dp && !hideChrome

    val navBarItemColors =
      NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    val navRailItemColors =
      NavigationRailItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
      )

    Scaffold(
      contentWindowInsets = if (isPlayerFullscreen) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
      snackbarHost = {
        SnackbarHost(hostState = snackbarHostState) { data ->
          Snackbar(
            snackbarData = data,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            actionColor = MaterialTheme.colorScheme.primary,
            shape = MaterialTheme.shapes.medium,
          )
        }
      },
      containerColor = MaterialTheme.colorScheme.background,
      bottomBar = {
        if (!useRail && !hideChrome) {
          NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
          ) {
            topNavItems.forEach { item ->
              val selected = isTopRouteSelected(item.route, currentDestination)
              NavigationBarItem(
                selected = selected,
                onClick = { navigateTop(item.route) },
                colors = navBarItemColors,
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
              val selected = isTopRouteSelected(item.route, currentDestination)
              NavigationRailItem(
                selected = selected,
                onClick = { navigateTop(item.route) },
                colors = navRailItemColors,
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

        VidehatakNavHost(
          navController = navController,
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
          launchVideoPicker = launchVideoPicker,
          launchScanFolderPicker = launchScanFolderPicker,
          launchSaveFolderPicker = launchSaveFolderPicker,
          launchDirectPlayPicker = {
            directPlayPickerLauncher.launch(
              PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
            )
          },
          ensureNotificationPermission = ensureNotificationPermission,
          navigateTop = navigateTop,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

private fun isTopRouteSelected(route: AppRoute, currentDestination: NavDestination?): Boolean =
  when (route) {
    is AppRoute.StudioHome -> currentDestination?.hasRoute<AppRoute.StudioHome>() == true
    is AppRoute.DownloadsCenter -> currentDestination?.hasRoute<AppRoute.DownloadsCenter>() == true
    is AppRoute.SmartGallery -> currentDestination?.hasRoute<AppRoute.SmartGallery>() == true
    is AppRoute.InspectorHub -> currentDestination?.hasRoute<AppRoute.InspectorHub>() == true
    is AppRoute.SettingsPermissions -> currentDestination?.hasRoute<AppRoute.SettingsPermissions>() == true
    else -> false
  }

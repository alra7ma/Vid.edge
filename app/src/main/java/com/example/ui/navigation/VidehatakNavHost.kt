package com.example.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.example.security.FloatingToolboxService
import com.example.security.PrivateVaultEngine
import com.example.ui.screens.AudioStudioScreen
import com.example.ui.screens.AutomationStudioScreen
import com.example.ui.screens.CaptureStudioScreen
import com.example.ui.screens.CodecInspectorScreen
import com.example.ui.screens.DlnaCasterScreen
import com.example.ui.screens.DownloadsCenterScreen
import com.example.ui.screens.InspectorHubScreen
import com.example.ui.screens.MediaSnifferWebViewScreen
import com.example.ui.screens.ProPlayerScreen
import com.example.ui.screens.SecurityVaultAndBackupScreen
import com.example.ui.screens.SettingsPermissionsScreen
import com.example.ui.screens.SmartGalleryScreen
import com.example.ui.screens.StudioHomeScreen
import com.example.ui.screens.TaskCenterAndRecipesScreen
import com.example.ui.screens.VideoDoctorScreen
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.screens.WifiPortalScreen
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
import com.example.ui.viewmodel.VideoEditorViewModel

@Composable
fun VidehatakNavHost(
  navController: NavHostController,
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
  launchVideoPicker: () -> Unit,
  launchScanFolderPicker: () -> Unit,
  launchSaveFolderPicker: () -> Unit,
  launchDirectPlayPicker: () -> Unit,
  ensureNotificationPermission: () -> Unit,
  navigateTop: (AppRoute) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current

  NavHost(
    navController = navController,
    startDestination = AppRoute.StudioHome,
    modifier = modifier,
    enterTransition = { fadeIn(animationSpec = tween(200)) },
    exitTransition = { fadeOut(animationSpec = tween(150)) },
    popEnterTransition = { fadeIn(animationSpec = tween(180)) },
    popExitTransition = { fadeOut(animationSpec = tween(150)) },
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
        onOpenGalleryFavorites = {
          inspectorVm.resetFilters()
          inspectorVm.toggleFavoritesOnly()
          navigateTop(AppRoute.SmartGallery)
        },
        onOpenInspectorTab = { tab ->
          navController.navigateSingleTop(AppRoute.InspectorHub(initialTab = tab))
        },
        onOpenCodecs = { navigateTop(AppRoute.CodecInspector) },
        onOpenSettings = { navigateTop(AppRoute.SettingsPermissions) },
        onOpenWifiPortal = { navController.navigateSingleTop(AppRoute.WifiPortal) },
        onOpenDlnaCaster = { navController.navigateSingleTop(AppRoute.DlnaCaster) },
        onOpenTaskCenter = { navController.navigateSingleTop(AppRoute.TaskCenter(0)) },
        onOpenDownloadsCenter = { navigateTop(AppRoute.DownloadsCenter) },
        onOpenSmartBrowser = { navController.navigateSingleTop(AppRoute.MediaSnifferBrowser()) },
        onOpenVideoEditor = {
          navController.navigateSingleTop(AppRoute.VideoEditor(projectId = 0L, initialTitle = "مشروع مونتاج جديد"))
        },
        onOpenAudioStudio = {
          navController.navigateSingleTop(AppRoute.AudioStudio)
        },
        onOpenAutomationStudio = { tab ->
          ensureNotificationPermission()
          navController.navigateSingleTop(AppRoute.AutomationStudio(initialTab = tab))
        },
        onOpenVideoDoctor = { tab ->
          navController.navigateSingleTop(AppRoute.VideoDoctor(initialTab = tab))
        },
        onOpenCaptureStudio = { tab ->
          ensureNotificationPermission()
          navController.navigateSingleTop(AppRoute.CaptureStudio(initialTab = tab))
        },
        onOpenSecurityVault = { tab ->
          navController.navigateSingleTop(AppRoute.SecurityVault(initialTab = tab))
        },
        onOpenProjectInEditor = { proj ->
          navController.navigateSingleTop(AppRoute.VideoEditor(projectId = proj.id, initialTitle = proj.title))
        },
        onOpenProPlayerLatest = {
          val firstAsset = inspectorState.allMedia.firstOrNull()
          if (firstAsset != null) {
            navController.navigateSingleTop(
              AppRoute.ProPlayer(
                uriString = firstAsset.uriString,
                title = firstAsset.displayName,
              )
            )
          } else {
            launchDirectPlayPicker()
          }
        },
        onCreateProject = { title, res, ratio ->
          studioVm.createDraftProject(title, res, ratio)
        },
        onDeleteProject = { id -> studioVm.deleteProject(id) },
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
          navController.navigateSingleTop(
            AppRoute.ProPlayer(uriString = asset.uriString, title = asset.displayName)
          )
        },
        onEditAsset = { asset ->
          editorVm.addMediaAsset(asset)
          navController.navigateSingleTop(AppRoute.VideoEditor(projectId = 0L, initialTitle = asset.displayName))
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
          context.findActivity()?.recreate()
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
          navController.navigateSingleTop(AppRoute.SecurityVault(initialTab = tab))
        },
      )
    }

    composable<AppRoute.SecurityVault> { backStack ->
      val args = backStack.toRoute<AppRoute.SecurityVault>()
      SecurityVaultAndBackupScreen(
        viewModel = securityVm,
        initialTab = args.initialTab,
        onPlayVaultVideo = { uri, title ->
          navController.navigateSingleTop(AppRoute.ProPlayer(uriString = uri, title = title))
        },
        onUpdateThermalAndCharging = studioVm::setThermalAndBatteryGuard,
        onBack = { navController.popBackStack() },
      )
    }

    composable<AppRoute.ProPlayer> { backStack ->
      val args = backStack.toRoute<AppRoute.ProPlayer>()
      DisposableEffect(args.uriString) {
        onDispose {
          if (args.uriString.contains("vault_play")) {
            PrivateVaultEngine.clearDecryptedPlaybackCache(context)
          }
        }
      }
      ProPlayerScreen(
        viewModel = playerVm,
        initialUri = args.uriString,
        initialTitle = args.title,
        onSendToEditor = { uri, title ->
          navController.navigateSingleTop(
            AppRoute.VideoEditor(projectId = 0L, initialTitle = title, seedMediaUri = uri)
          )
        },
        onBack = {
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
          navController.navigateSingleTop(AppRoute.MediaSnifferBrowser(initialUrl = url))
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
          navController.navigateSingleTop(AppRoute.ProPlayer(uriString = uri, title = title))
        },
        onEditDownloadedFile = { uri, title ->
          navController.navigateSingleTop(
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
          navController.navigateSingleTop(AppRoute.ProPlayer(uriString = uri, title = title))
        },
        onOpenAudioStudio = {
          navController.navigateSingleTop(AppRoute.AudioStudio)
        },
        onBack = { navController.popBackStack() },
      )
    }

    composable<AppRoute.AudioStudio> {
      AudioStudioScreen(
        viewModel = audioVm,
        onPlayVideo = { uri, title ->
          navController.navigateSingleTop(AppRoute.ProPlayer(uriString = uri, title = title))
        },
        onSendAudioToEditor = { uri, title ->
          editorVm.addExternalAudioToDraft(uri, title)
          navController.navigateSingleTop(AppRoute.VideoEditor(projectId = 0L, initialTitle = "مشروع صوتي"))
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
          navController.navigateSingleTop(AppRoute.ProPlayer(uriString = uri, title = title))
        },
        onSendVideoToEditor = { uri, title ->
          navController.navigateSingleTop(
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
          navController.navigateSingleTop(AppRoute.ProPlayer(uriString = uri, title = title))
        },
        onSendVideoToEditor = { uri, title ->
          navController.navigateSingleTop(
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
          navController.navigateSingleTop(AppRoute.ProPlayer(uriString = uri, title = title))
        },
        onSendVideoToEditor = { uri, title ->
          navController.navigateSingleTop(
            AppRoute.VideoEditor(projectId = 0L, initialTitle = title, seedMediaUri = uri)
          )
        },
        onBack = { navController.popBackStack() },
      )
    }
  }
}

private fun NavHostController.navigateSingleTop(route: AppRoute) {
  navigate(route) { launchSingleTop = true }
}

private fun Context.findActivity(): Activity? {
  var current: Context = this
  while (current is ContextWrapper) {
    if (current is Activity) return current
    current = current.baseContext
  }
  return null
}

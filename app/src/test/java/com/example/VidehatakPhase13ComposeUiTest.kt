package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.ui.screens.DownloadsCenterScreen
import com.example.ui.screens.SettingsPermissionsScreen
import com.example.ui.screens.SmartGalleryScreen
import com.example.ui.screens.StudioHomeScreen
import com.example.ui.theme.VidehatakTheme
import com.example.ui.viewmodel.DownloadsUiState
import com.example.ui.viewmodel.MediaInspectorUiState
import com.example.ui.viewmodel.StudioUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
  sdk = [36],
  application = android.app.Application::class,
  qualifiers = "w412dp-h915dp-xhdpi",
)
class VidehatakPhase13ComposeUiTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun studioHomeScreen_rendersRtlHeroAndTriggersImport() {
    var pickClicked = false
    composeTestRule.setContent {
      VidehatakTheme(themeMode = ThemeMode.DARK, appLanguage = "ar") {
        StudioHomeScreen(
          studioState = StudioUiState(totalVideos = 12, favoriteCount = 3),
          hardwareCodecCount = 4,
          duplicateCount = 1,
          onPickVideos = { pickClicked = true },
          onPickScanFolder = {},
          onOpenGallery = {},
          onOpenInspectorTab = {},
          onOpenCodecs = {},
          onOpenSettings = {},
          onCreateProject = { _, _, _ -> },
          onDeleteProject = {},
          onOpenRoadmapModule = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("استوديو فيديوهاتك edge").assertIsDisplayed()
    composeTestRule
      .onNodeWithTag("hero_import_video_button")
      .assertIsDisplayed()
      .assertIsEnabled()
      .performClick()
    composeTestRule.waitForIdle()
    assertTrue(pickClicked)
  }

  @Test
  fun smartGalleryScreen_rendersEmptyStateAndForwardsSearchQuery() {
    var typedQuery = ""
    var picked = false
    composeTestRule.setContent {
      var uiState by remember { mutableStateOf(MediaInspectorUiState()) }
      VidehatakTheme(themeMode = ThemeMode.DARK, appLanguage = "ar") {
        SmartGalleryScreen(
          state = uiState,
          onPickVideos = { picked = true },
          onPickSafFolder = {},
          onRescanFolders = {},
          onQueryChange = { q ->
            typedQuery = q
            uiState = uiState.copy(filterState = uiState.filterState.copy(query = q))
          },
          onSelectAlbum = {},
          onSelectFormat = {},
          onSelectResolutionTier = {},
          onSelectDurationTier = {},
          onSelectTag = {},
          onToggleFavoritesOnly = {},
          onResetFilters = {},
          onToggleFavorite = {},
          onAddTag = { _, _ -> },
          onRemoveTag = { _, _ -> },
          onDeleteAsset = { _, _ -> },
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("gallery_search_field").performTextInput("مونتاج")
    composeTestRule.waitForIdle()
    composeTestRule
      .onNodeWithTag("smart_gallery_list")
      .performScrollToNode(hasTestTag("empty_pick_videos_button"))
    composeTestRule.onNodeWithTag("empty_pick_videos_button").performClick()
    composeTestRule.waitForIdle()
    assertEquals("مونتاج", typedQuery)
    assertTrue(picked)
  }

  @Test
  fun downloadsCenterScreen_disablesFetchButtonWhileExtractingAndShowsEmptyQueueTab() {
    // Pause autoAdvance while indeterminate CircularProgressIndicator is active so waitForIdle cannot spin.
    composeTestRule.mainClock.autoAdvance = false
    lateinit var setExtracting: (Boolean) -> Unit
    composeTestRule.setContent {
      var uiState by remember {
        mutableStateOf(
          DownloadsUiState(isExtracting = true, urlInput = "https://example.com/v.mp4")
        )
      }
      setExtracting = { extracting -> uiState = uiState.copy(isExtracting = extracting) }
      VidehatakTheme(themeMode = ThemeMode.DARK, appLanguage = "ar") {
        DownloadsCenterScreen(
          state = uiState,
          onUrlChange = {},
          onExtractMetadata = {},
          onStartExtractedDownload = { _, _, _, _, _, _, _, _ -> },
          onImportBatchTxt = {},
          onOpenSmartBrowser = {},
          onStartLiveRecording = { _, _ -> },
          onStopLiveRecording = {},
          onCancelDownload = {},
          onRetryDownload = {},
          onDeleteDownload = {},
          onPlayDownloadedFile = { _, _ -> },
          onDeleteClipboardItem = {},
          onClearClipboardHistory = {},
          onSubscribeCurrentPlaylist = {},
          onAddSubscription = { _, _, _ -> },
          onToggleSubscriptionAuto = {},
          onCheckSubscriptionNow = {},
          onDeleteSubscription = {},
          onSaveNetworkSettings = { _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
        )
      }
    }
    composeTestRule.mainClock.advanceTimeBy(100L)
    composeTestRule.onNodeWithTag("fetch_metadata_btn").assertIsNotEnabled()

    composeTestRule.runOnUiThread { setExtracting(false) }
    composeTestRule.mainClock.autoAdvance = true
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("downloads_tab_1").performClick()
    composeTestRule.waitForIdle()
    composeTestRule
      .onNodeWithText("طابور التنزيلات فارغ. الصق رابطاً أو استخدم المتصفح القانص لبدء التحميل في الخلفية.")
      .assertIsDisplayed()
  }

  @Test
  fun settingsPermissionsScreen_switchesThemeModeChipCleanly() {
    var selectedMode: ThemeMode? = null
    composeTestRule.setContent {
      VidehatakTheme(themeMode = ThemeMode.SYSTEM, appLanguage = "ar") {
        SettingsPermissionsScreen(
          settings = AppSettings(themeMode = ThemeMode.SYSTEM),
          onThemeModeChange = { selectedMode = it },
          onPickSaveFolder = {},
          onAddScanFolder = {},
          onRemoveScanFolder = {},
          onRescanFolders = {},
          onLaunchPhotoPicker = {},
          onLargeThresholdChange = {},
          onHammingThresholdChange = {},
          onAutoComputeHashesChange = {},
          onPreferredQualityChange = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule
      .onNodeWithTag("settings_list")
      .performScrollToNode(hasTestTag("theme_chip_LIGHT"))
    composeTestRule.onNodeWithTag("theme_chip_LIGHT").performClick()
    composeTestRule.waitForIdle()
    assertEquals(ThemeMode.LIGHT, selectedMode)
  }
}

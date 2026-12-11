package com.example.ui.viewmodel

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.editor.MlKitVisionEngine
import com.example.editor.SmilingFrameCandidate
import com.example.editor.TimelineClip
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import com.example.editor.doctor.AdvancedGifConfig
import com.example.editor.doctor.AnimatedWebpStickerConfig
import com.example.editor.doctor.DeviceMockupConfig
import com.example.editor.doctor.FrameExportBundleResult
import com.example.editor.doctor.FrameOcrResult
import com.example.editor.doctor.GifAndWebpStickerEngine
import com.example.editor.doctor.MediaHealthReport
import com.example.editor.doctor.OcrAndFrameSheetEngine
import com.example.editor.doctor.PlatformComplianceReport
import com.example.editor.doctor.PlatformTarget
import com.example.editor.doctor.PublishKitAndReportEngine
import com.example.editor.doctor.PublishKitResult
import com.example.editor.doctor.SplitComparisonStyle
import com.example.editor.doctor.SplitScreenVideoConfig
import com.example.editor.doctor.SpriteSheetResult
import com.example.editor.doctor.ThumbnailAndMockupStudioEngine
import com.example.editor.doctor.ThumbnailStudioConfig
import com.example.editor.doctor.VideoDoctorAnalysisEngine
import com.example.editor.doctor.VideoDoctorComplianceAndDiffMath
import com.example.editor.doctor.VisualDiffResult
import com.example.player.ClipAndPaletteEngine
import com.example.wallpaper.VidehatakLiveWallpaperService
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VideoDoctorUiState(
  val libraryMedia: List<MediaAsset> = emptyList(),
  val healthReport: MediaHealthReport? = null,
  val selectedPlatform: PlatformTarget = PlatformTarget.YOUTUBE_SHORTS,
  val complianceReport: PlatformComplianceReport? = null,
  val safeZoneOverlayEnabled: Boolean = true,
  val previewFrameBitmap: Bitmap? = null,
  val compareUriString: String = "",
  val compareDisplayName: String = "",
  val visualDiffResult: VisualDiffResult? = null,
  val splitComparisonStyle: SplitComparisonStyle = SplitComparisonStyle.SWEEP_SLIDER,
  val audioSyncOffsetMs: Long = 0L,
  val isSyncPreviewPlaying: Boolean = false,
  val publishKitTitle: String = "حزمة نشر احترافية",
  val publishKitSrtText: String = "",
  val lastPublishKit: PublishKitResult? = null,
  val inspectTimestampMs: Long = 1000L,
  val ocrResult: FrameOcrResult? = null,
  val frameIntervalSec: Float = 2f,
  val lastFrameBundle: FrameExportBundleResult? = null,
  val contactCols: Int = 4,
  val contactRows: Int = 3,
  val spriteResult: SpriteSheetResult? = null,
  val gifConfig: AdvancedGifConfig = AdvancedGifConfig(),
  val stickerConfig: AnimatedWebpStickerConfig = AnimatedWebpStickerConfig(),
  val thumbConfig: ThumbnailStudioConfig = ThumbnailStudioConfig(),
  val thumbPreviewBitmap: Bitmap? = null,
  val thumbSmileCandidates: List<SmilingFrameCandidate> = emptyList(),
  val splitScreenConfig: SplitScreenVideoConfig = SplitScreenVideoConfig(),
  val deviceMockupConfig: DeviceMockupConfig = DeviceMockupConfig(),
  val liveWallpaperUri: String = "",
  val liveWallpaperMuted: Boolean = true,
  val liveWallpaperScaleCrop: Boolean = true,
  val isBusy: Boolean = false,
  val progressPercent: Int = 0,
  val progressMessage: String = "",
  val statusMessage: String? = null,
  val recentOutputs: List<PersistedAutomationOutput> = emptyList(),
)

class VideoDoctorViewModel(
  application: Application,
  private val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val ctx get() = getApplication<Application>()

  private val healthReport = MutableStateFlow<MediaHealthReport?>(null)
  private val selectedPlatform = MutableStateFlow(PlatformTarget.YOUTUBE_SHORTS)
  private val safeZoneOverlayEnabled = MutableStateFlow(true)
  private val previewFrameBitmap = MutableStateFlow<Bitmap?>(null)
  private val compareUriString = MutableStateFlow("")
  private val compareDisplayName = MutableStateFlow("")
  private val visualDiffResult = MutableStateFlow<VisualDiffResult?>(null)
  private val splitComparisonStyle = MutableStateFlow(SplitComparisonStyle.SWEEP_SLIDER)
  private val audioSyncOffsetMs = MutableStateFlow(0L)
  private val isSyncPreviewPlaying = MutableStateFlow(false)
  private val publishKitTitle = MutableStateFlow("حزمة نشر فيديوهاتك")
  private val publishKitSrtText = MutableStateFlow("")
  private val lastPublishKit = MutableStateFlow<PublishKitResult?>(null)
  private val inspectTimestampMs = MutableStateFlow(1000L)
  private val ocrResult = MutableStateFlow<FrameOcrResult?>(null)
  private val frameIntervalSec = MutableStateFlow(2f)
  private val lastFrameBundle = MutableStateFlow<FrameExportBundleResult?>(null)
  private val contactCols = MutableStateFlow(4)
  private val contactRows = MutableStateFlow(3)
  private val spriteResult = MutableStateFlow<SpriteSheetResult?>(null)
  private val gifConfig = MutableStateFlow(AdvancedGifConfig())
  private val stickerConfig = MutableStateFlow(AnimatedWebpStickerConfig())
  private val thumbConfig = MutableStateFlow(ThumbnailStudioConfig())
  private val thumbPreviewBitmap = MutableStateFlow<Bitmap?>(null)
  private val thumbSmileCandidates = MutableStateFlow<List<SmilingFrameCandidate>>(emptyList())
  private val splitScreenConfig = MutableStateFlow(SplitScreenVideoConfig())
  private val deviceMockupConfig = MutableStateFlow(DeviceMockupConfig())
  private val isBusy = MutableStateFlow(false)
  private val progressPercent = MutableStateFlow(0)
  private val progressMessage = MutableStateFlow("")
  private val statusMessage = MutableStateFlow<String?>(null)
  private val recentOutputs = MutableStateFlow<List<PersistedAutomationOutput>>(emptyList())

  private var syncVideoPlayer: ExoPlayer? = null
  private var syncAudioPlayer: ExoPlayer? = null
  private var syncLoopJob: Job? = null
  private var thumbBaseBitmap: Bitmap? = null

  private val coreFlow =
    combine(
      mediaRepository.allMediaFlow,
      healthReport,
      selectedPlatform,
      safeZoneOverlayEnabled,
      previewFrameBitmap,
    ) { media, health, plat, safeZone, frame ->
      val comp = health?.let { VideoDoctorComplianceAndDiffMath.evaluatePlatformCompliance(it, plat) }
      CorePart(media, health, plat, comp, safeZone, frame)
    }

  private val diffAndSyncFlow =
    combine(
      compareUriString,
      compareDisplayName,
      visualDiffResult,
      splitComparisonStyle,
      combine(audioSyncOffsetMs, isSyncPreviewPlaying, publishKitTitle, publishKitSrtText, lastPublishKit) { a, p, t, s, k ->
        SyncPublishSub(a, p, t, s, k)
      },
    ) { cUri, cName, diff, style, sub ->
      DiffSyncPart(cUri, cName, diff, style, sub)
    }

  private val ocrAndStickerFlow =
    combine(
      inspectTimestampMs,
      ocrResult,
      frameIntervalSec,
      lastFrameBundle,
      combine(contactCols, contactRows, spriteResult, gifConfig, stickerConfig) { cc, cr, sp, gif, st ->
        SheetGifSub(cc, cr, sp, gif, st)
      },
    ) { ts, ocr, iv, bundle, sub ->
      OcrSheetPart(ts, ocr, iv, bundle, sub)
    }

  private val studioAndStatusFlow =
    combine(
      thumbConfig,
      thumbPreviewBitmap,
      thumbSmileCandidates,
      combine(splitScreenConfig, deviceMockupConfig, settingsRepository.settingsFlow) { sp, mock, settings ->
        Triple(sp, mock, settings)
      },
      combine(isBusy, progressPercent, progressMessage, statusMessage, recentOutputs) { b, pct, pm, sm, out ->
        StatusPart(b, pct, pm, sm, out)
      },
    ) { tc, tb, sm, triple, status ->
      StudioPart(tc, tb, sm, triple.first, triple.second, triple.third, status)
    }

  val uiState: StateFlow<VideoDoctorUiState> =
    combine(coreFlow, diffAndSyncFlow, ocrAndStickerFlow, studioAndStatusFlow) { c, d, o, s ->
      VideoDoctorUiState(
        libraryMedia = c.media,
        healthReport = c.health,
        selectedPlatform = c.plat,
        complianceReport = c.comp,
        safeZoneOverlayEnabled = c.safeZone,
        previewFrameBitmap = c.frame,
        compareUriString = d.cUri,
        compareDisplayName = d.cName,
        visualDiffResult = d.diff,
        splitComparisonStyle = d.style,
        audioSyncOffsetMs = d.sub.offset,
        isSyncPreviewPlaying = d.sub.playing,
        publishKitTitle = d.sub.title,
        publishKitSrtText = d.sub.srt,
        lastPublishKit = d.sub.kit,
        inspectTimestampMs = o.ts,
        ocrResult = o.ocr,
        frameIntervalSec = o.iv,
        lastFrameBundle = o.bundle,
        contactCols = o.sub.cols,
        contactRows = o.sub.rows,
        spriteResult = o.sub.sprite,
        gifConfig = o.sub.gif,
        stickerConfig = o.sub.sticker,
        thumbConfig = s.tc,
        thumbPreviewBitmap = s.tb,
        thumbSmileCandidates = s.smiles,
        splitScreenConfig = s.splitCfg,
        deviceMockupConfig = s.mockCfg,
        liveWallpaperUri = s.settings.liveWallpaperVideoUri,
        liveWallpaperMuted = s.settings.liveWallpaperMuted,
        liveWallpaperScaleCrop = s.settings.liveWallpaperScaleCrop,
        isBusy = s.status.busy,
        progressPercent = s.status.pct,
        progressMessage = s.status.msg,
        statusMessage = s.status.statusMsg,
        recentOutputs = s.status.outputs,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VideoDoctorUiState())

  fun obtainSyncVideoPlayer(): ExoPlayer {
    syncVideoPlayer?.let { return it }
    return ExoPlayer.Builder(ctx).build().apply {
      volume = 0f
      repeatMode = Player.REPEAT_MODE_ONE
    }.also { syncVideoPlayer = it }
  }

  private fun obtainSyncAudioPlayer(): ExoPlayer {
    syncAudioPlayer?.let { return it }
    return ExoPlayer.Builder(ctx).build().apply {
      volume = 1f
      repeatMode = Player.REPEAT_MODE_ONE
    }.also { syncAudioPlayer = it }
  }

  fun selectPrimaryVideo(uriString: String) {
    viewModelScope.launch {
      isBusy.value = true
      progressPercent.value = 15
      progressMessage.value = "فحص المواصفات وصحة الذرات وحساب SHA-256..."
      val report = VideoDoctorAnalysisEngine.inspectMediaHealth(ctx, uriString)
      healthReport.value = report
      inspectTimestampMs.value = (report.durationMs / 3L).coerceAtMost(report.durationMs)
      publishKitTitle.value = report.displayName.substringBeforeLast('.')
      gifConfig.value = gifConfig.value.copy(startMs = 0L, endMs = report.durationMs.coerceAtMost(4000L))
      stickerConfig.value = stickerConfig.value.copy(startMs = 0L, endMs = report.durationMs.coerceAtMost(2800L))

      val bmp = ClipAndPaletteEngine.extractFrameAt(ctx, uriString.toUri(), inspectTimestampMs.value)
      previewFrameBitmap.value = bmp
      if (bmp != null) {
        thumbBaseBitmap = bmp
        val pal = ClipAndPaletteEngine.extractDominantPalette(bmp)
        thumbConfig.value = thumbConfig.value.copy(primaryColorArgb = pal.vibrant, accentColorArgb = pal.secondaryGlow)
        refreshThumbnailPreview()
      }

      // Prepare Live Sync players
      val vP = obtainSyncVideoPlayer()
      val aP = obtainSyncAudioPlayer()
      vP.setMediaItem(MediaItem.fromUri(uriString.toUri()))
      aP.setMediaItem(MediaItem.fromUri(uriString.toUri()))
      vP.prepare(); aP.prepare()
      vP.playWhenReady = false; aP.playWhenReady = false
      isSyncPreviewPlaying.value = false

      isBusy.value = false
      progressPercent.value = 0
      progressMessage.value = ""
      statusMessage.value = "تم فحص ${report.displayName} بنجاح"
    }
  }

  fun selectCompareVideo(uriString: String) {
    viewModelScope.launch {
      val probe = AutomationOutputStorage.probeMediaUri(ctx, uriString)
      compareUriString.value = uriString
      compareDisplayName.value = probe.displayName
      runVisualDiffNow()
    }
  }

  fun selectPlatform(platform: PlatformTarget) { selectedPlatform.value = platform }
  fun toggleSafeZoneOverlay() { safeZoneOverlayEnabled.value = !safeZoneOverlayEnabled.value }

  fun repairContainerNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("إصلاح تغليف الحاوية") { folder ->
      VideoDoctorAnalysisEngine.repairMediaContainer(ctx, h.uriString, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun autoFixPlatformCompliance() {
    val h = healthReport.value ?: return
    val p = selectedPlatform.value
    if (isBusy.value) return
    runSingleOutputTask("الإصلاح التلقائي لـ ${p.labelAr}") { folder ->
      VideoDoctorAnalysisEngine.autoFixForPlatform(ctx, h, p, folder) { pct, msg ->
        progressPercent.value = pct; progressMessage.value = msg
      }
    }
  }

  fun stripMetadataNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("مسح البيانات الوصفية") { folder ->
      VideoDoctorAnalysisEngine.stripMetadataLossless(ctx, h.uriString, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun runVisualDiffNow() {
    val a = healthReport.value?.uriString ?: return
    val b = compareUriString.value.takeIf { it.isNotBlank() } ?: return
    viewModelScope.launch {
      isBusy.value = true
      progressMessage.value = "حساب PSNR / SSIM وخريطة الفروقات..."
      val diff = VideoDoctorAnalysisEngine.computeVisualDiffAtTimestamp(ctx, a, b, inspectTimestampMs.value)
      visualDiffResult.value = diff
      isBusy.value = false
      progressMessage.value = ""
      statusMessage.value = diff?.let { "PSNR: ${"%.1f".format(it.metrics.psnrDb)} dB • SSIM: ${"%.3f".format(it.metrics.ssimScore)}" }
    }
  }

  fun setSplitComparisonStyle(style: SplitComparisonStyle) { splitComparisonStyle.value = style }

  fun exportBeforeAfterSplitVideo() {
    val a = healthReport.value?.uriString ?: return
    val b = compareUriString.value.takeIf { it.isNotBlank() } ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير فيديو مقارنة قبل/بعد") { folder ->
      ThumbnailAndMockupStudioEngine.exportBeforeAfterSplitVideo(ctx, a, b, splitComparisonStyle.value, 10, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun setAudioSyncOffsetMs(offsetMs: Long) {
    audioSyncOffsetMs.value = offsetMs.coerceIn(-2000L, 2000L)
    val vP = syncVideoPlayer ?: return
    val aP = syncAudioPlayer ?: return
    if (isSyncPreviewPlaying.value) {
      val target = (vP.currentPosition - audioSyncOffsetMs.value).coerceAtLeast(0L)
      aP.seekTo(target)
    }
  }

  fun toggleLiveAudioSyncPreview() {
    val h = healthReport.value ?: return
    val vP = obtainSyncVideoPlayer()
    val aP = obtainSyncAudioPlayer()
    if (isSyncPreviewPlaying.value) {
      vP.pause(); aP.pause()
      isSyncPreviewPlaying.value = false
      syncLoopJob?.cancel()
    } else {
      val startPos = vP.currentPosition.coerceIn(0L, h.durationMs)
      aP.seekTo((startPos - audioSyncOffsetMs.value).coerceAtLeast(0L))
      vP.play(); aP.play()
      isSyncPreviewPlaying.value = true
      syncLoopJob?.cancel()
      syncLoopJob =
        viewModelScope.launch {
          while (isActive && isSyncPreviewPlaying.value) {
            val expectedAudio = (vP.currentPosition - audioSyncOffsetMs.value).coerceAtLeast(0L)
            if (kotlin.math.abs(aP.currentPosition - expectedAudio) > 85L) {
              aP.seekTo(expectedAudio)
            }
            delay(250L)
          }
        }
    }
  }

  fun applyAudioSyncOffsetLossless() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("تطبيق تزامن الصوت (${audioSyncOffsetMs.value}ms)") { folder ->
      VideoDoctorAnalysisEngine.applyAudioSyncOffsetLossless(ctx, h.uriString, audioSyncOffsetMs.value, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun updatePublishKitFields(title: String, srt: String) {
    publishKitTitle.value = title
    publishKitSrtText.value = srt
  }

  fun generateSocialPublishKit() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    viewModelScope.launch {
      isBusy.value = true
      val settings = settingsRepository.settingsFlow.first()
      val kit =
        PublishKitAndReportEngine.generateSocialPublishKit(
          context = ctx,
          sourceUriString = h.uriString,
          kitTitle = publishKitTitle.value,
          coverBitmap = thumbPreviewBitmap.value,
          chapters = emptyList(),
          srtOverride = publishKitSrtText.value,
          saveFolderUriString = settings.saveFolderUri,
        ) { p, m -> progressPercent.value = p; progressMessage.value = m }
      lastPublishKit.value = kit
      if (kit != null) {
        logTask("توليد حزمة النشر الكاملة", kit.kitFolderName, kit.totalSizeBytes)
        statusMessage.value = "تم إنشاء مجلد حزمة النشر: ${kit.kitFolderName}"
      } else {
        statusMessage.value = "تعذر إنشاء حزمة النشر"
      }
      isBusy.value = false; progressPercent.value = 0; progressMessage.value = ""
    }
  }

  fun updateInspectTimestamp(tsMs: Long) {
    val h = healthReport.value ?: return
    val clean = tsMs.coerceIn(0L, h.durationMs)
    inspectTimestampMs.value = clean
    viewModelScope.launch {
      val bmp = ClipAndPaletteEngine.extractFrameAt(ctx, h.uriString.toUri(), clean) ?: return@launch
      previewFrameBitmap.value = bmp
      thumbBaseBitmap = bmp
      refreshThumbnailPreview()
    }
  }

  fun runFrameOcrNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    viewModelScope.launch {
      isBusy.value = true
      progressMessage.value = "قراءة النص من الإطار عبر Google ML Kit..."
      val res = OcrAndFrameSheetEngine.extractFrameOcr(ctx, h.uriString, inspectTimestampMs.value)
      ocrResult.value = res
      isBusy.value = false; progressMessage.value = ""
      statusMessage.value =
        if (res != null && res.fullText.isNotBlank()) "تم استخراج ${res.blocks.size} كتلة نصية"
        else "لم يتم العثور على نص واضح في هذا الإطار"
    }
  }

  fun copyTextToClipboard(text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Videhatak OCR", text))
    statusMessage.value = "تم نسخ النص إلى الحافظة"
  }

  fun setFrameIntervalSec(sec: Float) { frameIntervalSec.value = sec.coerceIn(0.5f, 30f) }

  fun exportSequentialFramesNow(asPng: Boolean = false) {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    viewModelScope.launch {
      isBusy.value = true
      val settings = settingsRepository.settingsFlow.first()
      val bundle =
        OcrAndFrameSheetEngine.exportSequentialFrames(ctx, h.uriString, frameIntervalSec.value, 30, asPng, settings.saveFolderUri) { p, m ->
          progressPercent.value = p; progressMessage.value = m
        }
      lastFrameBundle.value = bundle
      if (bundle != null) {
        logTask("استخراج لقطات متتابعة", "${bundle.exportedCount} لقطة", bundle.totalSizeBytes)
        statusMessage.value = "تم استخراج ${bundle.exportedCount} لقطة داخل ${bundle.folderDisplayName}"
      }
      isBusy.value = false; progressPercent.value = 0; progressMessage.value = ""
    }
  }

  fun setContactGrid(cols: Int, rows: Int) { contactCols.value = cols; contactRows.value = rows }

  fun exportContactSheetNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("إنتاج ورقة المعاينة Contact Sheet") { folder ->
      OcrAndFrameSheetEngine.generateContactSheet(ctx, h.uriString, contactCols.value, contactRows.value, h, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun exportSpriteSheetNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    viewModelScope.launch {
      isBusy.value = true
      val settings = settingsRepository.settingsFlow.first()
      val res =
        OcrAndFrameSheetEngine.generateSpriteSheetAndVtt(ctx, h.uriString, 5, 4, 192, settings.saveFolderUri) { p, m ->
          progressPercent.value = p; progressMessage.value = m
        }
      spriteResult.value = res
      if (res != null) {
        recentOutputs.value = listOf(PersistedAutomationOutput(res.imageUriString, res.displayName, res.sizeBytes, "image/jpeg")) + recentOutputs.value
        logTask("توليد Sprite Sheet + WebVTT", res.displayName, res.sizeBytes)
        statusMessage.value = "تم تصدير Sprite Sheet + WebVTT بنجاح"
      }
      isBusy.value = false; progressPercent.value = 0; progressMessage.value = ""
    }
  }

  fun exportPdfSummaryNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير تقرير PDF") { folder ->
      PublishKitAndReportEngine.exportSummaryPdf(ctx, h, uiState.value.complianceReport, ocrResult.value, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun exportHtml5AlbumNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير ألبوم HTML5 الذاتي") { folder ->
      PublishKitAndReportEngine.exportSelfContainedHtml5Album(ctx, h, uiState.value.complianceReport, ocrResult.value, 9, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun updateGifConfig(transform: (AdvancedGifConfig) -> AdvancedGifConfig) { gifConfig.value = transform(gifConfig.value) }
  fun updateStickerConfig(transform: (AnimatedWebpStickerConfig) -> AnimatedWebpStickerConfig) { stickerConfig.value = transform(stickerConfig.value) }

  fun exportAdvancedGifNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير GIF متقدم") { folder ->
      GifAndWebpStickerEngine.exportAdvancedGif(ctx, h.uriString, gifConfig.value, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun exportWebpStickerNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير ملصق 512×512 WebP") { folder ->
      GifAndWebpStickerEngine.exportAnimatedWebpSticker(ctx, h.uriString, stickerConfig.value, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun updateThumbConfig(transform: (ThumbnailStudioConfig) -> ThumbnailStudioConfig) {
    thumbConfig.value = transform(thumbConfig.value)
    refreshThumbnailPreview()
  }

  fun pickBestSmilingFrameForThumbnail() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    viewModelScope.launch {
      isBusy.value = true
      progressMessage.value = "بحث ML Kit عن أفضل لقطة مبتسمة للغلاف..."
      val clip = TimelineClip(id = "doc_smile", sourceUri = h.uriString, displayName = h.displayName, sourceDurationMs = h.durationMs, trimStartMs = 0L, trimEndMs = h.durationMs)
      val list = MlKitVisionEngine.findBestSmilingFrames(ctx, clip, sampleCount = 12)
      thumbSmileCandidates.value = list
      val best = list.firstOrNull()
      if (best != null) {
        val bmp = AutomationOutputStorage.decodeSampledBitmap(ctx, best.previewUriString.toUri(), 1280)
        if (bmp != null) {
          thumbBaseBitmap = bmp
          val pal = ClipAndPaletteEngine.extractDominantPalette(bmp)
          thumbConfig.value = thumbConfig.value.copy(primaryColorArgb = pal.vibrant, accentColorArgb = pal.secondaryGlow)
          refreshThumbnailPreview()
        }
        statusMessage.value = "تم اختيار أفضل لقطة مبتسمة (${(best.smileScore * 100).roundToInt()}%) واستخراج ألوان Palette"
      } else {
        statusMessage.value = "لم يتم رصد ابتسامة واضحة — تم الإبقاء على اللقطة الحالية"
      }
      isBusy.value = false; progressMessage.value = ""
    }
  }

  private fun refreshThumbnailPreview() {
    val base = thumbBaseBitmap ?: previewFrameBitmap.value ?: return
    viewModelScope.launch {
      val rendered = ThumbnailAndMockupStudioEngine.renderThumbnail16x9(ctx, base, thumbConfig.value.copy(export1080p = false))
      thumbPreviewBitmap.value = rendered
    }
  }

  fun exportThumbnail16x9Now() {
    val base = thumbBaseBitmap ?: previewFrameBitmap.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير صورة مصغرة 16:9") { folder ->
      val bmp = ThumbnailAndMockupStudioEngine.renderThumbnail16x9(ctx, base, thumbConfig.value)
      val res = ThumbnailAndMockupStudioEngine.saveThumbnailImage(ctx, bmp, thumbConfig.value.headline, folder)
      bmp.recycle()
      res
    }
  }

  fun updateSplitScreenConfig(transform: (SplitScreenVideoConfig) -> SplitScreenVideoConfig) { splitScreenConfig.value = transform(splitScreenConfig.value) }
  fun exportSplitScreenNow() {
    val a = healthReport.value?.uriString ?: return
    val b = compareUriString.value.takeIf { it.isNotBlank() } ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير فيديو الشاشة المقسمة") { folder ->
      ThumbnailAndMockupStudioEngine.exportSplitScreenVideo(ctx, a, b, splitScreenConfig.value, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun updateDeviceMockupConfig(transform: (DeviceMockupConfig) -> DeviceMockupConfig) { deviceMockupConfig.value = transform(deviceMockupConfig.value) }
  fun exportDeviceMockupNow() {
    val h = healthReport.value ?: return
    if (isBusy.value) return
    runSingleOutputTask("تصدير إطار الهاتف الأنيق") { folder ->
      ThumbnailAndMockupStudioEngine.exportDeviceMockupVideo(ctx, h.uriString, deviceMockupConfig.value, folder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun applyVideoAsLiveWallpaper(muted: Boolean, scaleCrop: Boolean) {
    val h = healthReport.value ?: return
    viewModelScope.launch {
      settingsRepository.setLiveWallpaperConfig(h.uriString, muted, scaleCrop)
      VidehatakLiveWallpaperService.launchSystemWallpaperPicker(ctx)
      statusMessage.value = "تم تعيين ${h.displayName} كخلفية حية — اضغط تعيين في نافذة النظام"
    }
  }

  private fun runSingleOutputTask(title: String, block: suspend (String?) -> PersistedAutomationOutput?) {
    viewModelScope.launch {
      isBusy.value = true; progressPercent.value = 5; progressMessage.value = "جاري $title..."
      val settings = settingsRepository.settingsFlow.first()
      val out = runCatching { block(settings.saveFolderUri) }.getOrNull()
      if (out != null) {
        recentOutputs.value = listOf(out) + recentOutputs.value
        logTask(title, out.displayName, out.sizeBytes)
        statusMessage.value = "اكتمل $title: ${out.displayName}"
      } else {
        statusMessage.value = "تعذر إكمال $title"
      }
      isBusy.value = false; progressPercent.value = 0; progressMessage.value = ""
    }
  }

  private suspend fun logTask(title: String, details: String, bytes: Long) {
    withContext(Dispatchers.IO) {
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "VIDEO_DOCTOR",
          title = title,
          details = details,
          bytesProcessed = bytes,
          status = "SUCCESS",
        )
      )
    }
  }

  fun clearStatusMessage() { statusMessage.value = null }

  override fun onCleared() {
    syncLoopJob?.cancel()
    syncVideoPlayer?.release()
    syncAudioPlayer?.release()
    super.onCleared()
  }

  private data class CorePart(val media: List<MediaAsset>, val health: MediaHealthReport?, val plat: PlatformTarget, val comp: PlatformComplianceReport?, val safeZone: Boolean, val frame: Bitmap?)
  private data class SyncPublishSub(val offset: Long, val playing: Boolean, val title: String, val srt: String, val kit: PublishKitResult?)
  private data class DiffSyncPart(val cUri: String, val cName: String, val diff: VisualDiffResult?, val style: SplitComparisonStyle, val sub: SyncPublishSub)
  private data class SheetGifSub(val cols: Int, val rows: Int, val sprite: SpriteSheetResult?, val gif: AdvancedGifConfig, val sticker: AnimatedWebpStickerConfig)
  private data class OcrSheetPart(val ts: Long, val ocr: FrameOcrResult?, val iv: Float, val bundle: FrameExportBundleResult?, val sub: SheetGifSub)
  private data class StatusPart(val busy: Boolean, val pct: Int, val msg: String, val statusMsg: String?, val outputs: List<PersistedAutomationOutput>)
  private data class StudioPart(val tc: ThumbnailStudioConfig, val tb: Bitmap?, val smiles: List<SmilingFrameCandidate>, val splitCfg: SplitScreenVideoConfig, val mockCfg: DeviceMockupConfig, val settings: com.example.domain.model.AppSettings, val status: StatusPart)

  class Factory(
    private val application: Application,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      VideoDoctorViewModel(application, mediaDao, mediaRepository, settingsRepository) as T
  }
}

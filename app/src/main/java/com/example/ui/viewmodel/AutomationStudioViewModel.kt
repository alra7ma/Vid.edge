package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.editor.AspectRatioPreset
import com.example.editor.VideoChapter
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.automation.AutomationMathAndAnalysisEngine
import com.example.editor.automation.BatchAutomationWorker
import com.example.editor.automation.BatchJobKind
import com.example.editor.automation.BeatSyncAnalysis
import com.example.editor.automation.CaptureStudioMode
import com.example.editor.automation.CollageConfig
import com.example.editor.automation.CompressionConfig
import com.example.editor.automation.CompressionPlan
import com.example.editor.automation.ContentCreationRenderEngine
import com.example.editor.automation.HighlightAndFolderReelEngine
import com.example.editor.automation.HighlightCandidateClip
import com.example.editor.automation.HighlightReelConfig
import com.example.editor.automation.LosslessContainerFormat
import com.example.editor.automation.MediaProbeInfo
import com.example.editor.automation.MoovPlacementStatus
import com.example.editor.automation.OverlayGeneratorConfig
import com.example.editor.automation.PersistedAutomationOutput
import com.example.editor.automation.PromoConfig
import com.example.editor.automation.SlideshowConfig
import com.example.editor.automation.SlideshowSlideItem
import com.example.editor.automation.SmartCompressionAndPackagingEngine
import com.example.editor.automation.StopMotionFrame
import com.example.editor.automation.TextSlideItem
import com.example.editor.automation.TextToVideoConfig
import com.example.editor.automation.TimeLapseConfig
import com.example.editor.automation.VideoSplitMode
import com.example.editor.automation.VideoSplitSegment
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class AutomationStudioUiState(
  val libraryMedia: List<MediaAsset> = emptyList(),
  val isBusy: Boolean = false,
  val progressPercent: Int = 0,
  val progressMessage: String = "",
  val statusMessage: String? = null,
  val recentOutputs: List<PersistedAutomationOutput> = emptyList(),
  val slideshowSlides: List<SlideshowSlideItem> = emptyList(),
  val slideshowConfig: SlideshowConfig = SlideshowConfig(),
  val beatAnalysis: BeatSyncAnalysis? = null,
  val collageImageUris: List<String> = emptyList(),
  val collageConfig: CollageConfig = CollageConfig(),
  val scannedFolderName: String = "",
  val highlightCandidates: List<HighlightCandidateClip> = emptyList(),
  val highlightConfig: HighlightReelConfig = HighlightReelConfig(),
  val captureFrames: List<StopMotionFrame> = emptyList(),
  val timeLapseConfig: TimeLapseConfig = TimeLapseConfig(),
  val isTimeLapseTimerRunning: Boolean = false,
  val textToVideoConfig: TextToVideoConfig = TextToVideoConfig(scriptText = "تطبيق فيديوهاتك يحوّل أفكارك إلى فيديوهات احترافية. اكتب مقالك هنا وسيتم تقسيمه تلقائياً مع تعليق صوتي متزامن ومؤثرات بصرية."),
  val previewTextSlides: List<TextSlideItem> = emptyList(),
  val promoConfig: PromoConfig = PromoConfig(),
  val generatorConfig: OverlayGeneratorConfig = OverlayGeneratorConfig(),
  val targetVideoProbe: MediaProbeInfo? = null,
  val compressionConfig: CompressionConfig = CompressionConfig(),
  val compressionPlan: CompressionPlan? = null,
  val batchTargetUris: List<String> = emptyList(),
  val multiAspectSelection: Set<AspectRatioPreset> = setOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1),
  val introUri: String? = null,
  val outroUri: String? = null,
  val splitMode: VideoSplitMode = VideoSplitMode.STATUS_30S,
  val splitParamValue: Int = 30,
  val splitPreviewSegments: List<VideoSplitSegment> = emptyList(),
  val replacementAudioUri: String? = null,
  val moovStatus: MoovPlacementStatus? = null,
  val activeBatchWorkCount: Int = 0,
  val lastBatchWorkStatus: String = "",
)

class AutomationStudioViewModel(
  application: Application,
  internal val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  internal val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  internal val ctx = application.applicationContext
  private val ttsBridge = AndroidTtsSynthesisBridge(application)

  internal val isBusy = MutableStateFlow(false)
  internal val progressPercent = MutableStateFlow(0)
  internal val progressMessage = MutableStateFlow("")
  internal val statusMessage = MutableStateFlow<String?>(null)
  internal val recentOutputs = MutableStateFlow<List<PersistedAutomationOutput>>(emptyList())

  internal val slideshowSlides = MutableStateFlow<List<SlideshowSlideItem>>(emptyList())
  internal val slideshowConfig = MutableStateFlow(SlideshowConfig())
  internal val beatAnalysis = MutableStateFlow<BeatSyncAnalysis?>(null)
  private val collageImageUris = MutableStateFlow<List<String>>(emptyList())
  private val collageConfig = MutableStateFlow(CollageConfig())

  internal val scannedFolderName = MutableStateFlow("")
  internal val highlightCandidates = MutableStateFlow<List<HighlightCandidateClip>>(emptyList())
  internal val highlightConfig = MutableStateFlow(HighlightReelConfig())

  internal val captureFrames = MutableStateFlow<List<StopMotionFrame>>(emptyList())
  internal val timeLapseConfig = MutableStateFlow(TimeLapseConfig())
  internal val isTimeLapseTimerRunning = MutableStateFlow(false)

  private val textToVideoConfig = MutableStateFlow(TextToVideoConfig(scriptText = "تطبيق فيديوهاتك يحوّل مقالاتك ونصوصك إلى فيديوهات ريلز احترافية. أضف نصك هنا ليتم تقسيمه تلقائياً ومزامنته مع التعليق الصوتي."))
  private val promoConfig = MutableStateFlow(PromoConfig())
  private val generatorConfig = MutableStateFlow(OverlayGeneratorConfig())

  internal val targetVideoProbe = MutableStateFlow<MediaProbeInfo?>(null)
  internal val compressionConfig = MutableStateFlow(CompressionConfig())
  internal val batchTargetUris = MutableStateFlow<List<String>>(emptyList())
  internal val multiAspectSelection = MutableStateFlow(setOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1))
  internal val introUri = MutableStateFlow<String?>(null)
  internal val outroUri = MutableStateFlow<String?>(null)
  internal val splitMode = MutableStateFlow(VideoSplitMode.STATUS_30S)
  internal val splitParamValue = MutableStateFlow(30)
  private val replacementAudioUri = MutableStateFlow<String?>(null)
  internal val moovStatus = MutableStateFlow<MoovPlacementStatus?>(null)

  internal var timeLapseJob: Job? = null

  private val workInfosFlow = WorkManager.getInstance(application).getWorkInfosByTagFlow(BatchAutomationWorker.TAG_BATCH_WORK)
  private val creationStateFlow = combine(slideshowSlides, slideshowConfig, beatAnalysis, collageImageUris, collageConfig) { s1, s2, s3, s4, s5 -> CreationSlice(s1, s2, s3, s4, s5) }
  private val highlightAndCaptureFlow =
    combine(scannedFolderName, highlightCandidates, highlightConfig, combine(captureFrames, timeLapseConfig, isTimeLapseTimerRunning) { f, c, r -> Triple(f, c, r) }) { fn, hc, hcfg, cap ->
      HighlightCaptureSlice(fn, hc, hcfg, cap.first, cap.second, cap.third)
    }
  private val generatorSliceFlow = combine(textToVideoConfig, promoConfig, generatorConfig) { t, p, g -> Triple(t, p, g) }
  private val compressAndPackSliceFlow =
    combine(
      targetVideoProbe,
      compressionConfig,
      batchTargetUris,
      multiAspectSelection,
      combine(introUri, outroUri, splitMode, splitParamValue, combine(replacementAudioUri, moovStatus) { r, m -> r to m }) { i, o, sm, sp, rm -> PackSubSlice(i, o, sm, sp, rm.first, rm.second) },
    ) { probe, cCfg, batch, aspects, sub -> CompressPackSlice(probe, cCfg, batch, aspects, sub) }

  val uiState: StateFlow<AutomationStudioUiState> =
    combine(
      mediaRepository.allMediaFlow,
      combine(isBusy, progressPercent, progressMessage, statusMessage, recentOutputs) { b, p, pm, sm, out -> StatusSlice(b, p, pm, sm, out) },
      creationStateFlow,
      highlightAndCaptureFlow,
      combine(generatorSliceFlow, compressAndPackSliceFlow, workInfosFlow) { g, c, w -> Triple(g, c, w) },
    ) { media, st, cr, hc, tail ->
      val (genTriple, cp, works) = tail
      val (t2v, promo, gen) = genTriple
      val probe = cp.probe
      val cPlan = probe?.let { AutomationMathAndAnalysisEngine.calculateCompressionPlan(it.durationMs, it.width, it.height, it.sizeBytes, cp.compressionConfig) }
      val splitSegments = probe?.let { AutomationMathAndAnalysisEngine.planSplitSegments(it.durationMs, it.sizeBytes, cp.packSub.splitMode, cp.packSub.splitParamValue) } ?: emptyList()
      val activeWorks = works.count { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
      val latestWorkMsg =
        works.firstOrNull()?.let { wi ->
          val txt = wi.progress.getString(BatchAutomationWorker.KEY_STATUS_TEXT) ?: wi.outputData.getString(BatchAutomationWorker.KEY_STATUS_TEXT)
          when (wi.state) {
            WorkInfo.State.RUNNING -> txt ?: "جارٍ التنفيذ في الخلفية..."
            WorkInfo.State.ENQUEUED -> "في طابور WorkManager..."
            WorkInfo.State.SUCCEEDED -> txt ?: "اكتملت الدفعة بنجاح"
            WorkInfo.State.FAILED -> "فشلت مهمة الدفعة"
            WorkInfo.State.CANCELLED -> "تم إلغاء المهمة"
            else -> ""
          }
        } ?: ""

      AutomationStudioUiState(
        libraryMedia = media, isBusy = st.isBusy, progressPercent = st.progressPercent, progressMessage = st.progressMessage, statusMessage = st.statusMessage, recentOutputs = st.recentOutputs,
        slideshowSlides = cr.slides, slideshowConfig = cr.config, beatAnalysis = cr.beatAnalysis, collageImageUris = cr.collageUris, collageConfig = cr.collageConfig,
        scannedFolderName = hc.folderName, highlightCandidates = hc.candidates, highlightConfig = hc.config, captureFrames = hc.frames, timeLapseConfig = hc.tlConfig, isTimeLapseTimerRunning = hc.tlRunning,
        textToVideoConfig = t2v, previewTextSlides = AutomationMathAndAnalysisEngine.segmentArticleIntoSlides(t2v.scriptText, t2v.ttsSpeechRate), promoConfig = promo, generatorConfig = gen,
        targetVideoProbe = probe, compressionConfig = cp.compressionConfig, compressionPlan = cPlan, batchTargetUris = cp.batchUris, multiAspectSelection = cp.aspectSelection,
        introUri = cp.packSub.introUri, outroUri = cp.packSub.outroUri, splitMode = cp.packSub.splitMode, splitParamValue = cp.packSub.splitParamValue, splitPreviewSegments = splitSegments,
        replacementAudioUri = cp.packSub.replacementAudioUri, moovStatus = cp.packSub.moovStatus, activeBatchWorkCount = activeWorks, lastBatchWorkStatus = latestWorkMsg,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationStudioUiState())

  fun clearMessage() { statusMessage.value = null }

  fun addSlideshowImages(uris: List<Uri>) {
    val cur = slideshowSlides.value.toMutableList()
    val defDur = slideshowConfig.value.template.defaultSlideMs
    uris.forEach { uri -> cur += SlideshowSlideItem(id = UUID.randomUUID().toString(), imageUriString = uri.toString(), durationMs = defDur) }
    slideshowSlides.value = cur
  }
  fun moveSlideshowItem(index: Int, delta: Int) {
    val list = slideshowSlides.value.toMutableList()
    val target = index + delta
    if (index !in list.indices || target !in list.indices) return
    val item = list.removeAt(index); list.add(target, item); slideshowSlides.value = list
  }
  fun removeSlideshowItem(id: String) { slideshowSlides.value = slideshowSlides.value.filterNot { it.id == id } }
  fun updateSlideCaptionAndDuration(id: String, caption: String, durationMs: Long) {
    slideshowSlides.value = slideshowSlides.value.map { if (it.id == id) it.copy(caption = caption, durationMs = durationMs.coerceIn(800L, 12000L)) else it }
  }
  fun updateSlideshowConfig(transform: (SlideshowConfig) -> SlideshowConfig) { slideshowConfig.value = transform(slideshowConfig.value) }
  fun setSlideshowAudioAndAnalyzeBeats(uri: Uri) = performSetSlideshowAudioAndAnalyzeBeats(uri)
  fun exportSlideshowVideo() {
    val slides = slideshowSlides.value
    if (slides.isEmpty() || isBusy.value) return
    runAutomationTrackedJob("تصيير عرض الصور") { saveFolder -> ContentCreationRenderEngine.renderSlideshowToMp4(ctx, slides, slideshowConfig.value, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }
  fun setCollageImages(uris: List<Uri>) { collageImageUris.value = (collageImageUris.value + uris.map { it.toString() }).distinct().take(6) }
  fun clearCollageImages() { collageImageUris.value = emptyList() }
  fun updateCollageConfig(transform: (CollageConfig) -> CollageConfig) { collageConfig.value = transform(collageConfig.value) }
  fun exportCollageVideo() {
    val imgs = collageImageUris.value
    if (imgs.isEmpty() || isBusy.value) return
    runAutomationTrackedJob("تصدير شبكة الصور المتحركة") { saveFolder -> ContentCreationRenderEngine.renderCollageGridToMp4(ctx, imgs, collageConfig.value, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }

  fun loadFolderForHighlightReel(treeUri: Uri, folderName: String) = performLoadFolderForHighlightReel(treeUri, folderName)
  fun analyzeLibraryAsHighlightFolder() = performAnalyzeLibraryAsHighlightFolder()
  fun updateHighlightConfig(transform: (HighlightReelConfig) -> HighlightReelConfig) { highlightConfig.value = transform(highlightConfig.value) }
  fun exportHighlightReel() {
    val candidates = highlightCandidates.value
    if (candidates.isEmpty() || isBusy.value) return
    runAutomationTrackedJob("إنتاج الملخص التلقائي") { saveFolder -> HighlightAndFolderReelEngine.exportAutoHighlightReel(ctx, candidates, highlightConfig.value, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }

  fun updateTimeLapseConfig(transform: (TimeLapseConfig) -> TimeLapseConfig) { timeLapseConfig.value = transform(timeLapseConfig.value) }
  fun addCapturedFrameUri(uriString: String) { captureFrames.value = captureFrames.value + StopMotionFrame(id = UUID.randomUUID().toString(), uriString = uriString, capturedAtMs = System.currentTimeMillis()) }
  fun addImportedFrames(uris: List<Uri>) { captureFrames.value = captureFrames.value + uris.map { StopMotionFrame(id = UUID.randomUUID().toString(), uriString = it.toString(), capturedAtMs = System.currentTimeMillis()) } }
  fun undoLastCapturedFrame() { val cur = captureFrames.value; if (cur.isNotEmpty()) captureFrames.value = cur.dropLast(1) }
  fun clearCapturedFrames() { stopTimeLapseTimer(); captureFrames.value = emptyList() }
  fun startTimeLapseTimer(onRequestShutterCapture: () -> Unit) = performStartTimeLapseTimer(onRequestShutterCapture)
  fun stopTimeLapseTimer() { isTimeLapseTimerRunning.value = false; timeLapseJob?.cancel(); timeLapseJob = null }
  fun compileCapturedFramesVideo() {
    val frames = captureFrames.value
    if (frames.isEmpty() || isBusy.value) return
    val cfg = timeLapseConfig.value
    val title = if (cfg.mode == CaptureStudioMode.TIME_LAPSE) "تايم_لابس" else "ستوب_موشن"
    runAutomationTrackedJob("تجميع إطارات ${cfg.mode.labelAr}") { saveFolder ->
      ContentCreationRenderEngine.compileFramesToMp4(ctx, frames.map { it.uriString }, cfg, title, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m }
    }
  }

  fun updateTextToVideoConfig(transform: (TextToVideoConfig) -> TextToVideoConfig) { textToVideoConfig.value = transform(textToVideoConfig.value) }
  fun exportTextToVideoReels() {
    if (textToVideoConfig.value.scriptText.isBlank() || isBusy.value) return
    runAutomationTrackedJob("تحويل المقال إلى فيديو ريلز") { saveFolder -> ContentCreationRenderEngine.renderTextToVideoReels(ctx, textToVideoConfig.value, ttsBridge, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }
  fun updatePromoConfig(transform: (PromoConfig) -> PromoConfig) { promoConfig.value = transform(promoConfig.value) }
  fun exportFastPromoVideo() {
    if (isBusy.value) return
    runAutomationTrackedJob("صناعة الملخص التشويقي") { saveFolder -> ContentCreationRenderEngine.renderFastPromoMp4(ctx, promoConfig.value, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }
  fun updateGeneratorConfig(transform: (OverlayGeneratorConfig) -> OverlayGeneratorConfig) { generatorConfig.value = transform(generatorConfig.value) }
  fun exportProgressOrCountdownVideo() {
    if (isBusy.value) return
    runAutomationTrackedJob("توليد شريط التقدم / العداد") { saveFolder -> ContentCreationRenderEngine.renderProgressOrCountdownMp4(ctx, generatorConfig.value, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }

  fun selectTargetVideoUri(uriString: String) = performSelectTargetVideoUri(uriString)
  fun addBatchTargetVideos(uris: List<Uri>) {
    batchTargetUris.value = (batchTargetUris.value + uris.map { it.toString() }).distinct()
    if (targetVideoProbe.value == null && uris.isNotEmpty()) selectTargetVideoUri(uris.first().toString())
  }
  fun clearBatchTargets() { batchTargetUris.value = emptyList() }
  fun updateCompressionConfig(transform: (CompressionConfig) -> CompressionConfig) { compressionConfig.value = transform(compressionConfig.value) }
  fun applyOneTapCompressionSize(sizeMb: Double) { compressionConfig.value = compressionConfig.value.copy(targetFileSizeMb = sizeMb) }
  fun runSmartCompressSingle() {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runAutomationTrackedJob("ضغط الفيديو الذكي (${compressionConfig.value.codec.name})") { saveFolder -> SmartCompressionAndPackagingEngine.compressVideo(ctx, target.uriString, compressionConfig.value, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }
  fun toggleMultiAspectRatio(ratio: AspectRatioPreset) {
    val cur = multiAspectSelection.value.toMutableSet()
    if (!cur.add(ratio) && cur.size > 1) cur.remove(ratio)
    multiAspectSelection.value = cur
  }
  fun runMultiAspectExportNow() {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runAutomationMultiOutputJob("تصدير متعدد المقاسات (${multiAspectSelection.value.size} مقاسات)") { saveFolder ->
      SmartCompressionAndPackagingEngine.exportMultiAspectBatch(
        context = ctx,
        sourceUriString = target.uriString,
        titleBase = target.displayName.substringBeforeLast('.'),
        ratios = multiAspectSelection.value.toList(),
        saveFolderUriString = saveFolder,
      ) { p, m -> progressPercent.value = p; progressMessage.value = m }
    }
  }
  fun setIntroUri(uri: Uri?) { introUri.value = uri?.toString() }
  fun setOutroUri(uri: Uri?) { outroUri.value = uri?.toString() }
  fun setSplitModeAndParam(mode: VideoSplitMode, param: Int) { splitMode.value = mode; splitParamValue.value = param.coerceAtLeast(1) }
  fun runSplitVideoNow(chapters: List<VideoChapter> = emptyList()) {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runAutomationMultiOutputJob("تقسيم الفيديو (${splitMode.value.labelAr})") { saveFolder ->
      SmartCompressionAndPackagingEngine.splitVideo(ctx, target.uriString, splitMode.value, splitParamValue.value, chapters, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m }
    }
  }
  fun setReplacementAudioUri(uri: Uri?) { replacementAudioUri.value = uri?.toString() }
  fun runLosslessRemux(format: LosslessContainerFormat) {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runAutomationTrackedJob("تغيير الحاوية إلى ${format.extension.uppercase()} بدون ترميز") { saveFolder -> SmartCompressionAndPackagingEngine.losslessRemuxContainer(ctx, target.uriString, format, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }
  fun runLosslessAudioReplace() {
    val target = targetVideoProbe.value ?: return
    val audio = replacementAudioUri.value ?: return
    if (isBusy.value) return
    runAutomationTrackedJob("استبدال الصوت بدون إعادة ترميز الفيديو") { saveFolder -> SmartCompressionAndPackagingEngine.losslessReplaceAudio(ctx, target.uriString, audio, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }
  fun runLosslessFixRotation(degrees: Int) {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runAutomationTrackedJob("إصلاح التدوير (${degrees}°) بدون ترميز") { saveFolder -> SmartCompressionAndPackagingEngine.losslessFixRotation(ctx, target.uriString, degrees, saveFolder) { p, m -> progressPercent.value = p; progressMessage.value = m } }
  }
  fun runLosslessFastStart() = performRunLosslessFastStart()
  fun enqueueBatchWorker(kind: BatchJobKind) = performEnqueueBatchWorker(kind)

  override fun onCleared() { stopTimeLapseTimer(); ttsBridge.release(); super.onCleared() }

  private data class CreationSlice(val slides: List<SlideshowSlideItem>, val config: SlideshowConfig, val beatAnalysis: BeatSyncAnalysis?, val collageUris: List<String>, val collageConfig: CollageConfig)
  private data class HighlightCaptureSlice(val folderName: String, val candidates: List<HighlightCandidateClip>, val config: HighlightReelConfig, val frames: List<StopMotionFrame>, val tlConfig: TimeLapseConfig, val tlRunning: Boolean)
  private data class PackSubSlice(val introUri: String?, val outroUri: String?, val splitMode: VideoSplitMode, val splitParamValue: Int, val replacementAudioUri: String?, val moovStatus: MoovPlacementStatus?)
  private data class CompressPackSlice(val probe: MediaProbeInfo?, val compressionConfig: CompressionConfig, val batchUris: List<String>, val aspectSelection: Set<AspectRatioPreset>, val packSub: PackSubSlice)
  private data class StatusSlice(val isBusy: Boolean, val progressPercent: Int, val progressMessage: String, val statusMessage: String?, val recentOutputs: List<PersistedAutomationOutput>)

  class Factory(
    private val application: Application,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = AutomationStudioViewModel(application, mediaDao, mediaRepository, settingsRepository) as T
  }
}

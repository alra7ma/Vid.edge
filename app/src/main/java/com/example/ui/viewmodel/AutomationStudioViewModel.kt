package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.MediaAsset
import com.example.editor.AspectRatioPreset
import com.example.editor.VideoChapter
import com.example.editor.audio.AndroidAudioCodecBridge
import com.example.editor.audio.AndroidTtsSynthesisBridge
import com.example.editor.automation.AutomationMathAndAnalysisEngine
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.BatchAutomationWorker
import com.example.editor.automation.BatchJobKind
import com.example.editor.automation.BatchJobPayload
import com.example.editor.automation.BeatSyncAnalysis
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
import com.example.editor.automation.Mp4FastStartRelocator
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AutomationStudioUiState(
  val libraryMedia: List<MediaAsset> = emptyList(),
  val isBusy: Boolean = false,
  val progressPercent: Int = 0,
  val progressMessage: String = "",
  val statusMessage: String? = null,
  val recentOutputs: List<PersistedAutomationOutput> = emptyList(),
  // Slideshow & Collage
  val slideshowSlides: List<SlideshowSlideItem> = emptyList(),
  val slideshowConfig: SlideshowConfig = SlideshowConfig(),
  val beatAnalysis: BeatSyncAnalysis? = null,
  val collageImageUris: List<String> = emptyList(),
  val collageConfig: CollageConfig = CollageConfig(),
  // Folder Highlight Reel
  val scannedFolderName: String = "",
  val scannedFolderVideos: List<Pair<String, String>> = emptyList(),
  val highlightCandidates: List<HighlightCandidateClip> = emptyList(),
  val highlightConfig: HighlightReelConfig = HighlightReelConfig(),
  // Time-Lapse & Stop-Motion
  val captureFrames: List<StopMotionFrame> = emptyList(),
  val timeLapseConfig: TimeLapseConfig = TimeLapseConfig(),
  val isTimeLapseTimerRunning: Boolean = false,
  // Text-to-Video, Promo & Generators
  val textToVideoConfig: TextToVideoConfig =
    TextToVideoConfig(
      scriptText = "تطبيق فيديوهاتك يحوّل أفكارك إلى فيديوهات احترافية. اكتب مقالك هنا وسيتم تقسيمه تلقائياً مع تعليق صوتي متزامن ومؤثرات بصرية.",
    ),
  val previewTextSlides: List<TextSlideItem> = emptyList(),
  val promoConfig: PromoConfig = PromoConfig(),
  val generatorConfig: OverlayGeneratorConfig = OverlayGeneratorConfig(),
  // Smart Compression
  val targetVideoProbe: MediaProbeInfo? = null,
  val compressionConfig: CompressionConfig = CompressionConfig(),
  val compressionPlan: CompressionPlan? = null,
  val batchTargetUris: List<String> = emptyList(),
  // Multi-Aspect, Intro/Outro, Splitter, Lossless
  val multiAspectSelection: Set<AspectRatioPreset> =
    setOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1),
  val introUri: String? = null,
  val outroUri: String? = null,
  val splitMode: VideoSplitMode = VideoSplitMode.STATUS_30S,
  val splitParamValue: Int = 30,
  val splitPreviewSegments: List<VideoSplitSegment> = emptyList(),
  val replacementAudioUri: String? = null,
  val moovStatus: MoovPlacementStatus? = null,
  // WorkManager Batch status
  val activeBatchWorkCount: Int = 0,
  val lastBatchWorkStatus: String = "",
)

class AutomationStudioViewModel(
  application: Application,
  private val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val ctx = application.applicationContext
  private val ttsBridge = AndroidTtsSynthesisBridge(application)

  private val isBusy = MutableStateFlow(false)
  private val progressPercent = MutableStateFlow(0)
  private val progressMessage = MutableStateFlow("")
  private val statusMessage = MutableStateFlow<String?>(null)
  private val recentOutputs = MutableStateFlow<List<PersistedAutomationOutput>>(emptyList())

  private val slideshowSlides = MutableStateFlow<List<SlideshowSlideItem>>(emptyList())
  private val slideshowConfig = MutableStateFlow(SlideshowConfig())
  private val beatAnalysis = MutableStateFlow<BeatSyncAnalysis?>(null)
  private val collageImageUris = MutableStateFlow<List<String>>(emptyList())
  private val collageConfig = MutableStateFlow(CollageConfig())

  private val scannedFolderName = MutableStateFlow("")
  private val scannedFolderVideos = MutableStateFlow<List<Pair<String, String>>>(emptyList())
  private val highlightCandidates = MutableStateFlow<List<HighlightCandidateClip>>(emptyList())
  private val highlightConfig = MutableStateFlow(HighlightReelConfig())

  private val captureFrames = MutableStateFlow<List<StopMotionFrame>>(emptyList())
  private val timeLapseConfig = MutableStateFlow(TimeLapseConfig())
  private val isTimeLapseTimerRunning = MutableStateFlow(false)

  private val textToVideoConfig =
    MutableStateFlow(
      TextToVideoConfig(
        scriptText = "تطبيق فيديوهاتك يحوّل مقالاتك ونصوصك إلى فيديوهات ريلز احترافية. أضف نصك هنا ليتم تقسيمه تلقائياً ومزامنته مع التعليق الصوتي.",
      )
    )
  private val promoConfig = MutableStateFlow(PromoConfig())
  private val generatorConfig = MutableStateFlow(OverlayGeneratorConfig())

  private val targetVideoProbe = MutableStateFlow<MediaProbeInfo?>(null)
  private val compressionConfig = MutableStateFlow(CompressionConfig())
  private val batchTargetUris = MutableStateFlow<List<String>>(emptyList())
  private val multiAspectSelection =
    MutableStateFlow(setOf(AspectRatioPreset.RATIO_16_9, AspectRatioPreset.RATIO_9_16, AspectRatioPreset.RATIO_1_1))
  private val introUri = MutableStateFlow<String?>(null)
  private val outroUri = MutableStateFlow<String?>(null)
  private val splitMode = MutableStateFlow(VideoSplitMode.STATUS_30S)
  private val splitParamValue = MutableStateFlow(30)
  private val replacementAudioUri = MutableStateFlow<String?>(null)
  private val moovStatus = MutableStateFlow<MoovPlacementStatus?>(null)

  private var timeLapseJob: Job? = null

  private val workInfosFlow =
    WorkManager.getInstance(application).getWorkInfosByTagFlow(BatchAutomationWorker.TAG_BATCH_WORK)

  private val creationStateFlow =
    combine(
      slideshowSlides,
      slideshowConfig,
      beatAnalysis,
      collageImageUris,
      collageConfig,
    ) { s1, s2, s3, s4, s5 -> CreationSlice(s1, s2, s3, s4, s5) }

  private val highlightAndCaptureFlow =
    combine(
      scannedFolderName,
      scannedFolderVideos,
      highlightCandidates,
      highlightConfig,
      combine(captureFrames, timeLapseConfig, isTimeLapseTimerRunning) { f, c, r -> Triple(f, c, r) },
    ) { fn, fv, hc, hcfg, cap -> HighlightCaptureSlice(fn, fv, hc, hcfg, cap.first, cap.second, cap.third) }

  private val generatorSliceFlow =
    combine(textToVideoConfig, promoConfig, generatorConfig) { t, p, g -> Triple(t, p, g) }

  private val compressAndPackSliceFlow =
    combine(
      targetVideoProbe,
      compressionConfig,
      batchTargetUris,
      multiAspectSelection,
      combine(introUri, outroUri, splitMode, splitParamValue, combine(replacementAudioUri, moovStatus) { r, m -> r to m }) { i, o, sm, sp, rm ->
        PackSubSlice(i, o, sm, sp, rm.first, rm.second)
      },
    ) { probe, cCfg, batch, aspects, sub ->
      CompressPackSlice(probe, cCfg, batch, aspects, sub)
    }

  val uiState: StateFlow<AutomationStudioUiState> =
    combine(
      mediaRepository.allMediaFlow,
      combine(isBusy, progressPercent, progressMessage, statusMessage, recentOutputs) { b, p, pm, sm, out ->
        StatusSlice(b, p, pm, sm, out)
      },
      creationStateFlow,
      highlightAndCaptureFlow,
      combine(generatorSliceFlow, compressAndPackSliceFlow, workInfosFlow) { g, c, w -> Triple(g, c, w) },
    ) { media, st, cr, hc, tail ->
      val (genTriple, cp, works) = tail
      val (t2v, promo, gen) = genTriple

      val probe = cp.probe
      val cPlan =
        probe?.let {
          AutomationMathAndAnalysisEngine.calculateCompressionPlan(
            durationMs = it.durationMs,
            sourceWidth = it.width,
            sourceHeight = it.height,
            sourceSizeBytes = it.sizeBytes,
            config = cp.compressionConfig,
          )
        }
      val splitSegments =
        probe?.let {
          AutomationMathAndAnalysisEngine.planSplitSegments(
            totalDurationMs = it.durationMs,
            totalFileBytes = it.sizeBytes,
            mode = cp.packSub.splitMode,
            paramValue = cp.packSub.splitParamValue,
          )
        } ?: emptyList()

      val activeWorks = works.count { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
      val latestWorkMsg =
        works.firstOrNull()?.let { wi ->
          val txt = wi.progress.getString(BatchAutomationWorker.KEY_STATUS_TEXT)
            ?: wi.outputData.getString(BatchAutomationWorker.KEY_STATUS_TEXT)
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
        libraryMedia = media,
        isBusy = st.isBusy,
        progressPercent = st.progressPercent,
        progressMessage = st.progressMessage,
        statusMessage = st.statusMessage,
        recentOutputs = st.recentOutputs,
        slideshowSlides = cr.slides,
        slideshowConfig = cr.config,
        beatAnalysis = cr.beatAnalysis,
        collageImageUris = cr.collageUris,
        collageConfig = cr.collageConfig,
        scannedFolderName = hc.folderName,
        scannedFolderVideos = hc.folderVideos,
        highlightCandidates = hc.candidates,
        highlightConfig = hc.config,
        captureFrames = hc.frames,
        timeLapseConfig = hc.tlConfig,
        isTimeLapseTimerRunning = hc.tlRunning,
        textToVideoConfig = t2v,
        previewTextSlides = AutomationMathAndAnalysisEngine.segmentArticleIntoSlides(t2v.scriptText, t2v.ttsSpeechRate),
        promoConfig = promo,
        generatorConfig = gen,
        targetVideoProbe = probe,
        compressionConfig = cp.compressionConfig,
        compressionPlan = cPlan,
        batchTargetUris = cp.batchUris,
        multiAspectSelection = cp.aspectSelection,
        introUri = cp.packSub.introUri,
        outroUri = cp.packSub.outroUri,
        splitMode = cp.packSub.splitMode,
        splitParamValue = cp.packSub.splitParamValue,
        splitPreviewSegments = splitSegments,
        replacementAudioUri = cp.packSub.replacementAudioUri,
        moovStatus = cp.packSub.moovStatus,
        activeBatchWorkCount = activeWorks,
        lastBatchWorkStatus = latestWorkMsg,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationStudioUiState())

  fun clearMessage() {
    statusMessage.value = null
  }

  // ---------------------------------------------------------------------------
  // 1. SLIDESHOW & COLLAGE ACTIONS
  // ---------------------------------------------------------------------------

  fun addSlideshowImages(uris: List<Uri>) {
    val cur = slideshowSlides.value.toMutableList()
    val defDur = slideshowConfig.value.template.defaultSlideMs
    uris.forEach { uri ->
      cur += SlideshowSlideItem(id = UUID.randomUUID().toString(), imageUriString = uri.toString(), durationMs = defDur)
    }
    slideshowSlides.value = cur
  }

  fun moveSlideshowItem(index: Int, delta: Int) {
    val list = slideshowSlides.value.toMutableList()
    val target = index + delta
    if (index !in list.indices || target !in list.indices) return
    val item = list.removeAt(index)
    list.add(target, item)
    slideshowSlides.value = list
  }

  fun removeSlideshowItem(id: String) {
    slideshowSlides.value = slideshowSlides.value.filterNot { it.id == id }
  }

  fun updateSlideCaptionAndDuration(id: String, caption: String, durationMs: Long) {
    slideshowSlides.value =
      slideshowSlides.value.map {
        if (it.id == id) it.copy(caption = caption, durationMs = durationMs.coerceIn(800L, 12000L))
        else it
      }
  }

  fun updateSlideshowConfig(transform: (SlideshowConfig) -> SlideshowConfig) {
    slideshowConfig.value = transform(slideshowConfig.value)
  }

  fun setSlideshowAudioAndAnalyzeBeats(uri: Uri) {
    slideshowConfig.value = slideshowConfig.value.copy(audioUriString = uri.toString())
    viewModelScope.launch {
      isBusy.value = true
      progressPercent.value = 20
      progressMessage.value = "تحليل قمم الإيقاع في الصوت..."
      val pcm = AndroidAudioCodecBridge.decodeUriToStereoPcm(ctx, uri, 44100, maxSeconds = 120)
      if (pcm != null) {
        val analysis = AutomationMathAndAnalysisEngine.detectAudioBeatPeaks(pcm)
        beatAnalysis.value = analysis
        val slides = slideshowSlides.value
        if (slides.isNotEmpty()) {
          val synced =
            AutomationMathAndAnalysisEngine.computeBeatSyncedSlideDurations(
              slideCount = slides.size,
              beatsMs = analysis.beatTimestampsMs,
              fallbackSlideMs = slideshowConfig.value.template.defaultSlideMs,
            )
          slideshowSlides.value = slides.mapIndexed { idx, s -> s.copy(durationMs = synced.getOrElse(idx) { s.durationMs }) }
        }
        statusMessage.value = "تم كشف ${analysis.beatTimestampsMs.size} نبضة إيقاع (${analysis.estimatedBpm} BPM)"
      } else {
        statusMessage.value = "تعذر تحليل الصوت المختار"
      }
      isBusy.value = false
      progressPercent.value = 0
    }
  }

  fun exportSlideshowVideo() {
    val slides = slideshowSlides.value
    if (slides.isEmpty() || isBusy.value) return
    runTrackedJob("تصيير عرض الصور") { saveFolder ->
      ContentCreationRenderEngine.renderSlideshowToMp4(ctx, slides, slideshowConfig.value, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun setCollageImages(uris: List<Uri>) {
    collageImageUris.value = (collageImageUris.value + uris.map { it.toString() }).distinct().take(6)
  }

  fun clearCollageImages() {
    collageImageUris.value = emptyList()
  }

  fun updateCollageConfig(transform: (CollageConfig) -> CollageConfig) {
    collageConfig.value = transform(collageConfig.value)
  }

  fun exportCollageVideo() {
    val imgs = collageImageUris.value
    if (imgs.isEmpty() || isBusy.value) return
    runTrackedJob("تصدير شبكة الصور المتحركة") { saveFolder ->
      ContentCreationRenderEngine.renderCollageGridToMp4(ctx, imgs, collageConfig.value, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 2. AUTO HIGHLIGHT REEL FROM FOLDER
  // ---------------------------------------------------------------------------

  fun loadFolderForHighlightReel(treeUri: Uri, folderName: String) {
    if (isBusy.value) return
    viewModelScope.launch {
      isBusy.value = true
      progressPercent.value = 10
      progressMessage.value = "فحص مجلد $folderName..."
      scannedFolderName.value = folderName
      val videos = HighlightAndFolderReelEngine.scanFolderForVideos(ctx, treeUri)
      scannedFolderVideos.value = videos
      if (videos.isNotEmpty()) {
        val candidates =
          HighlightAndFolderReelEngine.analyzeHighlightCandidates(
            context = ctx,
            videoUris = videos,
            segmentMs = highlightConfig.value.clipSegmentMs,
            targetTotalSec = highlightConfig.value.targetDurationSec,
          ) { p, m ->
            progressPercent.value = p; progressMessage.value = m
          }
        highlightCandidates.value = candidates
        statusMessage.value = "تم اختيار ${candidates.size} لقطات مميزة من أصل ${videos.size} فيديو"
      } else {
        highlightCandidates.value = emptyList()
        statusMessage.value = "لا توجد فيديوهات داخل المجلد المحدد"
      }
      isBusy.value = false
      progressPercent.value = 0
    }
  }

  fun analyzeLibraryAsHighlightFolder() {
    val media = uiState.value.libraryMedia
    if (media.isEmpty() || isBusy.value) {
      statusMessage.value = "المكتبة فارغة — استورد فيديوهات أو اختر مجلد SAF"
      return
    }
    viewModelScope.launch {
      isBusy.value = true
      scannedFolderName.value = "مكتبة الاستوديو (${media.size} فيديو)"
      val pairs = media.take(18).map { it.uriString to it.displayName }
      scannedFolderVideos.value = pairs
      val candidates =
        HighlightAndFolderReelEngine.analyzeHighlightCandidates(
          context = ctx,
          videoUris = pairs,
          segmentMs = highlightConfig.value.clipSegmentMs,
          targetTotalSec = highlightConfig.value.targetDurationSec,
        ) { p, m ->
          progressPercent.value = p; progressMessage.value = m
        }
      highlightCandidates.value = candidates
      isBusy.value = false
      progressPercent.value = 0
      statusMessage.value = "تم تحليل واقتناص ${candidates.size} أبرز لقطات"
    }
  }

  fun updateHighlightConfig(transform: (HighlightReelConfig) -> HighlightReelConfig) {
    highlightConfig.value = transform(highlightConfig.value)
  }

  fun exportHighlightReel() {
    val candidates = highlightCandidates.value
    if (candidates.isEmpty() || isBusy.value) return
    runTrackedJob("إنتاج الملخص التلقائي") { saveFolder ->
      HighlightAndFolderReelEngine.exportAutoHighlightReel(ctx, candidates, highlightConfig.value, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 3. TIME-LAPSE & STOP-MOTION STUDIO
  // ---------------------------------------------------------------------------

  fun updateTimeLapseConfig(transform: (TimeLapseConfig) -> TimeLapseConfig) {
    timeLapseConfig.value = transform(timeLapseConfig.value)
  }

  fun addCapturedFrameUri(uriString: String) {
    captureFrames.value =
      captureFrames.value + StopMotionFrame(id = UUID.randomUUID().toString(), uriString = uriString, capturedAtMs = System.currentTimeMillis())
  }

  fun addImportedFrames(uris: List<Uri>) {
    val newFrames = uris.map { StopMotionFrame(id = UUID.randomUUID().toString(), uriString = it.toString(), capturedAtMs = System.currentTimeMillis()) }
    captureFrames.value = captureFrames.value + newFrames
  }

  fun undoLastCapturedFrame() {
    val cur = captureFrames.value
    if (cur.isNotEmpty()) captureFrames.value = cur.dropLast(1)
  }

  fun clearCapturedFrames() {
    stopTimeLapseTimer()
    captureFrames.value = emptyList()
  }

  fun startTimeLapseTimer(onRequestShutterCapture: () -> Unit) {
    if (isTimeLapseTimerRunning.value) return
    isTimeLapseTimerRunning.value = true
    timeLapseJob =
      viewModelScope.launch {
        val cfg = timeLapseConfig.value
        val intervalMs = (cfg.intervalSec.coerceIn(0.4f, 30f) * 1000f).toLong()
        while (isTimeLapseTimerRunning.value && captureFrames.value.size < cfg.maxFrames) {
          onRequestShutterCapture()
          delay(intervalMs)
        }
        isTimeLapseTimerRunning.value = false
      }
  }

  fun stopTimeLapseTimer() {
    isTimeLapseTimerRunning.value = false
    timeLapseJob?.cancel()
    timeLapseJob = null
  }

  fun compileCapturedFramesVideo() {
    val frames = captureFrames.value
    if (frames.isEmpty() || isBusy.value) return
    val cfg = timeLapseConfig.value
    runTrackedJob("تجميع إطارات ${cfg.mode.labelAr}") { saveFolder ->
      ContentCreationRenderEngine.compileFramesToMp4(
        context = ctx,
        frameUris = frames.map { it.uriString },
        config = cfg,
        title = if (cfg.mode == com.example.editor.automation.CaptureStudioMode.TIME_LAPSE) "تايم_لابس" else "ستوب_موشن",
        saveFolderUriString = saveFolder,
      ) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 4. TEXT-TO-VIDEO, FAST PROMO, PROGRESS & COUNTDOWN GENERATORS
  // ---------------------------------------------------------------------------

  fun updateTextToVideoConfig(transform: (TextToVideoConfig) -> TextToVideoConfig) {
    textToVideoConfig.value = transform(textToVideoConfig.value)
  }

  fun exportTextToVideoReels() {
    if (textToVideoConfig.value.scriptText.isBlank() || isBusy.value) return
    runTrackedJob("تحويل المقال إلى فيديو ريلز") { saveFolder ->
      ContentCreationRenderEngine.renderTextToVideoReels(ctx, textToVideoConfig.value, ttsBridge, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun updatePromoConfig(transform: (PromoConfig) -> PromoConfig) {
    promoConfig.value = transform(promoConfig.value)
  }

  fun exportFastPromoVideo() {
    if (isBusy.value) return
    runTrackedJob("صناعة الملخص التشويقي") { saveFolder ->
      ContentCreationRenderEngine.renderFastPromoMp4(ctx, promoConfig.value, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun updateGeneratorConfig(transform: (OverlayGeneratorConfig) -> OverlayGeneratorConfig) {
    generatorConfig.value = transform(generatorConfig.value)
  }

  fun exportProgressOrCountdownVideo() {
    if (isBusy.value) return
    runTrackedJob("توليد شريط التقدم / العداد") { saveFolder ->
      ContentCreationRenderEngine.renderProgressOrCountdownMp4(ctx, generatorConfig.value, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 5. SMART COMPRESSION, MULTI-ASPECT, INTRO/OUTRO, SPLITTER & LOSSLESS
  // ---------------------------------------------------------------------------

  fun selectTargetVideoUri(uriString: String) {
    viewModelScope.launch {
      val probe = AutomationOutputStorage.probeMediaUri(ctx, uriString)
      targetVideoProbe.value = probe
      val tmp = AutomationOutputStorage.copyUriToTempFile(ctx, uriString, "moov_chk", "mp4")
      if (tmp != null) {
        moovStatus.value = Mp4FastStartRelocator.inspectMoovPlacement(tmp)
        tmp.delete()
      } else {
        moovStatus.value = null
      }
    }
  }

  fun addBatchTargetVideos(uris: List<Uri>) {
    batchTargetUris.value = (batchTargetUris.value + uris.map { it.toString() }).distinct()
    if (targetVideoProbe.value == null && uris.isNotEmpty()) {
      selectTargetVideoUri(uris.first().toString())
    }
  }

  fun clearBatchTargets() {
    batchTargetUris.value = emptyList()
  }

  fun updateCompressionConfig(transform: (CompressionConfig) -> CompressionConfig) {
    compressionConfig.value = transform(compressionConfig.value)
  }

  fun applyOneTapCompressionSize(sizeMb: Double) {
    compressionConfig.value = compressionConfig.value.copy(targetFileSizeMb = sizeMb)
  }

  fun runSmartCompressSingle() {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runTrackedJob("ضغط الفيديو الذكي (${compressionConfig.value.codec.name})") { saveFolder ->
      SmartCompressionAndPackagingEngine.compressVideo(ctx, target.uriString, compressionConfig.value, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun toggleMultiAspectRatio(ratio: AspectRatioPreset) {
    val cur = multiAspectSelection.value.toMutableSet()
    if (!cur.add(ratio) && cur.size > 1) cur.remove(ratio)
    multiAspectSelection.value = cur
  }

  fun runMultiAspectExportNow() {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runMultiOutputJob("تصدير متعدد المقاسات (${multiAspectSelection.value.size} مقاسات)") { saveFolder ->
      SmartCompressionAndPackagingEngine.exportMultiAspectBatch(
        context = ctx,
        sourceUriString = target.uriString,
        titleBase = target.displayName.substringBeforeLast('.'),
        ratios = multiAspectSelection.value.toList(),
        saveFolderUriString = saveFolder,
      ) { p, m -> progressPercent.value = p; progressMessage.value = m }
    }
  }

  fun setIntroUri(uri: Uri?) {
    introUri.value = uri?.toString()
  }

  fun setOutroUri(uri: Uri?) {
    outroUri.value = uri?.toString()
  }

  fun setSplitModeAndParam(mode: VideoSplitMode, param: Int) {
    splitMode.value = mode
    splitParamValue.value = param.coerceAtLeast(1)
  }

  fun runSplitVideoNow(chapters: List<VideoChapter> = emptyList()) {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runMultiOutputJob("تقسيم الفيديو (${splitMode.value.labelAr})") { saveFolder ->
      SmartCompressionAndPackagingEngine.splitVideo(
        context = ctx,
        sourceUriString = target.uriString,
        mode = splitMode.value,
        paramValue = splitParamValue.value,
        chapters = chapters,
        saveFolderUriString = saveFolder,
      ) { p, m -> progressPercent.value = p; progressMessage.value = m }
    }
  }

  fun setReplacementAudioUri(uri: Uri?) {
    replacementAudioUri.value = uri?.toString()
  }

  fun runLosslessRemux(format: LosslessContainerFormat) {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runTrackedJob("تغيير الحاوية إلى ${format.extension.uppercase()} بدون ترميز") { saveFolder ->
      SmartCompressionAndPackagingEngine.losslessRemuxContainer(ctx, target.uriString, format, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun runLosslessAudioReplace() {
    val target = targetVideoProbe.value ?: return
    val audio = replacementAudioUri.value ?: return
    if (isBusy.value) return
    runTrackedJob("استبدال الصوت بدون إعادة ترميز الفيديو") { saveFolder ->
      SmartCompressionAndPackagingEngine.losslessReplaceAudio(ctx, target.uriString, audio, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun runLosslessFixRotation(degrees: Int) {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    runTrackedJob("إصلاح التدوير (${degrees}°) بدون ترميز") { saveFolder ->
      SmartCompressionAndPackagingEngine.losslessFixRotation(ctx, target.uriString, degrees, saveFolder) { p, m ->
        progressPercent.value = p; progressMessage.value = m
      }
    }
  }

  fun runLosslessFastStart() {
    val target = targetVideoProbe.value ?: return
    if (isBusy.value) return
    viewModelScope.launch {
      isBusy.value = true
      progressPercent.value = 10
      val settings = settingsRepository.settingsFlow.first()
      val (res, st) =
        SmartCompressionAndPackagingEngine.losslessApplyFastStart(ctx, target.uriString, settings.saveFolderUri) { p, m ->
          progressPercent.value = p; progressMessage.value = m
        }
      moovStatus.value = if (res != null) MoovPlacementStatus.ALREADY_FAST_START else st
      if (res != null) {
        recentOutputs.value = listOf(res) + recentOutputs.value
        logTask("تهيئة Fast-Start moov", "${res.displayName} (${st.labelAr})", res.sizeBytes, "SUCCESS")
        statusMessage.value = "تم تجهيز ${res.displayName} للبث الفوري"
      } else {
        statusMessage.value = "تعذر تطبيق Fast-Start: ${st.labelAr}"
      }
      isBusy.value = false
      progressPercent.value = 0
    }
  }

  fun enqueueBatchWorker(kind: BatchJobKind) {
    if (!com.example.domain.util.GlobalActionDebouncer.instance.allow("batch_enqueue_${kind.name}")) return
    val uris =
      batchTargetUris.value.ifEmpty {
        targetVideoProbe.value?.let { listOf(it.uriString) } ?: emptyList()
      }
    if (uris.isEmpty()) {
      statusMessage.value = "اختر فيديو واحداً أو أكثر للمعالجة الجماعية أولاً"
      return
    }
    if (kind == BatchJobKind.INTRO_OUTRO_STAMP && introUri.value.isNullOrBlank() && outroUri.value.isNullOrBlank()) {
      statusMessage.value = "اختر فيديو المقدمة أو الخاتمة أولاً"
      return
    }
    val estInputBytes =
      uris.sumOf { com.example.domain.util.StoragePreflightGuard.estimateMediaUriBytes(ctx, it) }
        .coerceAtLeast(25L * 1024L * 1024L)
    val space = com.example.domain.util.StoragePreflightGuard.checkStorageForTask(ctx, estInputBytes)
    if (!space.hasEnoughSpace) {
      statusMessage.value = space.messageAr
      return
    }
    viewModelScope.launch {
      val settings = settingsRepository.settingsFlow.first()
      val payload =
        BatchJobPayload(
          kind = kind,
          title = kind.labelAr,
          sourceUris = uris,
          introUri = introUri.value,
          outroUri = outroUri.value,
          compressionConfig = compressionConfig.value,
          splitMode = splitMode.value,
          splitParamValue = splitParamValue.value,
          aspectRatios = multiAspectSelection.value.toList(),
          saveFolderUri = settings.saveFolderUri,
        )
      BatchAutomationWorker.enqueue(
        context = ctx,
        payload = payload,
        requiresCharging = settings.requireChargingForHeavyExports,
      )
      statusMessage.value =
        if (settings.requireChargingForHeavyExports) {
          "تمت جدولة «${kind.labelAr}» وستبدأ تلقائياً عند توصيل الشاحن (${uris.size} ملف)"
        } else {
          "تمت جدولة «${kind.labelAr}» في WorkManager (${uris.size} ملف)"
        }
    }
  }

  // ---------------------------------------------------------------------------
  // INTERNAL COROUTINE RUNNERS
  // ---------------------------------------------------------------------------

  private fun runTrackedJob(
    taskTitle: String,
    block: suspend (saveFolderUri: String?) -> PersistedAutomationOutput?,
  ) {
    if (isBusy.value || !com.example.domain.util.GlobalActionDebouncer.instance.allow("auto_job_$taskTitle")) return
    val space = com.example.domain.util.StoragePreflightGuard.checkStorageForTask(ctx, 25L * 1024L * 1024L)
    if (!space.hasEnoughSpace) {
      statusMessage.value = space.messageAr
      return
    }
    viewModelScope.launch {
      val t0 = System.currentTimeMillis()
      isBusy.value = true
      progressPercent.value = 4
      progressMessage.value = "بدء $taskTitle..."
      val settings = settingsRepository.settingsFlow.first()
      val res = runCatching { block(settings.saveFolderUri) }.getOrNull()
      if (res != null) {
        recentOutputs.value = listOf(res) + recentOutputs.value
        logTask(taskTitle, res.displayName, res.sizeBytes, "SUCCESS", System.currentTimeMillis() - t0)
        statusMessage.value = "تم الحفظ: ${res.displayName}"
      } else {
        logTask(taskTitle, "فشلت العملية", 0L, "FAILED", System.currentTimeMillis() - t0)
        statusMessage.value = "تعذر إتمام $taskTitle"
      }
      isBusy.value = false
      progressPercent.value = 0
      progressMessage.value = ""
    }
  }

  private fun runMultiOutputJob(
    taskTitle: String,
    block: suspend (saveFolderUri: String?) -> List<PersistedAutomationOutput>,
  ) {
    if (isBusy.value || !com.example.domain.util.GlobalActionDebouncer.instance.allow("auto_multi_$taskTitle")) return
    val space = com.example.domain.util.StoragePreflightGuard.checkStorageForTask(ctx, 40L * 1024L * 1024L)
    if (!space.hasEnoughSpace) {
      statusMessage.value = space.messageAr
      return
    }
    viewModelScope.launch {
      val t0 = System.currentTimeMillis()
      isBusy.value = true
      progressPercent.value = 4
      progressMessage.value = "بدء $taskTitle..."
      val settings = settingsRepository.settingsFlow.first()
      val list = runCatching { block(settings.saveFolderUri) }.getOrDefault(emptyList())
      if (list.isNotEmpty()) {
        recentOutputs.value = list + recentOutputs.value
        val sumBytes = list.sumOf { it.sizeBytes }
        logTask(taskTitle, "تم إنتاج ${list.size} ملفات", sumBytes, "SUCCESS", System.currentTimeMillis() - t0)
        statusMessage.value = "اكتمل $taskTitle (${list.size} ملف)"
      } else {
        logTask(taskTitle, "فشلت العملية", 0L, "FAILED", System.currentTimeMillis() - t0)
        statusMessage.value = "تعذر إتمام $taskTitle"
      }
      isBusy.value = false
      progressPercent.value = 0
      progressMessage.value = ""
    }
  }

  private suspend fun logTask(
    title: String,
    details: String,
    bytes: Long,
    status: String,
    durationMs: Long = 0L,
  ) {
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "AUTOMATION_STUDIO",
        title = title,
        details = details,
        status = status,
        bytesProcessed = bytes,
        durationMs = durationMs,
      )
    )
  }

  override fun onCleared() {
    stopTimeLapseTimer()
    ttsBridge.release()
    super.onCleared()
  }

  private data class CreationSlice(
    val slides: List<SlideshowSlideItem>,
    val config: SlideshowConfig,
    val beatAnalysis: BeatSyncAnalysis?,
    val collageUris: List<String>,
    val collageConfig: CollageConfig,
  )

  private data class HighlightCaptureSlice(
    val folderName: String,
    val folderVideos: List<Pair<String, String>>,
    val candidates: List<HighlightCandidateClip>,
    val config: HighlightReelConfig,
    val frames: List<StopMotionFrame>,
    val tlConfig: TimeLapseConfig,
    val tlRunning: Boolean,
  )

  private data class PackSubSlice(
    val introUri: String?,
    val outroUri: String?,
    val splitMode: VideoSplitMode,
    val splitParamValue: Int,
    val replacementAudioUri: String?,
    val moovStatus: MoovPlacementStatus?,
  )

  private data class CompressPackSlice(
    val probe: MediaProbeInfo?,
    val compressionConfig: CompressionConfig,
    val batchUris: List<String>,
    val aspectSelection: Set<AspectRatioPreset>,
    val packSub: PackSubSlice,
  )

  private data class StatusSlice(
    val isBusy: Boolean,
    val progressPercent: Int,
    val progressMessage: String,
    val statusMessage: String?,
    val recentOutputs: List<PersistedAutomationOutput>,
  )

  class Factory(
    private val application: Application,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return AutomationStudioViewModel(application, mediaDao, mediaRepository, settingsRepository) as T
    }
  }
}

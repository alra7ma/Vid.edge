package com.example.capture

import android.Manifest
import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import androidx.core.content.ContextCompat
import com.example.editor.automation.AutomationOutputStorage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground Service powering Phase (10/14) Screen Recorder:
 * - MediaProjection VirtualDisplay -> H.264 MediaCodec encoder
 * - Optional System Internal Audio (AudioPlaybackCapture API 29+) and/or Microphone -> AAC MediaCodec
 * - Pause/Resume support (continuous monotonic PTS without frozen gap frames)
 * - Notification action controls + optional System Floating Control Widget (when overlay permitted)
 */
class ScreenRecorderForegroundService : Service() {

  companion object {
    const val CHANNEL_ID = "videhatak_screen_recorder_channel"
    const val NOTIF_ID = 4102

    const val ACTION_START = "com.example.capture.START_SCREEN_RECORD"
    const val ACTION_PAUSE_RESUME = "com.example.capture.PAUSE_RESUME_SCREEN_RECORD"
    const val ACTION_STOP = "com.example.capture.STOP_SCREEN_RECORD"

    const val EXTRA_RESULT_CODE = "result_code"
    const val EXTRA_DATA_INTENT = "data_intent"
    const val EXTRA_WIDTH = "width"
    const val EXTRA_HEIGHT = "height"
    const val EXTRA_DENSITY = "density"
    const val EXTRA_FPS = "fps"
    const val EXTRA_BITRATE = "bitrate"
    const val EXTRA_AUDIO_MODE = "audio_mode"
    const val EXTRA_FLOATING = "floating"
    const val EXTRA_SAVE_FOLDER = "save_folder"

    private val _state = MutableStateFlow(ScreenRecorderState())
    val state: StateFlow<ScreenRecorderState> = _state.asStateFlow()

    fun startRecording(
      context: Context,
      resultCode: Int,
      data: Intent,
      width: Int,
      height: Int,
      densityDpi: Int,
      config: ScreenRecorderConfig,
      saveFolderUri: String?,
    ) {
      val intent =
        Intent(context, ScreenRecorderForegroundService::class.java).apply {
          action = ACTION_START
          putExtra(EXTRA_RESULT_CODE, resultCode)
          putExtra(EXTRA_DATA_INTENT, data)
          putExtra(EXTRA_WIDTH, width)
          putExtra(EXTRA_HEIGHT, height)
          putExtra(EXTRA_DENSITY, densityDpi)
          putExtra(EXTRA_FPS, config.fps)
          putExtra(EXTRA_BITRATE, config.videoBitrateMbps * 1_000_000)
          putExtra(EXTRA_AUDIO_MODE, config.audioMode.name)
          putExtra(EXTRA_FLOATING, config.showFloatingOverlay)
          putExtra(EXTRA_SAVE_FOLDER, saveFolderUri ?: "")
        }
      ContextCompat.startForegroundService(context, intent)
    }

    fun togglePauseResume(context: Context) {
      val i = Intent(context, ScreenRecorderForegroundService::class.java).apply { action = ACTION_PAUSE_RESUME }
      context.startService(i)
    }

    fun stopRecording(context: Context) {
      val i = Intent(context, ScreenRecorderForegroundService::class.java).apply { action = ACTION_STOP }
      context.startService(i)
    }
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val mainHandler = Handler(Looper.getMainLooper())

  private var mediaProjection: MediaProjection? = null
  private var virtualDisplay: VirtualDisplay? = null
  private var videoEncoder: MediaCodec? = null
  private var audioEncoder: MediaCodec? = null
  private var inputSurface: Surface? = null
  private var mediaMuxer: MediaMuxer? = null

  private var micRecord: AudioRecord? = null
  private var internalRecord: AudioRecord? = null

  private val muxLock = Any()
  @Volatile private var muxerStarted = false
  @Volatile private var videoTrackIndex = -1
  @Volatile private var audioTrackIndex = -1
  @Volatile private var expectAudioTrack = false

  @Volatile private var running = false
  @Volatile private var paused = false
  @Volatile private var pauseOffsetUs = 0L
  private var pauseStartedUs = 0L
  private var recordingStartNs = 0L

  private var outputFile: File? = null
  private var saveFolderUriString: String? = null
  private var timerJob: Job? = null
  private var recordJob: Job? = null

  private val overlayAndNotif by lazy { ScreenRecorderOverlayAndNotif(this) }

  private val projectionCallback =
    object : MediaProjection.Callback() {
      override fun onStop() {
        stopAndFinalize()
      }
    }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_START -> {
        if (!running) {
          startCaptureSession(intent)
        }
      }
      ACTION_PAUSE_RESUME -> {
        if (running) {
          if (!paused) {
            paused = true
            pauseStartedUs = System.nanoTime() / 1000L
          } else {
            val nowUs = System.nanoTime() / 1000L
            pauseOffsetUs += (nowUs - pauseStartedUs).coerceAtLeast(0L)
            paused = false
          }
          _state.value = _state.value.copy(isPaused = paused)
          overlayAndNotif.updateFloatingUi(_state.value.elapsedMs, paused)
          overlayAndNotif.updateNotification(paused)
        }
      }
      ACTION_STOP -> stopAndFinalize()
    }
    return START_NOT_STICKY
  }

  private fun startCaptureSession(intent: Intent) {
    overlayAndNotif.ensureChannel()
    val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
    @Suppress("DEPRECATION")
    val dataIntent =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
      } else {
        intent.getParcelableExtra(EXTRA_DATA_INTENT)
      }
    if (resultCode != Activity.RESULT_OK || dataIntent == null) {
      _state.value = _state.value.copy(errorMessage = "تم إلغاء إذن تسجيل الشاشة")
      stopSelf()
      return
    }

    val audioModeName = intent.getStringExtra(EXTRA_AUDIO_MODE) ?: ScreenRecordAudioMode.MIC_ONLY.name
    val audioMode = runCatching { ScreenRecordAudioMode.valueOf(audioModeName) }.getOrDefault(ScreenRecordAudioMode.MIC_ONLY)
    val hasMicPerm =
      ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val canMic = hasMicPerm && (audioMode == ScreenRecordAudioMode.MIC_ONLY || audioMode == ScreenRecordAudioMode.BOTH_MIC_AND_SYSTEM)
    val canInternal =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        (audioMode == ScreenRecordAudioMode.INTERNAL_SYSTEM || audioMode == ScreenRecordAudioMode.BOTH_MIC_AND_SYSTEM)

    val fgType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        if (canMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
      } else 0

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(NOTIF_ID, overlayAndNotif.buildNotification(paused), fgType)
    } else {
      startForeground(NOTIF_ID, overlayAndNotif.buildNotification(paused))
    }

    val width = ((intent.getIntExtra(EXTRA_WIDTH, 720) / 16) * 16).coerceIn(480, 1920)
    val height = ((intent.getIntExtra(EXTRA_HEIGHT, 1280) / 16) * 16).coerceIn(480, 1920)
    val density = intent.getIntExtra(EXTRA_DENSITY, resources.displayMetrics.densityDpi).coerceAtLeast(160)
    val fps = intent.getIntExtra(EXTRA_FPS, 30).coerceIn(15, 60)
    val bitrate = intent.getIntExtra(EXTRA_BITRATE, 8_000_000).coerceIn(2_000_000, 20_000_000)
    val showFloat = intent.getBooleanExtra(EXTRA_FLOATING, true)
    saveFolderUriString = intent.getStringExtra(EXTRA_SAVE_FOLDER)?.takeIf { it.isNotBlank() }

    val projMgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    val proj = projMgr.getMediaProjection(resultCode, dataIntent)
    if (proj == null) {
      _state.value = _state.value.copy(errorMessage = "تعذر بدء جلسة MediaProjection")
      stopSelf()
      return
    }
    mediaProjection = proj
    proj.registerCallback(projectionCallback, mainHandler)

    val dir = File(cacheDir, "screen_recordings").apply { mkdirs() }
    val out = File(dir, "screen_rec_${System.currentTimeMillis()}.mp4")
    outputFile = out

    try {
      val vFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
          setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
          setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
          setInteger(MediaFormat.KEY_FRAME_RATE, fps)
          setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
      val vEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      vEnc.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      val surface = vEnc.createInputSurface()
      vEnc.start()
      videoEncoder = vEnc
      inputSurface = surface

      virtualDisplay =
        proj.createVirtualDisplay(
          "VidehatakScreenRec",
          width,
          height,
          density,
          DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
          surface,
          null,
          null,
        )

      expectAudioTrack = canMic || canInternal
      if (expectAudioTrack) {
        val setup = ScreenRecorderMediaSetup.setupAudioCaptureAndEncoder(proj, canMic, canInternal)
        micRecord = setup.micRecord
        internalRecord = setup.internalRecord
        audioEncoder = setup.audioEncoder
        if (setup.audioEncoder == null) {
          expectAudioTrack = false
        }
      }

      mediaMuxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      muxerStarted = false
      videoTrackIndex = -1
      audioTrackIndex = -1

      running = true
      paused = false
      pauseOffsetUs = 0L
      recordingStartNs = System.nanoTime()
      _state.value = ScreenRecorderState(isRecording = true, isPaused = false, elapsedMs = 0L, errorMessage = null)

      if (showFloat && Settings.canDrawOverlays(this)) {
        mainHandler.post { overlayAndNotif.attachFloatingWidget() }
      }

      timerJob =
        scope.launch {
          while (isActive && running) {
            if (!paused) {
              val activeMs = ((System.nanoTime() - recordingStartNs) / 1_000_000L - pauseOffsetUs / 1000L).coerceAtLeast(0L)
              _state.value = _state.value.copy(elapsedMs = activeMs)
              mainHandler.post { overlayAndNotif.updateFloatingUi(_state.value.elapsedMs, paused) }
            }
            delay(400L)
          }
        }

      recordJob =
        scope.launch {
          val vThread = launch { drainVideoEncoderLoop() }
          val aThread = if (expectAudioTrack) launch { captureAndEncodeAudioLoop() } else null
          vThread.join()
          aThread?.join()
        }
    } catch (e: Exception) {
      _state.value = _state.value.copy(isRecording = false, errorMessage = "تعذر تشغيل مسجل الشاشة: ${e.message}")
      cleanupHardware()
      stopSelf()
    }
  }

  private val encodingLoops by lazy {
    ScreenRecorderEncodingLoops(
      muxLock = muxLock,
      isRunning = { running },
      isPaused = { paused },
      pauseOffsetUs = { pauseOffsetUs },
      expectAudioTrack = { expectAudioTrack },
      getMuxer = { mediaMuxer },
      isMuxerStarted = { muxerStarted },
      setMuxerStarted = { muxerStarted = it },
      getVideoTrackIndex = { videoTrackIndex },
      setVideoTrackIndex = { videoTrackIndex = it },
      getAudioTrackIndex = { audioTrackIndex },
      setAudioTrackIndex = { audioTrackIndex = it },
    )
  }

  private fun drainVideoEncoderLoop() {
    val enc = videoEncoder ?: return
    encodingLoops.drainVideoEncoderLoop(enc)
  }

  private fun captureAndEncodeAudioLoop() {
    val aEnc = audioEncoder ?: return
    encodingLoops.captureAndEncodeAudioLoop(aEnc, micRecord, internalRecord)
  }

  private fun stopAndFinalize() {
    if (!running) {
      stopSelf()
      return
    }
    running = false
    paused = false
    timerJob?.cancel()
    scope.launch {
      runCatching { recordJob?.join() }
      cleanupHardware()
      val file = outputFile
      val persisted =
        if (file != null && file.exists() && file.length() > 1024L) {
          AutomationOutputStorage.persistVideoOutput(
            context = this@ScreenRecorderForegroundService,
            sourceTempFile = file,
            fileName = "ScreenRec_${System.currentTimeMillis()}.mp4",
            mimeType = "video/mp4",
            saveFolderUriString = saveFolderUriString,
          )
        } else null
      file?.delete()

      _state.value =
        _state.value.copy(
          isRecording = false,
          isPaused = false,
          lastOutputUri = persisted?.outputUriString ?: "",
          lastOutputName = persisted?.displayName ?: "",
          lastOutputBytes = persisted?.sizeBytes ?: 0L,
        )
      mainHandler.post { overlayAndNotif.detachFloatingWidget() }
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
    }
  }

  private fun cleanupHardware() {
    runCatching { virtualDisplay?.release() }; virtualDisplay = null
    runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
    runCatching { mediaProjection?.stop() }; mediaProjection = null
    runCatching { videoEncoder?.stop(); videoEncoder?.release() }; videoEncoder = null
    runCatching { inputSurface?.release() }; inputSurface = null
    runCatching { micRecord?.stop(); micRecord?.release() }; micRecord = null
    runCatching { internalRecord?.stop(); internalRecord?.release() }; internalRecord = null
    runCatching { audioEncoder?.stop(); audioEncoder?.release() }; audioEncoder = null
    synchronized(muxLock) {
      if (muxerStarted) {
        runCatching { mediaMuxer?.stop() }
      }
      runCatching { mediaMuxer?.release() }
      mediaMuxer = null
      muxerStarted = false
    }
  }

  override fun onDestroy() {
    running = false
    timerJob?.cancel()
    cleanupHardware()
    mainHandler.post { overlayAndNotif.detachFloatingWidget() }
    scope.cancel()
    super.onDestroy()
  }
}

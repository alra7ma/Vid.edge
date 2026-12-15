package com.example.capture

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.editor.automation.AutomationOutputStorage
import java.io.File
import kotlin.math.max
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

  private var windowManager: WindowManager? = null
  private var floatingView: LinearLayout? = null
  private var floatingTimerLabel: TextView? = null
  private var floatingPauseBtn: TextView? = null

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
          updateFloatingUi()
          updateNotification()
        }
      }
      ACTION_STOP -> stopAndFinalize()
    }
    return START_NOT_STICKY
  }

  private fun startCaptureSession(intent: Intent) {
    ensureChannel()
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
      startForeground(NOTIF_ID, buildNotification(), fgType)
    } else {
      startForeground(NOTIF_ID, buildNotification())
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
        setupAudioCaptureAndEncoder(proj, canMic, canInternal)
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
        mainHandler.post { attachFloatingWidget() }
      }

      timerJob =
        scope.launch {
          while (isActive && running) {
            if (!paused) {
              val activeMs = ((System.nanoTime() - recordingStartNs) / 1_000_000L - pauseOffsetUs / 1000L).coerceAtLeast(0L)
              _state.value = _state.value.copy(elapsedMs = activeMs)
              mainHandler.post { updateFloatingUi() }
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

  @SuppressLint("MissingPermission")
  private fun setupAudioCaptureAndEncoder(proj: MediaProjection, canMic: Boolean, canInternal: Boolean) {
    val sr = 44100
    val chMask = AudioFormat.CHANNEL_IN_STEREO
    val minBuf = AudioRecord.getMinBufferSize(sr, chMask, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096) * 2

    if (canMic) {
      micRecord =
        runCatching {
          AudioRecord(MediaRecorder.AudioSource.MIC, sr, chMask, AudioFormat.ENCODING_PCM_16BIT, minBuf)
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
    }
    if (canInternal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      internalRecord =
        runCatching {
          val playbackCfg =
            AudioPlaybackCaptureConfiguration.Builder(proj)
              .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
              .addMatchingUsage(AudioAttributes.USAGE_GAME)
              .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
              .build()
          AudioRecord.Builder()
            .setAudioFormat(
              AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sr)
                .setChannelMask(chMask)
                .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setAudioPlaybackCaptureConfig(playbackCfg)
            .build()
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
    }

    if (micRecord == null && internalRecord == null) {
      expectAudioTrack = false
      return
    }

    val aFmt =
      MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
      }
    val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    aEnc.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    aEnc.start()
    audioEncoder = aEnc
    micRecord?.startRecording()
    internalRecord?.startRecording()
  }

  private fun drainVideoEncoderLoop() {
    val enc = videoEncoder ?: return
    val info = MediaCodec.BufferInfo()
    var lastPtsUs = -1L

    while (running) {
      val outIdx = runCatching { enc.dequeueOutputBuffer(info, 12_000L) }.getOrDefault(-1)
      when {
        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          synchronized(muxLock) {
            if (videoTrackIndex < 0) {
              videoTrackIndex = mediaMuxer?.addTrack(enc.outputFormat) ?: -1
              tryStartMuxerLocked()
            }
          }
        }
        outIdx >= 0 -> {
          val buf = enc.getOutputBuffer(outIdx)
          if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && !paused) {
            if (waitForMuxerReady()) {
              val adjustedPts = (info.presentationTimeUs - pauseOffsetUs).coerceAtLeast(lastPtsUs + 1L)
              lastPtsUs = adjustedPts
              info.presentationTimeUs = adjustedPts
              buf.position(info.offset)
              buf.limit(info.offset + info.size)
              synchronized(muxLock) {
                if (muxerStarted && videoTrackIndex >= 0) {
                  runCatching { mediaMuxer?.writeSampleData(videoTrackIndex, buf, info) }
                }
              }
            }
          }
          runCatching { enc.releaseOutputBuffer(outIdx, false) }
        }
      }
    }

    runCatching { enc.signalEndOfInputStream() }
    var eosWait = 0
    while (eosWait < 25) {
      val outIdx = runCatching { enc.dequeueOutputBuffer(info, 8_000L) }.getOrDefault(-1)
      if (outIdx >= 0) {
        val buf = enc.getOutputBuffer(outIdx)
        if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
          val adjustedPts = (info.presentationTimeUs - pauseOffsetUs).coerceAtLeast(lastPtsUs + 1L)
          lastPtsUs = adjustedPts
          info.presentationTimeUs = adjustedPts
          synchronized(muxLock) {
            if (muxerStarted && videoTrackIndex >= 0) {
              runCatching { mediaMuxer?.writeSampleData(videoTrackIndex, buf, info) }
            }
          }
        }
        runCatching { enc.releaseOutputBuffer(outIdx, false) }
        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
      } else {
        eosWait++
      }
    }
  }

  private fun captureAndEncodeAudioLoop() {
    val aEnc = audioEncoder ?: return
    val chunkShorts = 2048 // 1024 stereo frames
    val micBuf = ShortArray(chunkShorts)
    val sysBuf = ShortArray(chunkShorts)
    val mixBytes = ByteArray(chunkShorts * 2)
    val info = MediaCodec.BufferInfo()
    var totalSamplesWritten = 0L
    val sr = 44100L

    while (running) {
      val rawMicRead = micRecord?.read(micBuf, 0, chunkShorts) ?: 0
      val rawSysRead = internalRecord?.read(sysBuf, 0, chunkShorts) ?: 0
      val micRead = rawMicRead.coerceAtLeast(0)
      val sysRead = rawSysRead.coerceAtLeast(0)
      val n = if (micRead > 0 && sysRead > 0) minOf(micRead, sysRead) else maxOf(micRead, sysRead)
      if (n <= 0) {
        Thread.sleep(10)
        continue
      }
      if (paused) continue

      for (i in 0 until n) {
        val m = if (i < micRead) micBuf[i].toInt() else 0
        val s = if (i < sysRead) sysBuf[i].toInt() else 0
        val mixed = (m + s).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        mixBytes[i * 2] = (mixed and 0xFF).toByte()
        mixBytes[i * 2 + 1] = ((mixed ushr 8) and 0xFF).toByte()
      }

      val inIdx = runCatching { aEnc.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
      if (inIdx >= 0) {
        val inBuf = aEnc.getInputBuffer(inIdx)
        val byteLen = n * 2
        if (inBuf != null && inBuf.remaining() >= byteLen) {
          inBuf.clear()
          inBuf.put(mixBytes, 0, byteLen)
          val ptsUs = (totalSamplesWritten * 1_000_000L) / (sr * 2L)
          totalSamplesWritten += n
          aEnc.queueInputBuffer(inIdx, 0, byteLen, ptsUs, 0)
        }
      }
      drainAudioEncoder(aEnc, info)
    }

    val eosIdx = runCatching { aEnc.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
    if (eosIdx >= 0) {
      aEnc.queueInputBuffer(eosIdx, 0, 0, (totalSamplesWritten * 1_000_000L) / (sr * 2L), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    }
    drainAudioEncoder(aEnc, info)
  }

  private fun drainAudioEncoder(aEnc: MediaCodec, info: MediaCodec.BufferInfo) {
    while (true) {
      val outIdx = runCatching { aEnc.dequeueOutputBuffer(info, 0L) }.getOrDefault(-1)
      when {
        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          synchronized(muxLock) {
            if (audioTrackIndex < 0) {
              audioTrackIndex = mediaMuxer?.addTrack(aEnc.outputFormat) ?: -1
              tryStartMuxerLocked()
            }
          }
        }
        outIdx >= 0 -> {
          val buf = aEnc.getOutputBuffer(outIdx)
          if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
            if (waitForMuxerReady()) {
              buf.position(info.offset)
              buf.limit(info.offset + info.size)
              synchronized(muxLock) {
                if (muxerStarted && audioTrackIndex >= 0) {
                  runCatching { mediaMuxer?.writeSampleData(audioTrackIndex, buf, info) }
                }
              }
            }
          }
          runCatching { aEnc.releaseOutputBuffer(outIdx, false) }
        }
        else -> break
      }
    }
  }

  private fun tryStartMuxerLocked() {
    if (muxerStarted) return
    val videoReady = videoTrackIndex >= 0
    val audioReady = !expectAudioTrack || audioTrackIndex >= 0
    if (videoReady && audioReady) {
      mediaMuxer?.start()
      muxerStarted = true
    }
  }

  private fun waitForMuxerReady(): Boolean {
    if (muxerStarted) return true
    val deadline = System.currentTimeMillis() + 800L
    while (!muxerStarted && running && System.currentTimeMillis() < deadline) {
      Thread.sleep(10)
    }
    return muxerStarted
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
      mainHandler.post { detachFloatingWidget() }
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

  @SuppressLint("ClickableViewAccessibility")
  private fun attachFloatingWidget() {
    if (floatingView != null || !Settings.canDrawOverlays(this)) return
    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    windowManager = wm

    val container =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(24, 14, 24, 14)
        setBackgroundColor(0xE60F172A.toInt())
        gravity = android.view.Gravity.CENTER_VERTICAL
      }

    val timerTv =
      TextView(this).apply {
        text = "00:00"
        setTextColor(0xFFE5B95C.toInt())
        textSize = 14f
        setPadding(8, 0, 16, 0)
      }
    floatingTimerLabel = timerTv

    val pauseTv =
      TextView(this).apply {
        text = "إيقاف مؤقت"
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 13f
        setPadding(14, 8, 14, 8)
        setBackgroundColor(0xFF1E293B.toInt())
        setOnClickListener { togglePauseResume(this@ScreenRecorderForegroundService) }
      }
    floatingPauseBtn = pauseTv

    val stopTv =
      TextView(this).apply {
        text = "إنهاء"
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 13f
        setPadding(16, 8, 16, 8)
        setBackgroundColor(0xFFDC2626.toInt())
        setOnClickListener { stopRecording(this@ScreenRecorderForegroundService) }
      }

    container.addView(timerTv)
    container.addView(pauseTv)
    container.addView(stopTv)

    val layoutType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
      else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    val params =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        layoutType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 32
        y = 180
      }

    var initX = 0; var initY = 0
    var touchX = 0f; var touchY = 0f
    container.setOnTouchListener { _, ev ->
      when (ev.action) {
        MotionEvent.ACTION_DOWN -> {
          initX = params.x; initY = params.y
          touchX = ev.rawX; touchY = ev.rawY
          false
        }
        MotionEvent.ACTION_MOVE -> {
          params.x = initX + (ev.rawX - touchX).toInt()
          params.y = initY + (ev.rawY - touchY).toInt()
          runCatching { wm.updateViewLayout(container, params) }
          true
        }
        else -> false
      }
    }

    runCatching {
      wm.addView(container, params)
      floatingView = container
    }
  }

  private fun updateFloatingUi() {
    val ms = _state.value.elapsedMs
    floatingTimerLabel?.text = AutomationOutputStorage.formatClock(ms)
    floatingPauseBtn?.text = if (paused) "استئناف" else "مؤقت"
  }

  private fun detachFloatingWidget() {
    val v = floatingView ?: return
    runCatching { windowManager?.removeView(v) }
    floatingView = null
    floatingTimerLabel = null
    floatingPauseBtn = null
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      mgr.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, "مسجل الشاشة — فيديوهاتك", NotificationManager.IMPORTANCE_LOW)
      )
    }
  }

  private fun buildNotification(): Notification {
    val openApp =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val pauseIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, ScreenRecorderForegroundService::class.java).apply { action = ACTION_PAUSE_RESUME },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val stopIntent =
      PendingIntent.getService(
        this,
        2,
        Intent(this, ScreenRecorderForegroundService::class.java).apply { action = ACTION_STOP },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("فيديوهاتك — تسجيل الشاشة")
      .setContentText(if (paused) "متوقف مؤقتاً" else "جاري تسجيل الشاشة...")
      .setContentIntent(openApp)
      .setOngoing(true)
      .addAction(0, if (paused) "استئناف" else "إيقاف مؤقت", pauseIntent)
      .addAction(0, "إنهاء وحفظ", stopIntent)
      .build()
  }

  private fun updateNotification() {
    val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    mgr.notify(NOTIF_ID, buildNotification())
  }

  override fun onDestroy() {
    running = false
    timerJob?.cancel()
    cleanupHardware()
    mainHandler.post { detachFloatingWidget() }
    scope.cancel()
    super.onDestroy()
  }
}

package com.example.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates ExoPlayer DSP (skip silence, LoudnessEnhancer, 5-band Equalizer) and
 * background Sleep Timer between VidehatakPlaybackService and ProPlayerViewModel.
 */
object PlaybackEngineBridge {
  private val audioEnhancer = AudioEnhancerController()

  private val _equalizerState = MutableStateFlow(EqualizerState())
  val equalizerState: StateFlow<EqualizerState> = _equalizerState.asStateFlow()

  private val _skipSilenceEnabled = MutableStateFlow(false)
  val skipSilenceEnabled: StateFlow<Boolean> = _skipSilenceEnabled.asStateFlow()

  private val _sleepTimerRemainingSec = MutableStateFlow<Int?>(null)
  val sleepTimerRemainingSec: StateFlow<Int?> = _sleepTimerRemainingSec.asStateFlow()

  @Volatile private var activeExoPlayer: ExoPlayer? = null
  private var sleepTimerJob: Job? = null

  @OptIn(UnstableApi::class)
  fun bindExoPlayer(player: ExoPlayer) {
    activeExoPlayer = player
    player.skipSilenceEnabled = _skipSilenceEnabled.value
    attachAudioEffects(player.audioSessionId)
  }

  fun onAudioSessionIdChanged(audioSessionId: Int) {
    attachAudioEffects(audioSessionId)
  }

  private fun attachAudioEffects(audioSessionId: Int) {
    if (audioSessionId > 0) {
      _equalizerState.value = audioEnhancer.attachToSession(audioSessionId, _equalizerState.value)
    }
  }

  @OptIn(UnstableApi::class)
  fun setSkipSilence(enabled: Boolean) {
    _skipSilenceEnabled.value = enabled
    activeExoPlayer?.skipSilenceEnabled = enabled
  }

  fun setNightDialogueBoost(enabled: Boolean) {
    val updated = _equalizerState.value.copy(nightDialogueBoost = enabled)
    _equalizerState.value = updated
    audioEnhancer.applyState(updated)
  }

  fun setLoudnessGainMb(gainMb: Int) {
    val updated = _equalizerState.value.copy(loudnessGainMb = gainMb.coerceIn(0, 1500))
    _equalizerState.value = updated
    audioEnhancer.applyState(updated)
  }

  fun applyEqualizerPreset(preset: EqualizerPreset) {
    _equalizerState.value = audioEnhancer.applyPreset(preset, _equalizerState.value)
  }

  fun setBandLevel(bandIndex: Int, levelMb: Int) {
    val current = _equalizerState.value
    val nextBands = current.bandLevelsMb.toMutableList()
    if (bandIndex in nextBands.indices) {
      nextBands[bandIndex] = levelMb.coerceIn(current.minBandLevelMb, current.maxBandLevelMb)
      val updated = current.copy(bandLevelsMb = nextBands)
      _equalizerState.value = updated
      audioEnhancer.applyState(updated)
    }
  }

  fun startSleepTimer(minutes: Int, scope: CoroutineScope) {
    sleepTimerJob?.cancel()
    if (minutes <= 0) {
      _sleepTimerRemainingSec.value = null
      return
    }
    sleepTimerJob =
      scope.launch(Dispatchers.Main) {
        var remaining = minutes * 60
        while (remaining > 0) {
          _sleepTimerRemainingSec.value = remaining
          delay(1000L)
          remaining--
        }
        _sleepTimerRemainingSec.value = null
        activeExoPlayer?.pause()
      }
  }

  fun cancelSleepTimer() {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    _sleepTimerRemainingSec.value = null
  }

  fun unbind() {
    sleepTimerJob?.cancel()
    audioEnhancer.release()
    activeExoPlayer = null
  }
}

class VidehatakPlaybackService : MediaSessionService() {

  private var mediaSession: MediaSession? = null

  @OptIn(UnstableApi::class)
  override fun onCreate() {
    super.onCreate()
    ensurePlaybackNotificationChannel()

    val audioAttributes =
      AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    val player =
      ExoPlayer.Builder(this)
        .setAudioAttributes(audioAttributes, true)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(10_000L)
        .setSeekForwardIncrementMs(10_000L)
        .build()

    player.addListener(
      object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
          PlaybackEngineBridge.onAudioSessionIdChanged(audioSessionId)
        }
      }
    )
    PlaybackEngineBridge.bindExoPlayer(player)

    val launchIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val pendingIntent =
      PendingIntent.getActivity(
        this,
        101,
        launchIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    mediaSession =
      MediaSession.Builder(this, player)
        .setSessionActivity(pendingIntent)
        .build()

    val notificationProvider =
      DefaultMediaNotificationProvider.Builder(this)
        .setChannelId(CHANNEL_ID)
        .build()
    setMediaNotificationProvider(notificationProvider)
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
    val isTrusted =
      controllerInfo.uid == Process.myUid() ||
        controllerInfo.packageName == packageName ||
        controllerInfo.packageName in TRUSTED_MEDIA_CONTROLLERS
    return if (isTrusted) mediaSession else null
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    val player = mediaSession?.player
    if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
      stopSelf()
    }
  }

  override fun onDestroy() {
    PlaybackEngineBridge.unbind()
    mediaSession?.run {
      player.release()
      release()
    }
    mediaSession = null
    super.onDestroy()
  }

  private fun ensurePlaybackNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java)
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          "تشغيل الوسائط في الخلفية",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "إشعارات مشغل فيديوهاتك للتحكم بالصوت والفيديو بالخلفية"
        }
      manager.createNotificationChannel(channel)
    }
  }

  companion object {
    const val CHANNEL_ID = "videhatak_media_playback"
    private val TRUSTED_MEDIA_CONTROLLERS =
      setOf(
        "com.android.systemui",
        "com.google.android.projection.gearhead",
        "com.google.android.wearable.app",
        "com.android.bluetooth",
      )
  }
}

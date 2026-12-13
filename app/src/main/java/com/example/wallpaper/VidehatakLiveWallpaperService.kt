package com.example.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.VidehatakApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Android Video Live Wallpaper Service powered by Media3 ExoPlayer.
 * Reads the persisted wallpaper video URI from SettingsRepository, renders directly onto the
 * SurfaceHolder, pauses automatically when hidden to save battery, and loops seamlessly.
 */
class VidehatakLiveWallpaperService : WallpaperService() {

  override fun onCreateEngine(): Engine = VideoWallpaperEngine()

  companion object {
    fun launchSystemWallpaperPicker(context: Context) {
      val intent =
        Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
          putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(context, VidehatakLiveWallpaperService::class.java),
          )
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      runCatching { context.startActivity(intent) }.onFailure {
        val fallback =
          Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          }
        runCatching { context.startActivity(fallback) }
      }
    }
  }

  @androidx.annotation.OptIn(UnstableApi::class)
  private inner class VideoWallpaperEngine : Engine() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var observeJob: Job? = null
    private var currentUri: String = ""
    private var isSurfaceReady = false

    override fun onCreate(surfaceHolder: SurfaceHolder) {
      super.onCreate(surfaceHolder)
      val app = applicationContext as? VidehatakApplication ?: return
      observeJob =
        scope.launch {
          app.settingsRepository.settingsFlow.collect { settings ->
            val targetUri = settings.liveWallpaperVideoUri
            val volume = if (settings.liveWallpaperMuted) 0f else 1f
            val scaleMode =
              if (settings.liveWallpaperScaleCrop) C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
              else C.VIDEO_SCALING_MODE_SCALE_TO_FIT

            val p = ensurePlayer()
            p.volume = volume
            p.videoScalingMode = scaleMode
            if (targetUri.isNotBlank() && targetUri != currentUri) {
              currentUri = targetUri
              p.setMediaItem(MediaItem.fromUri(targetUri.toUri()))
              p.prepare()
              if (isVisible && isSurfaceReady) p.playWhenReady = true
            } else if (targetUri.isBlank() && isSurfaceReady) {
              drawIdleBranding(surfaceHolder)
            }
          }
        }
    }

    override fun onSurfaceCreated(holder: SurfaceHolder) {
      super.onSurfaceCreated(holder)
      isSurfaceReady = true
      val p = ensurePlayer()
      p.setVideoSurface(holder.surface)
      scope.launch {
        val app = applicationContext as? VidehatakApplication
        val settings = runCatching { app?.settingsRepository?.settingsFlow?.first() }.getOrNull()
        val uri = settings?.liveWallpaperVideoUri ?: currentUri
        if (uri.isNotBlank()) {
          if (uri != currentUri) {
            currentUri = uri
            p.setMediaItem(MediaItem.fromUri(uri.toUri()))
            p.prepare()
          }
          p.volume = if (settings?.liveWallpaperMuted != false) 0f else 1f
          p.videoScalingMode =
            if (settings?.liveWallpaperScaleCrop != false) C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            else C.VIDEO_SCALING_MODE_SCALE_TO_FIT
          p.playWhenReady = isVisible
        } else {
          drawIdleBranding(holder)
        }
      }
    }

    override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
      super.onSurfaceChanged(holder, format, width, height)
      player?.setVideoSurface(holder.surface)
    }

    override fun onVisibilityChanged(visible: Boolean) {
      super.onVisibilityChanged(visible)
      val p = player ?: return
      if (visible && currentUri.isNotBlank()) {
        p.playWhenReady = true
      } else {
        p.playWhenReady = false
      }
    }

    override fun onSurfaceDestroyed(holder: SurfaceHolder) {
      isSurfaceReady = false
      player?.clearVideoSurface(holder.surface)
      player?.playWhenReady = false
      super.onSurfaceDestroyed(holder)
    }

    override fun onDestroy() {
      observeJob?.cancel()
      player?.release()
      player = null
      scope.cancel()
      super.onDestroy()
    }

    private fun ensurePlayer(): ExoPlayer {
      player?.let { return it }
      return ExoPlayer.Builder(applicationContext).build().apply {
        repeatMode = Player.REPEAT_MODE_ONE
        playWhenReady = false
      }.also { player = it }
    }

    private fun drawIdleBranding(holder: SurfaceHolder) {
      val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
      try {
        canvas.drawColor(0xFF0A0F1D.toInt())
        val paint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE5B95C.toInt()
            textSize = 42f
            textAlign = Paint.Align.CENTER
          }
        canvas.drawText("فيديوهاتك — اختر فيديو للخلفية الحية", canvas.width / 2f, canvas.height / 2f, paint)
      } finally {
        runCatching { holder.unlockCanvasAndPost(canvas) }
      }
    }
  }
}

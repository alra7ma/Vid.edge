package com.example.download

import android.content.Context
import android.util.Log
import com.example.runtime.RuntimePackId
import com.example.runtime.RuntimePackManager
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

internal object YoutubeDlInitHelper {
  private const val TAG = "VidehatakDlEngine"

  @Volatile private var ytdlpInitialized = false
  @Volatile private var ffmpegInitialized = false

  init {
    RuntimePackManager.setOnPackChangedListener { id ->
      when (id) {
        RuntimePackId.YTDLP_PYTHON -> ytdlpInitialized = false
        RuntimePackId.FFMPEG -> ffmpegInitialized = false
      }
    }
  }

  fun ensureYtdlpInitialized(context: Context): Boolean {
    if (!RuntimePackManager.isPackInstalled(context, RuntimePackId.YTDLP_PYTHON)) return false
    if (ytdlpInitialized) return true
    synchronized(this) {
      if (ytdlpInitialized) return true
      return runCatching {
        YoutubeDL.getInstance().init(context.applicationContext)
        ytdlpInitialized = true
        true
      }.onFailure { err -> Log.w(TAG, "YoutubeDL init notice: ${err.message}") }.getOrDefault(false)
    }
  }

  fun ensureFfmpegInitialized(context: Context): Boolean {
    if (!RuntimePackManager.isPackInstalled(context, RuntimePackId.FFMPEG)) return false
    if (ffmpegInitialized) return true
    synchronized(this) {
      if (ffmpegInitialized) return true
      return runCatching {
        FFmpeg.getInstance().init(context.applicationContext)
        ffmpegInitialized = true
        true
      }.onFailure { err -> Log.w(TAG, "FFmpeg init notice: ${err.message}") }.getOrDefault(false)
    }
  }

  fun requireYtdlpReady(context: Context) {
    if (!RuntimePackManager.isPackInstalled(context, RuntimePackId.YTDLP_PYTHON)) {
      throw IllegalStateException("حزمة Python و yt-dlp غير مثبّتة. افتح الإعدادات ← حزم التشغيل عند الطلب لتنزيلها مرة واحدة.")
    }
    if (!ensureYtdlpInitialized(context)) {
      throw IllegalStateException("تعذر تهيئة محرك yt-dlp على هذا الجهاز")
    }
    ensureFfmpegInitialized(context)
  }
}

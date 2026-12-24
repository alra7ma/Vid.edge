package com.example.capture

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.editor.automation.AutomationOutputStorage

internal class ScreenRecorderOverlayAndNotif(private val context: Context) {

  private var windowManager: WindowManager? = null
  private var floatingView: LinearLayout? = null
  private var floatingTimerLabel: TextView? = null
  private var floatingPauseBtn: TextView? = null

  @SuppressLint("ClickableViewAccessibility")
  fun attachFloatingWidget() {
    if (floatingView != null || !Settings.canDrawOverlays(context)) return
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    windowManager = wm

    val container =
      LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(24, 14, 24, 14)
        setBackgroundColor(0xE60F172A.toInt())
        gravity = Gravity.CENTER_VERTICAL
      }

    val timerTv =
      TextView(context).apply {
        text = "00:00"
        setTextColor(0xFFE5B95C.toInt())
        textSize = 14f
        setPadding(8, 0, 16, 0)
      }
    floatingTimerLabel = timerTv

    val pauseTv =
      TextView(context).apply {
        text = "إيقاف مؤقت"
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 13f
        setPadding(14, 8, 14, 8)
        setBackgroundColor(0xFF1E293B.toInt())
        setOnClickListener { ScreenRecorderForegroundService.togglePauseResume(context) }
      }
    floatingPauseBtn = pauseTv

    val stopTv =
      TextView(context).apply {
        text = "إنهاء"
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 13f
        setPadding(16, 8, 16, 8)
        setBackgroundColor(0xFFDC2626.toInt())
        setOnClickListener { ScreenRecorderForegroundService.stopRecording(context) }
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

  fun updateFloatingUi(elapsedMs: Long, paused: Boolean) {
    floatingTimerLabel?.text = AutomationOutputStorage.formatClock(elapsedMs)
    floatingPauseBtn?.text = if (paused) "استئناف" else "مؤقت"
  }

  fun detachFloatingWidget() {
    val v = floatingView ?: return
    runCatching { windowManager?.removeView(v) }
    floatingView = null
    floatingTimerLabel = null
    floatingPauseBtn = null
  }

  fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      mgr.createNotificationChannel(
        NotificationChannel(
          ScreenRecorderForegroundService.CHANNEL_ID,
          "مسجل الشاشة — فيديوهاتك",
          NotificationManager.IMPORTANCE_LOW,
        )
      )
    }
  }

  fun buildNotification(paused: Boolean): Notification {
    val openApp =
      PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val pauseIntent =
      PendingIntent.getService(
        context,
        1,
        Intent(context, ScreenRecorderForegroundService::class.java).apply {
          action = ScreenRecorderForegroundService.ACTION_PAUSE_RESUME
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val stopIntent =
      PendingIntent.getService(
        context,
        2,
        Intent(context, ScreenRecorderForegroundService::class.java).apply {
          action = ScreenRecorderForegroundService.ACTION_STOP
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

    return NotificationCompat.Builder(context, ScreenRecorderForegroundService.CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("فيديوهاتك — تسجيل الشاشة")
      .setContentText(if (paused) "متوقف مؤقتاً" else "جاري تسجيل الشاشة...")
      .setContentIntent(openApp)
      .setOngoing(true)
      .addAction(0, if (paused) "استئناف" else "إيقاف مؤقت", pauseIntent)
      .addAction(0, "إنهاء وحفظ", stopIntent)
      .build()
  }

  fun updateNotification(paused: Boolean) {
    val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    mgr.notify(ScreenRecorderForegroundService.NOTIF_ID, buildNotification(paused))
  }
}

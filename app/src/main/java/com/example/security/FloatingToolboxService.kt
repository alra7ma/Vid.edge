package com.example.security

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.VidehatakApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Optional Floating Mini-Toolbox Overlay Service for Phase (11/14):
 * - Activated only when the user enables it and grants `Settings.canDrawOverlays`.
 * - Runs as a `specialUse` Foreground Service with a persistent notification and quick close control.
 * - Provides draggable floating shortcuts for:
 *   1) Screen Recorder
 *   2) Quick Capture / Slate Shot
 *   3) Download Copied Clipboard URL (brings MainActivity to foreground to read clipboard cleanly on Android 10+)
 */
class FloatingToolboxService : Service() {

  companion object {
    const val CHANNEL_ID = "videhatak_floating_toolbox_channel"
    const val NOTIF_ID = 4111

    const val ACTION_START_TOOLBOX = "com.example.security.ACTION_START_TOOLBOX"
    const val ACTION_STOP_TOOLBOX = "com.example.security.ACTION_STOP_TOOLBOX"

    const val ACTION_TOOLBOX_SCREEN_REC = "com.example.security.ACTION_TOOLBOX_SCREEN_REC"
    const val ACTION_TOOLBOX_CAPTURE = "com.example.security.ACTION_TOOLBOX_CAPTURE"
    const val ACTION_TOOLBOX_DOWNLOAD_CLIP = "com.example.security.ACTION_TOOLBOX_DOWNLOAD_CLIP"

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    fun start(context: Context) {
      if (!Settings.canDrawOverlays(context)) return
      val intent =
        Intent(context, FloatingToolboxService::class.java).apply {
          action = ACTION_START_TOOLBOX
        }
      ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
      val intent =
        Intent(context, FloatingToolboxService::class.java).apply {
          action = ACTION_STOP_TOOLBOX
        }
      runCatching { context.startService(intent) }
    }
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var windowManager: WindowManager? = null
  private var toolboxView: LinearLayout? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP_TOOLBOX -> {
        teardownOverlayAndStop(disableSetting = true)
      }
      ACTION_START_TOOLBOX, null -> {
        if (!Settings.canDrawOverlays(this)) {
          teardownOverlayAndStop(disableSetting = true)
          return START_NOT_STICKY
        }
        startAsForeground()
        attachOverlay()
        _isRunning.value = true
      }
    }
    return START_STICKY
  }

  private fun startAsForeground() {
    ensureChannel()
    val stopIntent =
      Intent(this, FloatingToolboxService::class.java).apply { action = ACTION_STOP_TOOLBOX }
    val stopPi =
      PendingIntent.getService(
        this,
        1,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val openAppIntent = Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP }
    val openPi =
      PendingIntent.getActivity(
        this,
        2,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification: Notification =
      NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("أدوات فيديوهاتك السريعة")
        .setContentText("الوضع العائم نشط: تسجيل الشاشة، لقطة سريعة، وتحميل رابط الحافظة")
        .setContentIntent(openPi)
        .addAction(0, "إيقاف", stopPi)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .build()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    } else {
      startForeground(NOTIF_ID, notification)
    }
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = getSystemService(NotificationManager::class.java)
      if (nm.getNotificationChannel(CHANNEL_ID) == null) {
        nm.createNotificationChannel(
          NotificationChannel(
            CHANNEL_ID,
            "الأدوات العائمة السريعة",
            NotificationManager.IMPORTANCE_LOW,
          )
        )
      }
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun attachOverlay() {
    if (toolboxView != null) return
    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    windowManager = wm

    val density = resources.displayMetrics.density
    fun dp(v: Int): Int = (v * density).toInt()

    val overlayType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
      } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
      }

    val params =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = dp(16)
        y = dp(160)
      }

    val containerBg =
      GradientDrawable().apply {
        setColor(Color.parseColor("#EA0E1525"))
        cornerRadius = dp(24).toFloat()
        setStroke(dp(1), Color.parseColor("#FFE5B95C"))
      }

    val root =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = containerBg
        setPadding(dp(10), dp(7), dp(10), dp(7))
      }

    val dragHandle =
      TextView(this).apply {
        text = "⋮⋮"
        textSize = 14f
        setTextColor(Color.parseColor("#FFE5B95C"))
        setPadding(dp(4), dp(4), dp(8), dp(4))
      }

    fun makeActionChip(label: String, textColor: Int, bgColor: Int, onClick: () -> Unit): TextView {
      val chipBg =
        GradientDrawable().apply {
          setColor(bgColor)
          cornerRadius = dp(14).toFloat()
        }
      return TextView(this).apply {
        text = label
        textSize = 11.5f
        setTextColor(textColor)
        background = chipBg
        setPadding(dp(9), dp(5), dp(9), dp(5))
        setOnClickListener { onClick() }
      }
    }

    val spacer1 = LinearLayout.LayoutParams(dp(6), 1)

    val recBtn =
      makeActionChip(
        label = "● شاشة",
        textColor = Color.WHITE,
        bgColor = Color.parseColor("#FFDC2626"),
      ) {
        launchAppAction(ACTION_TOOLBOX_SCREEN_REC)
      }

    val snapBtn =
      makeActionChip(
        label = "كاميرا",
        textColor = Color.parseColor("#FF0B101D"),
        bgColor = Color.parseColor("#FFE5B95C"),
      ) {
        launchAppAction(ACTION_TOOLBOX_CAPTURE)
      }

    val clipBtn =
      makeActionChip(
        label = "رابط",
        textColor = Color.WHITE,
        bgColor = Color.parseColor("#FF2563EB"),
      ) {
        launchAppAction(ACTION_TOOLBOX_DOWNLOAD_CLIP)
      }

    val closeBtn =
      makeActionChip(
        label = "✕",
        textColor = Color.parseColor("#FFE2E8F0"),
        bgColor = Color.parseColor("#33FFFFFF"),
      ) {
        teardownOverlayAndStop(disableSetting = true)
      }

    var initialX = 0
    var initialY = 0
    var initialTouchX = 0f
    var initialTouchY = 0f

    dragHandle.setOnTouchListener { _, event ->
      when (event.action) {
        MotionEvent.ACTION_DOWN -> {
          initialX = params.x
          initialY = params.y
          initialTouchX = event.rawX
          initialTouchY = event.rawY
          true
        }
        MotionEvent.ACTION_MOVE -> {
          params.x = initialX + (event.rawX - initialTouchX).toInt()
          params.y = initialY + (event.rawY - initialTouchY).toInt()
          runCatching { wm.updateViewLayout(root, params) }
          true
        }
        else -> false
      }
    }

    root.addView(dragHandle)
    root.addView(recBtn)
    root.addView(android.view.View(this).apply { layoutParams = spacer1 })
    root.addView(snapBtn)
    root.addView(android.view.View(this).apply { layoutParams = spacer1 })
    root.addView(clipBtn)
    root.addView(android.view.View(this).apply { layoutParams = spacer1 })
    root.addView(closeBtn)

    runCatching {
      wm.addView(root, params)
      toolboxView = root
    }.onFailure {
      teardownOverlayAndStop(disableSetting = true)
    }
  }

  private fun launchAppAction(actionStr: String) {
    val intent =
      Intent(this, MainActivity::class.java).apply {
        action = actionStr
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
      }
    startActivity(intent)
  }

  private fun teardownOverlayAndStop(disableSetting: Boolean) {
    toolboxView?.let { v ->
      runCatching { windowManager?.removeView(v) }
      toolboxView = null
    }
    _isRunning.value = false
    if (disableSetting) {
      scope.launch {
        runCatching {
          (application as? VidehatakApplication)?.settingsRepository?.setFloatingToolboxEnabled(false)
        }
      }
    }
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  override fun onDestroy() {
    toolboxView?.let { v ->
      runCatching { windowManager?.removeView(v) }
      toolboxView = null
    }
    _isRunning.value = false
    scope.cancel()
    super.onDestroy()
  }
}

package com.example.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.VidehatakApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WifiPortalStatus(
  val isRunning: Boolean = false,
  val serverUrl: String = "",
  val ipAddress: String = "",
  val port: Int = 0,
  val token: String = "",
  val portalAccessUrl: String = "",
)

class WifiShareForegroundService : Service() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onCreate() {
    super.onCreate()
    ensureChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      stopPortal()
      stopSelf()
      return START_NOT_STICKY
    }

    val app = application as VidehatakApplication
    val port = app.wifiHttpServer.start(scope)
    val ip = QrCodeGenerator.resolveLocalWifiIpAddress()
    val url = "http://$ip:$port"
    val token = app.wifiHttpServer.activeToken
    val accessUrl = if (token.isNotBlank()) "$url/?token=$token" else url

    _status.value =
      WifiPortalStatus(
        isRunning = true,
        serverUrl = url,
        ipAddress = ip,
        port = port,
        token = token,
        portalAccessUrl = accessUrl,
      )

    val notification = buildNotification(url)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }

    return START_STICKY
  }

  private fun stopPortal() {
    val app = application as VidehatakApplication
    app.wifiHttpServer.stop()
    _status.value = WifiPortalStatus(isRunning = false)
  }

  override fun onDestroy() {
    stopPortal()
    scope.cancel()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun buildNotification(url: String): Notification {
    val openIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openPending =
      PendingIntent.getActivity(
        this,
        201,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent =
      Intent(this, WifiShareForegroundService::class.java).apply { action = ACTION_STOP }
    val stopPending =
      PendingIntent.getService(
        this,
        202,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_upload)
      .setContentTitle("بوابة فيديوهاتك اللاسلكية نشطة")
      .setContentText("افتح على الكمبيوتر: $url")
      .setContentIntent(openPending)
      .setOngoing(true)
      .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف البوابة", stopPending)
      .build()
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = getSystemService(NotificationManager::class.java)
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          "بوابة المشاركة اللاسلكية Wi-Fi",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "إشعار استمرار عمل خادم Wi-Fi المحلي واستقبال روابط التحميل عن بُعد"
        }
      mgr.createNotificationChannel(channel)
    }
  }

  companion object {
    const val CHANNEL_ID = "videhatak_wifi_portal"
    const val NOTIFICATION_ID = 4042
    const val ACTION_STOP = "com.aistudio.videhatak.STOP_WIFI_PORTAL"

    private val _status = MutableStateFlow(WifiPortalStatus())
    val status: StateFlow<WifiPortalStatus> = _status.asStateFlow()

    fun start(context: Context) {
      val intent = Intent(context, WifiShareForegroundService::class.java)
      ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
      val intent =
        Intent(context, WifiShareForegroundService::class.java).apply { action = ACTION_STOP }
      context.startService(intent)
    }
  }
}

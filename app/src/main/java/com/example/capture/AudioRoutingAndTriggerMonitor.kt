package com.example.capture

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Enumerates built-in, Bluetooth (SCO/BLE), USB-C, and wired headset microphones via AudioManager,
 * routes audio communication/recording preference, and runs low-latency PCM monitoring for
 * Voice-Activated Teleprompter Auto-Scroll & Clap-to-Record hands-free trigger.
 */
object AudioRoutingAndTriggerMonitor {

  fun listInputDevices(context: Context): List<AudioInputDeviceUi> {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return emptyList()
    return am.getDevices(AudioManager.GET_DEVICES_INPUTS)
      .distinctBy { it.id }
      .map { dev ->
        val typeLabel =
          when (dev.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "ميكروفون الهاتف"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "بلوتوث لاسلكي"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "ميكروفون USB-C"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "سماعة سلكية"
            else -> "مدخل صوتي"
          }
        val friendlyName = dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: typeLabel
        AudioInputDeviceUi(id = dev.id, name = friendlyName, typeLabelAr = typeLabel)
      }
  }

  fun selectInputDevice(context: Context, deviceId: Int): Boolean {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
    val target = am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == deviceId } ?: return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      runCatching { am.setCommunicationDevice(target) }
    } else if (target.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
      @Suppress("DEPRECATION")
      runCatching {
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        am.startBluetoothSco()
        am.isBluetoothScoOn = true
      }
    } else {
      @Suppress("DEPRECATION")
      runCatching {
        if (am.isBluetoothScoOn) {
          am.stopBluetoothSco()
          am.isBluetoothScoOn = false
        }
        am.mode = AudioManager.MODE_NORMAL
      }
    }
    return true
  }

  @SuppressLint("MissingPermission")
  fun startMonitor(
    context: Context,
    scope: CoroutineScope,
    preferredDeviceId: Int?,
    onAcousticUpdate: (voiceSpeaking: Boolean, clapTriggered: Boolean, rmsLevel: Float) -> Unit,
  ): Job? {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      return null
    }
    return scope.launch(Dispatchers.IO) {
      val sr = 16000
      val bufSamples = 1024
      val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(bufSamples * 4)
      val rec =
        runCatching {
          AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull() ?: return@launch

      if (preferredDeviceId != null) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val dev = am?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.firstOrNull { it.id == preferredDeviceId }
        if (dev != null) runCatching { rec.setPreferredDevice(dev) }
      }

      val samples = ShortArray(bufSamples)
      var lastClapMs = 0L
      try {
        rec.startRecording()
        while (isActive) {
          val read = rec.read(samples, 0, bufSamples)
          if (read > 0) {
            val res = CameraAnalysisMathEngine.detectAcousticClapAndVoice(if (read == bufSamples) samples else samples.copyOf(read))
            val now = System.currentTimeMillis()
            val fireClap = res.isClapDetected && (now - lastClapMs > 1400L)
            if (fireClap) lastClapMs = now
            onAcousticUpdate(res.isVoiceSpeaking, fireClap, res.rmsNormalized)
          } else {
            delay(20L)
          }
        }
      } finally {
        runCatching { rec.stop(); rec.release() }
      }
    }
  }
}

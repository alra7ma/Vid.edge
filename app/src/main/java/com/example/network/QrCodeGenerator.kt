package com.example.network

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface

object QrCodeGenerator {

  fun generateQrBitmap(content: String, sizePx: Int = 512): ImageBitmap? {
    return runCatching {
      val hints = mapOf(EncodeHintType.MARGIN to 1)
      val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
      val pixels = IntArray(sizePx * sizePx)
      for (y in 0 until sizePx) {
        val offset = y * sizePx
        for (x in 0 until sizePx) {
          pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
        }
      }
      Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
      }.asImageBitmap()
    }.getOrNull()
  }

  fun resolveLocalWifiIpAddress(): String {
    return runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
      val candidates = mutableListOf<String>()
      for (ni in interfaces) {
        if (!ni.isUp || ni.isLoopback) continue
        val addrs = ni.inetAddresses
        while (addrs.hasMoreElements()) {
          val addr = addrs.nextElement()
          if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
            val ip = addr.hostAddress ?: continue
            if (ni.name.startsWith("wlan", ignoreCase = true) || ni.name.startsWith("ap", ignoreCase = true)) {
              return ip
            }
            candidates.add(ip)
          }
        }
      }
      candidates.firstOrNull() ?: "127.0.0.1"
    }.getOrDefault("127.0.0.1")
  }
}

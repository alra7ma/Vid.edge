package com.example.ui.screens

import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.atomic.AtomicBoolean

internal const val SNIFFER_JS_BRIDGE_NAME = "VidehatakSniffer"

internal class SafeWebViewLifecycle {
  private val destroyed = AtomicBoolean(false)
  private val rendererGone = AtomicBoolean(false)
  private val mainHandler = Handler(Looper.getMainLooper())
  @Volatile var webView: WebView? = null

  fun isAlive(): Boolean = webView != null && !destroyed.get() && !rendererGone.get()

  fun postIfAlive(action: (WebView) -> Unit) {
    mainHandler.post {
      val wv = webView ?: return@post
      if (!destroyed.get() && !rendererGone.get()) {
        action(wv)
      }
    }
  }

  fun onRendererGone(onDetached: () -> Unit) {
    if (!rendererGone.compareAndSet(false, true)) return
    mainHandler.post {
      destroySafely()
      onDetached()
    }
  }

  fun destroySafely() {
    if (!destroyed.compareAndSet(false, true)) return
    val wv = webView
    webView = null
    if (wv == null) return
    runCatching {
      if (!rendererGone.get()) {
        wv.evaluateJavascript(
          "if (window.__videhatakSnifferTimer) { clearInterval(window.__videhatakSnifferTimer); window.__videhatakSnifferTimer = null; }",
          null,
        )
        wv.stopLoading()
      }
      wv.removeJavascriptInterface(SNIFFER_JS_BRIDGE_NAME)
      wv.webChromeClient = null
      wv.webViewClient = WebViewClient()
      (wv.parent as? ViewGroup)?.removeView(wv)
      wv.destroy()
    }
  }
}

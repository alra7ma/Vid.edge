package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Build
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.download.AdAndSnifferInterceptor
import com.example.download.SniffedMediaItem
import com.example.ui.components.LtrTechnicalText
import com.example.ui.components.TechnicalBadge
import java.io.ByteArrayInputStream

private class SnifferJsBridge(
  private val onDiscovered: (url: String) -> Unit,
) {
  @JavascriptInterface
  fun onMediaUrlFound(url: String) {
    val clean = url.trim()
    if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
      onDiscovered(clean)
    }
  }
}

/**
 * Built-in Smart Media Sniffer WebView Browser:
 * - Ad & Tracker Host Blocker + Popup Window Blocker
 * - Captures MP4, M3U8, MPD, WEBM, AUDIO requests + DOM video sources
 * - Captures active Cookie headers & Referer per site for authenticated downloads
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaSnifferWebViewScreen(
  initialUrl: String,
  onDownloadSniffedItem: (SniffedMediaItem) -> Unit,
  onInspectUrlInDownloader: (url: String, cookie: String) -> Unit,
  onRecordLiveStream: (url: String, title: String, cookie: String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val startUrl =
    initialUrl.ifBlank { "https://archive.org/details/movies" }
  var addressInput by remember { mutableStateOf(startUrl) }
  var currentPageTitle by remember { mutableStateOf("المتصفح الذكي") }
  var pageProgress by remember { mutableIntStateOf(0) }
  var adBlockerEnabled by remember { mutableStateOf(true) }
  var blockedAdsCount by remember { mutableIntStateOf(0) }
  var blockedPopupsCount by remember { mutableIntStateOf(0) }
  var showSniffedSheet by remember { mutableStateOf(false) }

  val sniffedItems = remember { mutableStateListOf<SniffedMediaItem>() }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }

  fun recordSniffedUrl(url: String, referer: String) {
    val kind = AdAndSnifferInterceptor.classifySniffedMediaUrl(url) ?: return
    if (sniffedItems.any { it.url == url }) return
    val cookie = runCatching { CookieManager.getInstance().getCookie(referer.ifBlank { url }).orEmpty() }.getOrDefault("")
    sniffedItems.add(
      0,
      SniffedMediaItem(
        url = url,
        mediaKind = kind,
        titleHint = currentPageTitle.ifBlank { "فيديو مقتنص" },
        cookieHeader = cookie,
        refererUrl = referer,
      ),
    )
  }

  fun loadInputUrl(raw: String) {
    val trimmed = raw.trim()
    val finalUrl =
      when {
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
        trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
        else -> "https://duckduckgo.com/?q=${android.net.Uri.encode(trimmed)}"
      }
    addressInput = finalUrl
    webViewRef?.loadUrl(finalUrl)
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    topBar = {
      Column {
        TopAppBar(
          title = {
            Column {
              Text(
                text = currentPageTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text =
                  if (adBlockerEnabled)
                    "مانع الإعلانات نشط · حُجب $blockedAdsCount إعلان و$blockedPopupsCount نافذة"
                  else "مانع الإعلانات متوقف",
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (adBlockerEnabled) MaterialTheme.colorScheme.secondary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          },
          navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("sniffer_back_btn")) {
              Icon(Icons.Default.Close, contentDescription = "إغلاق المتصفح")
            }
          },
          actions = {
            IconButton(onClick = { if (webViewRef?.canGoBack() == true) webViewRef?.goBack() }) {
              Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "رجوع")
            }
            IconButton(onClick = { if (webViewRef?.canGoForward() == true) webViewRef?.goForward() }) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "تقدم")
            }
            IconButton(onClick = { webViewRef?.reload() }) {
              Icon(Icons.Default.Refresh, contentDescription = "تحديث")
            }
          },
        )

        // Address bar & AdBlock switch
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
              value = addressInput,
              onValueChange = { addressInput = it },
              placeholder = { Text("https://...") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
              keyboardActions = KeyboardActions(onGo = { loadInputUrl(addressInput) }),
              trailingIcon = {
                IconButton(onClick = { loadInputUrl(addressInput) }) {
                  Icon(Icons.Default.Search, contentDescription = "فتح الرابط")
                }
              },
              modifier = Modifier.weight(1f).testTag("sniffer_url_input"),
            )
          }
          Surface(
            color =
              if (adBlockerEnabled) MaterialTheme.colorScheme.secondaryContainer
              else MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(12.dp),
            onClick = { adBlockerEnabled = !adBlockerEnabled },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                Icons.Default.Security,
                contentDescription = "مانع الإعلانات",
                tint =
                  if (adBlockerEnabled) MaterialTheme.colorScheme.secondary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
              Text(
                if (adBlockerEnabled) "حماية" else "بدون",
                style = MaterialTheme.typography.labelMedium,
              )
            }
          }
        }

        // Quick Bookmarks Strip
        LazyRow(
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val quickSites =
            listOf(
              "أرشيف الفيديوهات" to "https://archive.org/details/movies",
              "Vimeo" to "https://vimeo.com/watch",
              "Pexels فيديو" to "https://www.pexels.com/videos/",
              "Pixabay فيديو" to "https://pixabay.com/videos/",
            )
          items(quickSites) { (label, url) ->
            FilterChip(
              selected = addressInput.startsWith(url),
              onClick = { loadInputUrl(url) },
              label = { Text(label) },
              leadingIcon = { Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
          }
        }

        if (pageProgress in 1..99) {
          LinearProgressIndicator(
            progress = { pageProgress / 100f },
            modifier = Modifier.fillMaxWidth().height(3.dp),
          )
        }
      }
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { showSniffedSheet = true },
        icon = {
          BadgedBox(
            badge = {
              if (sniffedItems.isNotEmpty()) {
                Badge { Text(sniffedItems.size.toString()) }
              }
            }
          ) {
            Icon(Icons.Default.Sensors, contentDescription = "الوسائط المكتشفة")
          }
        },
        text = { Text("الوسائط المقتنصة (${sniffedItems.size})") },
        modifier = Modifier.testTag("sniffer_captured_fab"),
      )
    },
  ) { innerPadding ->
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      AndroidView(
        factory = { ctx ->
          WebView(ctx).apply {
            layoutParams =
              ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )
            val cookieMgr = CookieManager.getInstance()
            cookieMgr.setAcceptCookie(true)
            cookieMgr.setAcceptThirdPartyCookies(this, false)

            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              allowFileAccess = false
              allowContentAccess = false
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
              }
              mediaPlaybackRequiresUserGesture = false
              useWideViewPort = true
              loadWithOverviewMode = true
              setSupportMultipleWindows(false)
              javaScriptCanOpenWindowsAutomatically = false
              mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }

            addJavascriptInterface(
              SnifferJsBridge { url ->
                post { recordSniffedUrl(url, this.url ?: addressInput) }
              },
              "VidehatakSniffer",
            )

            webChromeClient =
              object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                  pageProgress = newProgress
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                  if (!title.isNullOrBlank()) currentPageTitle = title
                }

                override fun onCreateWindow(
                  view: WebView?,
                  isDialog: Boolean,
                  isUserGesture: Boolean,
                  resultMsg: Message?,
                ): Boolean {
                  blockedPopupsCount++
                  return false
                }
              }

            webViewClient =
              object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                  if (!url.isNullOrBlank()) addressInput = url
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                  pageProgress = 100
                  // Inject DOM <video>/<source> & media URL detector
                  view?.evaluateJavascript(
                    """
                    (function() {
                      if (window.__videhatakSnifferTimer) {
                        clearInterval(window.__videhatakSnifferTimer);
                      }
                      function scanMedia() {
                        document.querySelectorAll('video, source, audio').forEach(function(el) {
                          var src = el.currentSrc || el.src;
                          if (src && (src.indexOf('http://') === 0 || src.indexOf('https://') === 0)) {
                            VidehatakSniffer.onMediaUrlFound(src);
                          }
                        });
                      }
                      scanMedia();
                      window.__videhatakSnifferTimer = setInterval(scanMedia, 2500);
                    })();
                    """.trimIndent(),
                    null,
                  )
                }

                override fun shouldOverrideUrlLoading(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): Boolean {
                  val uri = request?.url ?: return true
                  val scheme = uri.scheme?.lowercase().orEmpty()
                  if (scheme != "http" && scheme != "https") {
                    return true
                  }
                  val target = uri.toString()
                  if (adBlockerEnabled && AdAndSnifferInterceptor.isBlockedAdOrTracker(target)) {
                    blockedPopupsCount++
                    return true
                  }
                  return false
                }

                override fun onLoadResource(view: WebView?, url: String?) {
                  if (!url.isNullOrBlank()) {
                    val pageUrl = addressInput
                    post { recordSniffedUrl(url, pageUrl) }
                  }
                }

                override fun shouldInterceptRequest(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): WebResourceResponse? {
                  val reqUrl = request?.url?.toString().orEmpty()
                  if (adBlockerEnabled && AdAndSnifferInterceptor.isBlockedAdOrTracker(reqUrl)) {
                    post { blockedAdsCount++ }
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                  }
                  if (AdAndSnifferInterceptor.classifySniffedMediaUrl(reqUrl) != null) {
                    val pageUrl = addressInput
                    post { recordSniffedUrl(reqUrl, pageUrl) }
                  }
                  return super.shouldInterceptRequest(view, request)
                }
              }

            loadUrl(startUrl)
            webViewRef = this
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      webViewRef?.let { wv ->
        runCatching {
          wv.evaluateJavascript(
            "if (window.__videhatakSnifferTimer) { clearInterval(window.__videhatakSnifferTimer); window.__videhatakSnifferTimer = null; }",
            null,
          )
          wv.stopLoading()
          wv.removeJavascriptInterface("VidehatakSniffer")
          wv.destroy()
        }
      }
      webViewRef = null
    }
  }

  if (showSniffedSheet) {
    ModalBottomSheet(onDismissRequest = { showSniffedSheet = false }) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column {
            Text("الوسائط المكتشفة (${sniffedItems.size})", style = MaterialTheme.typography.titleLarge)
            Text(
              "يتم تمرير ملفات تعريف الارتباط Cookies وReferer تلقائياً للتحميل",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(checked = adBlockerEnabled, onCheckedChange = { adBlockerEnabled = it })
        }

        if (sniffedItems.isEmpty()) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          ) {
            Text(
              text = "شغّل الفيديو داخل الصفحة وسيقوم القانص الذكي بالتقاط روابط MP4 و M3U8 و MPD تلقائياً.",
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.padding(16.dp),
            )
          }
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxWidth().height(340.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(sniffedItems, key = { it.url }) { item ->
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      Icon(Icons.Default.VideoFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                      TechnicalBadge(text = item.mediaKind)
                      if (item.cookieHeader.isNotBlank()) {
                        TechnicalBadge(
                          text = "Cookies ✓",
                          containerColor = MaterialTheme.colorScheme.secondaryContainer,
                          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                      }
                    }
                    Text(
                      item.titleHint,
                      style = MaterialTheme.typography.labelLarge,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  LtrTechnicalText(
                    text = item.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                      onClick = {
                        onDownloadSniffedItem(item)
                        showSniffedSheet = false
                      },
                      modifier = Modifier.weight(1f),
                    ) {
                      Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("تنزيل")
                    }
                    if (item.mediaKind == "M3U8") {
                      OutlinedButton(
                        onClick = {
                          onRecordLiveStream(item.url, item.titleHint, item.cookieHeader)
                          showSniffedSheet = false
                        },
                      ) {
                        Icon(
                          Icons.Default.FiberManualRecord,
                          contentDescription = null,
                          tint = Color(0xFFEF4444),
                          modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("تسجيل مباشر")
                      }
                    } else {
                      OutlinedButton(
                        onClick = {
                          onInspectUrlInDownloader(item.url, item.cookieHeader)
                          showSniffedSheet = false
                        },
                      ) {
                        Text("تحليل")
                      }
                    }
                  }
                }
              }
            }
          }
        }
        Spacer(Modifier.height(14.dp))
      }
    }
  }
}

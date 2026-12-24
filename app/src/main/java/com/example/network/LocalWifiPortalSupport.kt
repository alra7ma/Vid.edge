package com.example.network

import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.domain.model.MediaAsset
import com.example.domain.util.Formatters
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import org.json.JSONObject

internal object LocalWifiPortalSupport {

  fun skipFully(stream: InputStream, bytesToSkip: Long) {
    var remaining = bytesToSkip
    val discard = ByteArray(16 * 1024)
    while (remaining > 0L) {
      val skipped = stream.skip(remaining)
      if (skipped > 0L) {
        remaining -= skipped
      } else {
        val read = stream.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
        if (read <= 0) break
        remaining -= read
      }
    }
  }

  fun copyLimited(input: InputStream, output: OutputStream, bytesToCopy: Long) {
    var remaining = bytesToCopy
    val buffer = ByteArray(64 * 1024)
    while (remaining > 0L) {
      val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
      if (read <= 0) break
      output.write(buffer, 0, read)
      remaining -= read
    }
  }

  fun sendTextResponse(
    output: OutputStream,
    code: Int,
    contentType: String,
    body: String,
  ) {
    val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
    val reason =
      when (code) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        413 -> "Payload Too Large"
        else -> "Not Found"
      }
    val headers =
      "HTTP/1.1 $code $reason\r\n" +
        "Content-Type: $contentType\r\n" +
        "Content-Length: ${bodyBytes.size}\r\n" +
        "Connection: close\r\n\r\n"
    output.write(headers.toByteArray(StandardCharsets.US_ASCII))
    output.write(bodyBytes)
    output.flush()
  }

  fun readLineAscii(input: InputStream): String? {
    val bos = ByteArrayOutputStream()
    var b = input.read()
    if (b == -1) return null
    while (b != -1) {
      if (b == '\n'.code) break
      if (b != '\r'.code && bos.size() < 8192) bos.write(b)
      b = input.read()
    }
    return bos.toString(StandardCharsets.US_ASCII.name())
  }

  fun readFixedBytes(input: InputStream, count: Int): ByteArray {
    val data = ByteArray(count)
    var readTotal = 0
    while (readTotal < count) {
      val r = input.read(data, readTotal, count - readTotal)
      if (r <= 0) break
      readTotal += r
    }
    return if (readTotal == count) data else data.copyOf(readTotal)
  }

  fun parseQueryParam(query: String, key: String): String? {
    if (query.isBlank()) return null
    for (pair in query.split('&')) {
      val idx = pair.indexOf('=')
      if (idx > 0 && pair.substring(0, idx) == key) {
        return runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()
      }
    }
    return null
  }

  fun buildPortalHtml(
    media: List<MediaAsset>,
    projectsCount: Int,
    downloads: List<DownloadRecordEntity>,
    token: String,
  ): String {
    val safeToken = escapeHtml(token)
    val mediaRows =
      if (media.isEmpty()) {
        "<p style='color:#94a3b8'>لا توجد فيديوهات مفهرسة على الهاتف حالياً.</p>"
      } else {
        media.joinToString("\n") { item ->
          """
          <div class='card'>
            <div class='row'>
              <div>
                <strong>${escapeHtml(item.displayName)}</strong>
                <div class='meta'>${item.resolutionLabel} · ${Formatters.formatBytes(item.sizeBytes)} · ${Formatters.formatDuration(item.durationMs)}</div>
              </div>
              <a class='btn' href='/media/${item.id}?token=$safeToken' download='${escapeHtml(item.displayName)}'>تنزيل</a>
            </div>
            <video controls preload='none' src='/media/${item.id}?token=$safeToken'></video>
          </div>
          """.trimIndent()
        }
      }

    val queueRows =
      if (downloads.isEmpty()) {
        "<p style='color:#94a3b8'>طابور التنزيلات عن بُعد فارغ.</p>"
      } else {
        downloads.take(10).joinToString("\n") { dl ->
          "<div class='qitem'><span>${escapeHtml(dl.title)} (${escapeHtml(dl.qualityLabel)})</span><span class='badge'>${escapeHtml(dl.status)}</span></div>"
        }
      }

    return """
      <!doctype html>
      <html lang="ar" dir="rtl">
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width,initial-scale=1" />
        <title>بوابة فيديوهاتك اللاسلكية</title>
        <style>
          body{font-family:system-ui,-apple-system,sans-serif;background:#090d16;color:#f1f5f9;margin:0;padding:24px;}
          .wrap{max-width:920px;margin:0 auto;display:grid;gap:18px;}
          .hero{background:#111827;border:1px solid #2b3954;border-radius:16px;padding:20px;}
          h1{margin:0 0 6px;color:#e5b95c;font-size:24px;}
          .card{background:#172033;border:1px solid #2b3954;border-radius:14px;padding:16px;margin-bottom:10px;}
          .row{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:10px;}
          .meta{color:#94a3b8;font-size:13px;direction:ltr;unicode-bidi:isolate;text-align:right;}
          video{width:100%;max-height:280px;border-radius:10px;background:#000;}
          .btn{background:#e5b95c;color:#1d1500;padding:8px 16px;border-radius:10px;text-decoration:none;font-weight:700;border:none;cursor:pointer;}
          input,select{width:100%;box-sizing:border-box;padding:10px;border-radius:10px;border:1px solid #2b3954;background:#090d16;color:#fff;margin-bottom:10px;}
          .qitem{display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid #233048;}
          .badge{background:#0e344a;color:#38bdf8;padding:3px 10px;border-radius:999px;font-size:12px;}
        </style>
      </head>
      <body>
        <div class="wrap">
          <div class="hero">
            <h1>بوابة فيديوهاتك عبر Wi-Fi</h1>
            <p>مشاركة وتنزيل الفيديوهات (${media.size})، المشاريع ($projectsCount)، والتحكم بطابور التحميل عن بُعد.</p>
          </div>
          <div class="card">
            <h3>رفع فيديو من الكمبيوتر إلى الهاتف</h3>
            <input type="file" id="upFile" accept="video/*" />
            <button class="btn" onclick="uploadVideo()">بدء الرفع اللاسلكي</button>
            <p id="upStatus"></p>
          </div>
          <div class="card">
            <h3>إرسال رابط تحميل عن بُعد إلى الهاتف (Remote Download Queue)</h3>
            <input type="url" id="dlUrl" placeholder="https://example.com/video.mp4" dir="ltr" />
            <input type="text" id="dlTitle" placeholder="عنوان الفيديو (اختياري)" />
            <select id="dlQuality"><option value="1080p">1080p</option><option value="4K">4K</option><option value="720p">720p</option></select>
            <button class="btn" onclick="queueDownload()">إرسال لطابور الهاتف</button>
            <p id="dlStatus"></p>
            <div style="margin-top:12px;">$queueRows</div>
          </div>
          <div>
            <h3>الفيديوهات المتاحة على الهاتف</h3>
            $mediaRows
          </div>
        </div>
        <script>
          const portalToken = ${JSONObject.quote(token)};
          async function uploadVideo() {
            const f = document.getElementById('upFile').files[0];
            if (!f) { alert('اختر ملف فيديو أولاً'); return; }
            const st = document.getElementById('upStatus');
            st.textContent = 'جارٍ الرفع...';
            const res = await fetch('/upload?name=' + encodeURIComponent(f.name) + '&token=' + encodeURIComponent(portalToken), { method: 'POST', body: f });
            st.textContent = res.ok ? 'تم الرفع وفهرسة الفيديو على الهاتف!' : 'فشل الرفع';
            if (res.ok) setTimeout(() => location.reload(), 900);
          }
          async function queueDownload() {
            const url = document.getElementById('dlUrl').value.trim();
            const title = document.getElementById('dlTitle').value.trim();
            const quality = document.getElementById('dlQuality').value;
            const st = document.getElementById('dlStatus');
            const res = await fetch('/api/queue-download?token=' + encodeURIComponent(portalToken), {
              method: 'POST',
              headers: {'Content-Type': 'application/json'},
              body: JSON.stringify({ url, title, quality })
            });
            st.textContent = res.ok ? 'تمت إضافة الرابط لطابور الهاتف!' : 'تحقق من صحة الرابط';
            if (res.ok) setTimeout(() => location.reload(), 800);
          }
        </script>
      </body>
      </html>
    """.trimIndent()
  }

  private fun escapeHtml(text: String): String =
    text
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#39;")
}

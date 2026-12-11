package com.example

import com.example.download.AdAndSnifferInterceptor
import com.example.download.DashLocalMuxerEngine
import com.example.download.DownloadNetworkClientFactory
import com.example.download.HlsM3u8Downloader
import com.example.download.VttToSrtConverter
import com.example.download.YoutubeDlExtractorService
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase3Test {

  @Test
  fun `vtt to srt converter cleans headers tags and rolling duplicates`() {
    val vtt =
      """
      WEBVTT
      Kind: captions
      Language: ar

      00:01.200 --> 00:03.500 align:start position:0%
      <c>مرحباً بكم في فيديوهاتك</c>

      00:03.500 --> 00:06.000
      <b>مرحباً بكم في فيديوهاتك</b>

      00:06.500 --> 00:09.125
      شرح <00:07.000><c>تنزيل الفيديوهات</c>
      """.trimIndent()

    val srt = VttToSrtConverter.convert(vtt)
    assertFalse(srt.contains("WEBVTT"))
    assertFalse(srt.contains("<c>"))
    assertTrue(srt.contains("00:00:01,200 --> 00:00:06,000"))
    assertTrue(srt.contains("00:00:06,500 --> 00:00:09,125"))
    assertTrue(srt.contains("شرح تنزيل الفيديوهات"))
  }

  @Test
  fun `hls parser and aes-128 decryptor handle encrypted playlists`() {
    val mediaM3u8 =
      """
      #EXTM3U
      #EXT-X-VERSION:3
      #EXT-X-MEDIA-SEQUENCE:10
      #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/key.bin"
      #EXTINF:4.0,
      seg1.ts
      #EXTINF:4.0,
      seg2.ts
      """.trimIndent()

    val parsed = HlsM3u8Downloader.parseM3u8("https://cdn.example.com/live/index.m3u8", mediaM3u8)
    assertFalse(parsed.isMaster)
    assertEquals(2, parsed.segments.size)
    assertEquals("https://cdn.example.com/live/seg1.ts", parsed.segments[0].url)
    assertEquals(10L, parsed.segments[0].mediaSequence)
    assertEquals("https://cdn.example.com/key.bin", parsed.segments[0].keyUri)

    val plain = "videhatak-hls-aes128-segment-payload".toByteArray()
    val key = ByteArray(16) { (it + 1).toByte() }
    val iv = ByteArray(16).apply { this[15] = 10 }
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    val encrypted = cipher.doFinal(plain)

    val decrypted = HlsM3u8Downloader.decryptAes128Segment(encrypted, key, mediaSequence = 10L)
    assertArrayEquals(plain, decrypted)
  }

  @Test
  fun `ad blocker and sniffer classify media streams properly`() {
    assertTrue(AdAndSnifferInterceptor.isBlockedAdOrTracker("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
    assertTrue(AdAndSnifferInterceptor.isBlockedAdOrTracker("https://ads.example.com/banner.js"))
    assertFalse(AdAndSnifferInterceptor.isBlockedAdOrTracker("https://cdn.example.com/video/stream.m3u8"))

    assertEquals("M3U8", AdAndSnifferInterceptor.classifySniffedMediaUrl("https://cdn.example.com/live/master.m3u8?token=abc"))
    assertEquals("MPD", AdAndSnifferInterceptor.classifySniffedMediaUrl("https://cdn.example.com/dash/manifest.mpd"))
    assertEquals("MP4", AdAndSnifferInterceptor.classifySniffedMediaUrl("https://cdn.example.com/clip.mp4"))
  }

  @Test
  fun `description link extractor and batch txt parser extract clean unique urls`() {
    val description =
      """
      روابط الحلقة:
      https://example.com/resource1، ورابط آخر (https://example.com/resource2).
      مكرر https://example.com/resource1
      """.trimIndent()
    val links = DownloadNetworkClientFactory.extractLinksFromDescription(description)
    assertEquals(listOf("https://example.com/resource1", "https://example.com/resource2"), links)

    val batchTxt =
      """
      # تعليق
      https://video.example.com/v1.mp4
      المقطع الثاني https://video.example.com/v2.mp4
      """.trimIndent()
    val batch = DownloadNetworkClientFactory.parseBatchUrlsFromText(batchTxt)
    assertEquals(2, batch.size)
  }

  @Test
  fun `filename template formats series numbering cleanly`() {
    val fileName =
      DashLocalMuxerEngine.formatOutputFilename(
        template = "{index} - {title} [{quality}]",
        title = "درس المونتاج الأول",
        quality = "1080p",
        ext = "mp4",
        seriesIndex = 3,
      )
    assertEquals("03 - درس المونتاج الأول [1080p].mp4", fileName)
  }

  @Test
  fun `ytdlp json parser detects editor ready formats chapters subtitles and description links`() {
    val rawJson =
      """
      {
        "title": "مراجعة كاميرا",
        "uploader": "أحمد تك",
        "duration": 125,
        "description": "شاهد أيضا https://example.com/gear",
        "formats": [
          {
            "format_id": "137+140",
            "ext": "mp4",
            "vcodec": "avc1.640028",
            "acodec": "mp4a.40.2",
            "height": 1080,
            "filesize": 25000000
          },
          {
            "format_id": "248",
            "ext": "webm",
            "vcodec": "vp9",
            "acodec": "none",
            "height": 1080
          }
        ],
        "chapters": [
          {"title": "المقدمة", "start_time": 0.0, "end_time": 35.0}
        ],
        "subtitles": {
          "ar": [{"ext": "vtt", "url": "https://example.com/ar.vtt"}]
        }
      }
      """.trimIndent()

    val details =
      YoutubeDlExtractorService.parseYtdlpJson(
        "https://bit.ly/demo",
        "https://example.com/watch?v=1",
        rawJson,
      )
    assertEquals("مراجعة كاميرا", details.title)
    assertEquals(1, details.chapters.size)
    assertEquals("00:00-00:35", details.chapters[0].rangeSpec)
    assertEquals(1, details.subtitleTracks.size)
    assertEquals(listOf("https://example.com/gear"), details.descriptionLinks)
    assertTrue(details.formats.first().isEditorReady)
  }
}

package com.example

import com.example.download.HlsM3u8Downloader
import com.example.download.VttToSrtConverter
import com.example.editor.ColorLabEngine
import com.example.editor.SubtitleEditorEngine
import com.example.editor.VideoChapter
import com.example.player.SubtitleParserAndStudyEngine
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * المرحلة (12/14): اختبارات الألوان، قارئات الترجمة والـ M3U8، وملفات الـ LUT والفصول.
 */
class VidehatakPhase12ColorAndParsersTest {

  private fun argb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

  // ---------------------------------------------------------------------------
  // 8. Reinhard Color Match
  // ---------------------------------------------------------------------------

  @Test
  fun reinhardColorMatchShiftsToneContrastAndHandlesIdenticalOrEmptyInputs() {
    val coolDark = IntArray(40) { i -> argb(30 + (i % 5) * 4, 60 + (i % 5) * 3, 130 + (i % 5) * 4) }
    val warmBright = IntArray(40) { i -> argb(210 + (i % 5) * 8, 175 + (i % 5) * 6, 80 + (i % 5) * 4) }

    val matched = ColorLabEngine.computeReinhardColorMatch(coolDark, warmBright)
    assertTrue("Brightness should increase (${matched.brightness})", matched.brightness > 0.15f)
    assertTrue("Temperature should warm up (${matched.temperature})", matched.temperature > 0.30f)
    assertTrue("Red WB gain should exceed blue WB gain", matched.wbGainR > matched.wbGainB)

    val variedSource = IntArray(40) { i ->
      val v = 30 + (i * 5)
      argb(v, (v + 15).coerceAtMost(255), (v + 30).coerceAtMost(255))
    }
    val selfMatched = ColorLabEngine.computeReinhardColorMatch(variedSource, variedSource)
    assertEquals(0f, selfMatched.brightness, 0.001f)
    assertEquals(0f, selfMatched.temperature, 0.001f)
    assertEquals(0f, selfMatched.tint, 0.001f)
    assertEquals(1f, selfMatched.contrast, 0.001f)

    val emptyFallback = ColorLabEngine.computeReinhardColorMatch(IntArray(0), warmBright)
    assertTrue(emptyFallback.isDefault)
  }

  // ---------------------------------------------------------------------------
  // 9. White Balance Multipliers
  // ---------------------------------------------------------------------------

  @Test
  fun whiteBalanceNeutralizesWarmCoolGreenCastsAndClampsPureBlack() {
    val warmCast = ColorLabEngine.computeWhiteBalanceFromPixel(argb(230, 170, 90))
    assertTrue(warmCast.wbGainB > warmCast.wbGainR)

    val coolCast = ColorLabEngine.computeWhiteBalanceFromPixel(argb(90, 160, 235))
    assertTrue(coolCast.wbGainR > coolCast.wbGainB)

    val neutral = ColorLabEngine.computeWhiteBalanceFromPixel(argb(140, 140, 140))
    assertEquals(1f, neutral.wbGainR, 0.01f)
    assertEquals(1f, neutral.wbGainG, 0.01f)
    assertEquals(1f, neutral.wbGainB, 0.01f)

    val pureBlack = ColorLabEngine.computeWhiteBalanceFromPixel(argb(0, 0, 0))
    assertEquals(1f, pureBlack.wbGainR, 0.01f)
    assertTrue(pureBlack.wbGainR.isFinite() && pureBlack.wbGainG.isFinite() && pureBlack.wbGainB.isFinite())
  }

  // ---------------------------------------------------------------------------
  // 10. .srt Parser, Auto-Break, Overlap Fixer & Study Search
  // ---------------------------------------------------------------------------

  @Test
  fun srtParserAutoBreakOverlapFixerAndStudySyncHandleComplexAndMalformedInputs() {
    assertTrue(SubtitleParserAndStudyEngine.parse("").isEmpty())
    assertTrue(SubtitleParserAndStudyEngine.parse("invalid\nno timestamps here").isEmpty())

    val rawSrt =
      """
      1
      00:00:05,000 --> 00:00:07,000
      جملة ثانية متأخرة ولكن مكتوبة أولاً

      2
      00:00:01,000 --> 00:00:06,200
      هذه ترجمة عربية طويلة جداً تحتاج إلى تقسيم تلقائي متوازن إلى عدة مقاطع متتابعة لكي لا تتجاوز العرض المسموح على الشاشة

      3
      00:00:08,500 --> 00:00:07,000
      توقيت معكوس يجب تجاهله
      """.trimIndent()

    val parsed = SubtitleParserAndStudyEngine.parse(rawSrt)
    assertEquals("Reversed end<start cue should be dropped", 2, parsed.size)
    assertTrue("Parser sorts cues chronologically", parsed[0].startMs < parsed[1].startMs)

    val imported = SubtitleEditorEngine.importFromSrtText(rawSrt)
    val fixed = SubtitleEditorEngine.fixOverlappingCues(imported, minGapMs = 100L)
    assertTrue("No cue overlap allowed after fix", fixed[1].startMs >= fixed[0].endMs + 100L)

    val broken = SubtitleEditorEngine.autoBreakLongLines(fixed, maxCharsPerLine = 24)
    assertTrue("Long cue should split into multiple sub-cues", broken.size >= 3)
    assertTrue("Each sub-cue line should stay readable", broken.all { cue -> cue.text.lines().size <= 2 })

    val exported = SubtitleEditorEngine.exportToSrtText(broken)
    val roundTrip = SubtitleEditorEngine.importFromSrtText(exported)
    assertEquals(broken.size, roundTrip.size)
    assertEquals("", SubtitleEditorEngine.exportToSrtText(emptyList()))

    val studyCues = SubtitleParserAndStudyEngine.parse(exported)
    val firstCue = studyCues.first()
    val hitWithOffset = SubtitleParserAndStudyEngine.findActiveCue(studyCues, firstCue.startMs + 600L, syncOffsetMs = 500L)
    assertNotNull(hitWithOffset)
    assertTrue(SubtitleParserAndStudyEngine.searchCues(studyCues, "تقسيم").isNotEmpty())
  }

  // ---------------------------------------------------------------------------
  // 11. .vtt Converter
  // ---------------------------------------------------------------------------

  @Test
  fun vttConverterNormalizesTimestampsStripsTagsDeduplicatesAndHandlesBlankInput() {
    assertEquals("", VttToSrtConverter.convert(""))
    assertEquals("", VttToSrtConverter.convert("WEBVTT\n\nNOTE comment only\n"))

    val rawVtt =
      """
      WEBVTT
      Kind: captions

      NOTE ignored note block

      00:01.250 --> 00:03.000 align:center
      <c.colorE5E5E5>مرحباً بكم</c>

      00:03.000 --> 00:05.500
      <i>مرحباً بكم</i>

      01:02:03.400 --> 01:02:06.800
      <v Speaker>الدرس الأول</v>
      """.trimIndent()

    val srt = VttToSrtConverter.convert(rawVtt)
    assertFalse(srt.contains("WEBVTT"))
    assertFalse(srt.contains("NOTE"))
    assertFalse(srt.contains("<c"))
    assertFalse(srt.contains("<v"))
    assertTrue("Adjacent identical cues merge endMs", srt.contains("00:00:01,250 --> 00:00:05,500"))
    assertTrue("HH:MM:SS.mmm preserves hours", srt.contains("01:02:03,400 --> 01:02:06,800"))
    assertTrue(srt.contains("الدرس الأول"))
  }

  // ---------------------------------------------------------------------------
  // 12. M3U8 Parser & AES-128 Decryptor
  // ---------------------------------------------------------------------------

  @Test
  fun m3u8ParserAndAes128DecryptorHandleMasterMediaAndBothIvModes() {
    val masterM3u8 =
      """
      #EXTM3U
      #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
      low/prog.m3u8
      #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080
      https://cdn.example.com/high/prog.m3u8
      """.trimIndent()

    val master = HlsM3u8Downloader.parseM3u8("https://cdn.example.com/video/master.m3u8", masterM3u8)
    assertTrue(master.isMaster)
    assertEquals(2, master.variants.size)
    assertEquals("https://cdn.example.com/high/prog.m3u8", master.variants.first().url)
    assertEquals("https://cdn.example.com/video/low/prog.m3u8", master.variants.last().url)

    val explicitIvHex = "0x00112233445566778899AABBCCDDEEFF"
    val mediaM3u8 =
      """
      #EXTM3U
      #EXT-X-MEDIA-SEQUENCE:42
      #EXT-X-KEY:METHOD=AES-128,URI="../keys/main.key",IV=$explicitIvHex
      #EXTINF:6.0,
      seg42.ts
      #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/keys/next.key"
      #EXTINF:6.0,
      seg43.ts
      """.trimIndent()

    val media = HlsM3u8Downloader.parseM3u8("https://cdn.example.com/streams/index.m3u8", mediaM3u8)
    assertFalse(media.isMaster)
    assertEquals(2, media.segments.size)
    assertEquals(42L, media.segments[0].mediaSequence)
    assertEquals("https://cdn.example.com/keys/main.key", media.segments[0].keyUri)
    assertEquals("00112233445566778899AABBCCDDEEFF", media.segments[0].ivHex)
    assertEquals(43L, media.segments[1].mediaSequence)
    assertNull(media.segments[1].ivHex)

    val key = ByteArray(16) { (it * 7 + 3).toByte() }
    val plain = "TS-PACKET-DATA-VIDEHATAK-1234567890".toByteArray()

    val explicitIvBytes =
      byteArrayOf(
        0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77,
        0x88.toByte(), 0x99.toByte(), 0xAA.toByte(), 0xBB.toByte(),
        0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte(),
      )
    val c1 = Cipher.getInstance("AES/CBC/PKCS5Padding")
    c1.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(explicitIvBytes))
    val dec1 = HlsM3u8Downloader.decryptAes128Segment(c1.doFinal(plain), key, mediaSequence = 42L, explicitIvHex = explicitIvHex)
    assertArrayEquals(plain, dec1)

    val seqIv = ByteArray(16)
    ByteBuffer.wrap(seqIv, 8, 8).putLong(43L)
    val c2 = Cipher.getInstance("AES/CBC/PKCS5Padding")
    c2.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(seqIv))
    val dec2 = HlsM3u8Downloader.decryptAes128Segment(c2.doFinal(plain), key, mediaSequence = 43L, explicitIvHex = null)
    assertArrayEquals(plain, dec2)
  }

  // ---------------------------------------------------------------------------
  // 13. .cube 3D LUT Parser & Built-in LUTs
  // ---------------------------------------------------------------------------

  @Test
  fun cubeLutParserRespectsRFastestOrderingDomainScalingAndRejectsInvalidFiles() {
    val cubeText =
      """
      # Comment line
      TITLE "Custom Domain Test"
      LUT_3D_SIZE 2
      DOMAIN_MIN 0.0 0.0 0.0
      DOMAIN_MAX 2.0 2.0 2.0
      0.0 0.0 0.0
      2.0 0.0 0.0
      0.0 2.0 0.0
      2.0 2.0 0.0
      0.0 0.0 2.0
      2.0 0.0 2.0
      0.0 2.0 2.0
      2.0 2.0 2.0
      """.trimIndent()

    val parsed = ColorLabEngine.parseCubeLut(cubeText)
    assertNotNull(parsed)
    assertEquals("Custom Domain Test", parsed!!.title)
    assertEquals(2, parsed.size)
    assertEquals(argb(255, 0, 0), parsed.cubeRgbInts[1][0][0])
    assertEquals(argb(0, 255, 0), parsed.cubeRgbInts[0][1][0])
    assertEquals(argb(0, 0, 255), parsed.cubeRgbInts[0][0][1])
    assertEquals(argb(255, 255, 255), parsed.cubeRgbInts[1][1][1])

    assertNull(ColorLabEngine.parseCubeLut("LUT_3D_SIZE 1\n0 0 0\n"))
    assertNull(ColorLabEngine.parseCubeLut("LUT_3D_SIZE 3\n0 0 0\n1 1 1\n"))
    assertNull(ColorLabEngine.parseCubeLut(""))

    for (preset in ColorLabEngine.builtInLutPresets) {
      val arr = ColorLabEngine.buildBuiltInCubeArray(preset.id, size = 9)
      assertEquals(9, arr.size)
      assertEquals(0xFF, (arr[4][4][4] ushr 24) and 0xFF)
    }
  }

  // ---------------------------------------------------------------------------
  // 14. YouTube Chapters Formatter
  // ---------------------------------------------------------------------------

  @Test
  fun youtubeChaptersFormatterSortsHandlesHourMarksBlankTitlesAndEmptyLists() {
    assertEquals("", SubtitleEditorEngine.formatYouTubeChapters(emptyList()))

    val chapters =
      listOf(
        VideoChapter("c3", 3_605_000L, "التصدير النهائي"),
        VideoChapter("c1", -500L, ""),
        VideoChapter("c2", 125_000L, "  مختبر الألوان  "),
      )
    val lines = SubtitleEditorEngine.formatYouTubeChapters(chapters).lines()
    assertEquals(3, lines.size)
    assertEquals("00:00 فصل", lines[0])
    assertEquals("02:05 مختبر الألوان", lines[1])
    assertEquals("1:00:05 التصدير النهائي", lines[2])
  }
}

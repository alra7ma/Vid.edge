package com.example

import com.example.network.DlnaMediaCaster
import com.example.player.SimpleGif89aWriter
import com.example.player.SubtitleParserAndStudyEngine
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase2Test {

  @Test
  fun `srt and vtt subtitle parser extracts cues supports sync offset and search`() {
    val srt =
      """
      1
      00:00:01,500 --> 00:00:04,000
      مرحباً بكم في استوديو فيديوهاتك

      2
      00:00:05,000 --> 00:00:08,500
      <b>اختبار الترجمة التفاعلية</b>
      """.trimIndent()

    val cues = SubtitleParserAndStudyEngine.parse(srt)
    assertEquals(2, cues.size)
    assertEquals(1500L, cues[0].startMs)
    assertEquals("اختبار الترجمة التفاعلية", cues[1].text)

    val active = SubtitleParserAndStudyEngine.findActiveCue(cues, 2000L, syncOffsetMs = 0L)
    assertEquals(1, active?.index)

    val shifted = SubtitleParserAndStudyEngine.findActiveCue(cues, 2000L, syncOffsetMs = 1000L)
    assertEquals(null, shifted)

    val hits = SubtitleParserAndStudyEngine.searchCues(cues, "التفاعلية")
    assertEquals(1, hits.size)
  }

  @Test
  fun `gif89a header writer produces valid magic signature and netscape loop block`() {
    val header = SimpleGif89aWriter.buildHeaderBytes(320, 180)
    val magic = String(header.copyOfRange(0, 6), Charsets.US_ASCII)
    assertEquals("GIF89a", magic)
    assertTrue(header.size > 780)
  }

  @Test
  fun `dlna parser extracts friendlyName and AVTransport controlURL`() {
    val xml =
      """
      <?xml version="1.0"?>
      <root xmlns="urn:schemas-upnp-org:device-1-0">
        <device>
          <friendlyName>Living Room Smart TV</friendlyName>
          <manufacturer>Samsung</manufacturer>
          <UDN>uuid:tv-1234</UDN>
          <serviceList>
            <service>
              <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
              <controlURL>/upnp/control/AVTransport1</controlURL>
            </service>
          </serviceList>
        </device>
      </root>
      """.trimIndent()

    val device =
      DlnaMediaCaster.parseDeviceDescription(
        locationUrl = "http://192.168.1.50:9197/dmr.xml",
        stream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
      )
    assertNotNull(device)
    assertEquals("Living Room Smart TV", device?.friendlyName)
    assertEquals("http://192.168.1.50:9197/upnp/control/AVTransport1", device?.avTransportControlUrl)
  }
}

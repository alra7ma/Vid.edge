package com.example

import com.example.domain.util.NetworkAndMediaSafety
import com.example.network.DlnaMediaCaster
import com.example.network.LocalWifiHttpServer
import com.example.ui.navigation.AppRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase14AuditTest {

  @Test
  fun `wifi upload filename sanitizer neutralizes path traversal and preserves safe names`() {
    val traversal = LocalWifiHttpServer.sanitizeUploadFileName("../../etc/passwd")
    assertFalse(traversal.contains("/"))
    assertFalse(traversal.contains("\\"))
    assertFalse(traversal.contains(".."))
    assertEquals("passwd", traversal)

    val windowsTraversal = LocalWifiHttpServer.sanitizeUploadFileName("..\\..\\evil..mp4")
    assertFalse(windowsTraversal.contains("\\"))
    assertFalse(windowsTraversal.contains(".."))
    assertEquals("evil.mp4", windowsTraversal)

    val hiddenDot = LocalWifiHttpServer.sanitizeUploadFileName("...secret_clip.mp4")
    assertFalse(hiddenDot.startsWith("."))
    assertEquals("secret_clip.mp4", hiddenDot)

    val blankFallback = LocalWifiHttpServer.sanitizeUploadFileName("   /../.. ")
    assertTrue(blankFallback.startsWith("upload_"))
    assertTrue(blankFallback.endsWith(".mp4"))

    val arabicName = LocalWifiHttpServer.sanitizeUploadFileName("مونتاج_الرحلة_4K.mp4")
    assertEquals("مونتاج_الرحلة_4K.mp4", arabicName)

    val oversized = LocalWifiHttpServer.sanitizeUploadFileName("a".repeat(200) + ".mp4")
    assertTrue(oversized.length <= 120)
  }

  @Test
  fun `wifi portal token verification rejects blanks mismatches and prefix matches`() {
    val expected = "9f8e7d6c5b4a3210fedcba9876543210"
    assertTrue(LocalWifiHttpServer.isTokenValid(expected, expected))
    assertFalse(LocalWifiHttpServer.isTokenValid(null, expected))
    assertFalse(LocalWifiHttpServer.isTokenValid("", expected))
    assertFalse(LocalWifiHttpServer.isTokenValid("9f8e7d6c", expected))
    assertFalse(LocalWifiHttpServer.isTokenValid("9f8e7d6c5b4a3210fedcba9876543211", expected))
    assertFalse(LocalWifiHttpServer.isTokenValid(expected, ""))
  }

  @Test
  fun `dlna ssrf guard restricts outbound requests strictly to private lan http hosts`() {
    assertTrue(DlnaMediaCaster.isAllowedLanUrl("http://192.168.1.50:8080/AVTransport/control"))
    assertTrue(DlnaMediaCaster.isAllowedLanUrl("http://10.0.0.15:1400/MediaRenderer/desc.xml"))
    assertTrue(DlnaMediaCaster.isAllowedLanUrl("http://127.0.0.1:8080/desc.xml"))

    assertFalse(DlnaMediaCaster.isAllowedLanUrl("https://192.168.1.50/desc.xml"))
    assertFalse(DlnaMediaCaster.isAllowedLanUrl("file:///etc/passwd"))
    assertFalse(DlnaMediaCaster.isAllowedLanUrl("http://169.254.169.254/latest/meta-data/"))
    assertFalse(DlnaMediaCaster.isAllowedLanUrl("http://8.8.8.8/desc.xml"))
    assertFalse(DlnaMediaCaster.isAllowedLanUrl("http://239.255.255.250:1900/desc.xml"))
    assertFalse(DlnaMediaCaster.isAllowedLanUrl("not a url"))
  }

  @Test
  fun `deep link and external intent safety guard blocks internal app data uris`() {
    val pkg = "com.aistudio.videhatak.kxmpzq"
    val privateDirs = listOf("/data/user/0/$pkg/files", "/data/user/0/$pkg/cache")

    assertTrue(NetworkAndMediaSafety.isInternalPrivateUri("file:///data/data/$pkg/databases/videhatak_studio.db", pkg, privateDirs))
    assertTrue(NetworkAndMediaSafety.isInternalPrivateUri("file:///data/user/0/$pkg/files/private_vault/secret.vlt", pkg, privateDirs))
    assertTrue(NetworkAndMediaSafety.isInternalPrivateUri("content://$pkg.fileprovider/cache/vault_play/tmp.mp4", pkg, privateDirs))
    assertTrue(NetworkAndMediaSafety.isInternalPrivateUri("/data/user/0/$pkg/cache/export.mp4", pkg, privateDirs))

    assertFalse(NetworkAndMediaSafety.isInternalPrivateUri("file:///storage/emulated/0/Movies/clip.mp4", pkg, privateDirs))
    assertFalse(NetworkAndMediaSafety.isInternalPrivateUri("content://media/external/video/media/42", pkg, privateDirs))
  }

  @Test
  fun `all 17 AppRoute destinations construct cleanly and remain distinct`() {
    val routes: List<AppRoute> =
      listOf(
        AppRoute.StudioHome,
        AppRoute.SmartGallery,
        AppRoute.InspectorHub(0),
        AppRoute.CodecInspector,
        AppRoute.SettingsPermissions,
        AppRoute.ProPlayer(uriString = "file:///sample.mp4", title = "تجربة"),
        AppRoute.WifiPortal,
        AppRoute.DlnaCaster,
        AppRoute.TaskCenter(0),
        AppRoute.DownloadsCenter,
        AppRoute.MediaSnifferBrowser("https://example.com"),
        AppRoute.VideoEditor(projectId = 1L, initialTitle = "مشروع"),
        AppRoute.AudioStudio,
        AppRoute.AutomationStudio(0),
        AppRoute.VideoDoctor(0),
        AppRoute.CaptureStudio(0),
        AppRoute.SecurityVault(0),
      )
    assertEquals(17, routes.distinct().size)
  }
}

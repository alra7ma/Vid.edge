package com.example

import com.example.network.LocalWifiHttpServer
import com.example.ui.navigation.AppRoute
import com.example.ui.navigation.VidehatakRoadmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase14AuditTest {

  @Test
  fun `roadmap contains all 14 completed phases in sequence`() {
    val phases = VidehatakRoadmap.phases
    assertEquals(14, phases.size)
    assertEquals((1..14).toList(), phases.map { it.phaseNumber })
    assertTrue(phases.all { it.isCompleted })
    assertTrue(phases.all { it.title.isNotBlank() && it.description.isNotBlank() })
  }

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
  fun `all 18 AppRoute destinations construct cleanly and remain distinct`() {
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
        AppRoute.RoadmapModulePreview(14, "الختام", "وصف"),
      )
    assertEquals(18, routes.distinct().size)
  }
}

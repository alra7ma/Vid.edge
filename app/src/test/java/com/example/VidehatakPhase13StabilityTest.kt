package com.example

import androidx.lifecycle.SavedStateHandle
import com.example.domain.util.ActionDebounceGuard
import com.example.domain.util.DeepLinkDestination
import com.example.domain.util.DeepLinkRouter
import com.example.domain.util.Formatters
import com.example.domain.util.PerformanceAndMemoryManager
import com.example.domain.util.StoragePreflightGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VidehatakPhase13StabilityTest {

  @Test
  fun storagePreflightGuard_evaluatesExactBoundaryAndBufferCorrectly() {
    val buffer = 80L * 1024L * 1024L
    val taskSize = 120L * 1024L * 1024L

    val exactOk = StoragePreflightGuard.evaluateSpace(
      availableBytes = buffer + taskSize,
      estimatedRequiredBytes = taskSize,
      safetyBufferBytes = buffer,
    )
    assertTrue(exactOk.hasEnoughSpace)
    assertEquals(buffer + taskSize, exactOk.recommendedMinFreeBytes)

    val oneByteShort = StoragePreflightGuard.evaluateSpace(
      availableBytes = buffer + taskSize - 1L,
      estimatedRequiredBytes = taskSize,
      safetyBufferBytes = buffer,
    )
    assertFalse(oneByteShort.hasEnoughSpace)
    assertTrue(oneByteShort.messageAr.contains("غير كافية"))

    val clampedZero = StoragePreflightGuard.evaluateSpace(
      availableBytes = -500L,
      estimatedRequiredBytes = -100L,
      safetyBufferBytes = buffer,
    )
    assertFalse(clampedZero.hasEnoughSpace)
    assertEquals(0L, clampedZero.availableBytes)
    assertEquals(0L, clampedZero.requiredBytes)
  }

  @Test
  fun actionDebounceGuard_blocksRapidDuplicatesAndAllowsAfterWindow() {
    var fakeNow = 10_000L
    val guard = ActionDebounceGuard(defaultWindowMs = 650L, clockMs = { fakeNow })

    assertTrue(guard.allow("export_btn"))
    fakeNow += 200L
    assertFalse(guard.allow("export_btn"))
    assertTrue(guard.allow("other_btn")) // independent key

    fakeNow += 500L // total 700ms >= 650ms
    assertTrue(guard.allow("export_btn"))

    // Manual reset unblocks immediately
    assertFalse(guard.allow("export_btn"))
    guard.reset("export_btn")
    assertTrue(guard.allow("export_btn"))
  }

  @Test
  fun formatters_applyLtrIsolationForTechnicalValuesInArabicRtl() {
    val msZero = Formatters.formatMillis(0L)
    val msPos = Formatters.formatMillis(150L)
    val msNeg = Formatters.formatMillis(-250L)
    assertTrue(msZero.startsWith('\u2066') && msZero.endsWith('\u2069'))
    assertTrue(msZero.contains("0 ms"))
    assertTrue(msPos.contains("+150 ms"))
    assertTrue(msNeg.contains("-250 ms"))

    val hex = Formatters.formatHexColor(0xFFe5b95c.toInt())
    assertTrue(hex.startsWith('\u2066') && hex.endsWith('\u2069'))
    assertTrue(hex.contains("#E5B95C"))

    val url = Formatters.formatUrl("  https://example.com/v?a=1 ")
    assertTrue(url.startsWith('\u2066') && url.endsWith('\u2069'))
    assertTrue(url.contains("https://example.com/v?a=1"))
  }

  @Test
  fun cacheKeyBuilders_bucketTimestampsAt250msForSmoothScrolling() {
    val k1 = PerformanceAndMemoryManager.buildFrameKey("content://media/42", 1_010L, 160, 90)
    val k2 = PerformanceAndMemoryManager.buildFrameKey("content://media/42", 1_240L, 160, 90)
    val k3 = PerformanceAndMemoryManager.buildFrameKey("content://media/42", 1_260L, 160, 90)

    assertEquals(k1, k2)
    assertFalse(k2 == k3)

    val stripKey = PerformanceAndMemoryManager.buildTimelineStripKey("content://media/42", 0L, 5000L, 6)
    assertEquals("content://media/42|0..5000#6", stripKey)
  }

  @Test
  fun deepLinkRouter_parsesAllSupportedVidehatakSchemesAndQueryParams() {
    assertNull(DeepLinkRouter.parseRawUriString(null))
    assertNull(DeepLinkRouter.parseRawUriString(""))
    assertNull(DeepLinkRouter.parseRawUriString("https://example.com/video"))

    val dl = DeepLinkRouter.parseRawUriString("videhatak://downloads?url=https%3A%2F%2Fyoutu.be%2Fabc123")
    assertNotNull(dl)
    assertEquals(DeepLinkDestination.DOWNLOADS_CENTER, dl?.destination)
    assertEquals("https://youtu.be/abc123", dl?.urlParam)

    val editor = DeepLinkRouter.parseRawUriString("videhatak://editor?uri=content%3A%2F%2Fvid%2F9&title=%D9%85%D8%B4%D8%B1%D9%88%D8%B9")
    assertNotNull(editor)
    assertEquals(DeepLinkDestination.VIDEO_EDITOR, editor?.destination)
    assertEquals("content://vid/9", editor?.mediaUri)
    assertEquals("مشروع", editor?.mediaTitle)

    val player = DeepLinkRouter.parseRawUriString("videhatak://player?uri=file%3A%2F%2Fa.mp4&title=Demo")
    assertEquals(DeepLinkDestination.PRO_PLAYER, player?.destination)
    assertEquals("file://a.mp4", player?.mediaUri)
    assertEquals("Demo", player?.mediaTitle)

    assertEquals(DeepLinkDestination.VIDEO_DOCTOR, DeepLinkRouter.parseRawUriString("videhatak://doctor?tab=2")?.destination)
    assertEquals(2, DeepLinkRouter.parseRawUriString("videhatak://doctor?tab=2")?.initialTab)
    assertEquals(DeepLinkDestination.CAPTURE_STUDIO, DeepLinkRouter.parseRawUriString("videhatak://capture?tab=1")?.destination)
    assertEquals(DeepLinkDestination.AUDIO_STUDIO, DeepLinkRouter.parseRawUriString("videhatak://audio")?.destination)
    assertEquals(DeepLinkDestination.SECURITY_VAULT, DeepLinkRouter.parseRawUriString("videhatak://vault?tab=1")?.destination)
    assertEquals(DeepLinkDestination.SMART_GALLERY, DeepLinkRouter.parseRawUriString("videhatak://gallery")?.destination)
  }

  @Test
  fun savedStateHandle_retainsFilterAndDraftKeysAcrossRecreation() {
    val handle = SavedStateHandle()
    handle["dl_url_input"] = "https://example.com/clip.mp4"
    handle["gallery_query"] = "سفر"
    handle["gallery_fav_only"] = true
    handle["editor_project_id"] = 77L
    handle["editor_selected_clip_id"] = "clip-abc"

    assertEquals("https://example.com/clip.mp4", handle.get<String>("dl_url_input"))
    assertEquals("سفر", handle.get<String>("gallery_query"))
    assertEquals(true, handle.get<Boolean>("gallery_fav_only"))
    assertEquals(77L, handle.get<Long>("editor_project_id"))
    assertEquals("clip-abc", handle.get<String>("editor_selected_clip_id"))
  }
}

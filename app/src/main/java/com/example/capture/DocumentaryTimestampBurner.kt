package com.example.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.R
import com.example.editor.automation.AutomationOutputStorage
import com.example.editor.automation.PersistedAutomationOutput
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Post-processes Teleprompter / Documentary recordings using Media3 Transformer:
 * - Burns live wall-clock Date/Time stamp & badge for Documentary Camera Mode
 * - Applies selected CameraColorFilter (Warm Cinema, Monochrome, Vivid, Teal-Orange)
 */
@OptIn(UnstableApi::class)
object DocumentaryTimestampBurner {

  suspend fun applyDocumentaryAndFilter(
    context: Context,
    sourceUriString: String,
    burnTimestamp: Boolean,
    documentaryBadge: String,
    colorFilter: CameraColorFilter,
    recordingStartedEpochMs: Long,
    saveFolderUriString: String?,
    onProgress: (Int, String) -> Unit,
  ): PersistedAutomationOutput? =
    withContext(Dispatchers.Main) {
      if (!burnTimestamp && colorFilter == CameraColorFilter.NONE) {
        return@withContext null
      }

      val effects = mutableListOf<Effect>()
      when (colorFilter) {
        CameraColorFilter.NONE -> Unit
        CameraColorFilter.MONOCHROME -> effects += RgbFilter.createGrayscaleFilter()
        CameraColorFilter.CINEMA_WARM ->
          effects += RgbAdjustment.Builder().setRedScale(1.12f).setGreenScale(1.03f).setBlueScale(0.86f).build()
        CameraColorFilter.VIVID_STUDIO ->
          effects += RgbAdjustment.Builder().setRedScale(1.10f).setGreenScale(1.08f).setBlueScale(1.10f).build()
        CameraColorFilter.TEAL_ORANGE ->
          effects += RgbAdjustment.Builder().setRedScale(1.14f).setGreenScale(1.01f).setBlueScale(1.09f).build()
      }

      if (burnTimestamp) {
        effects += OverlayEffect(listOf(LiveTimestampBitmapOverlay(context, recordingStartedEpochMs, documentaryBadge)))
      }

      val tempDir = File(context.cacheDir, "capture_tmp").apply { mkdirs() }
      val outFile = File(tempDir, "doc_${System.currentTimeMillis()}.mp4")
      val mediaItem = MediaItem.fromUri(sourceUriString.toUri())
      val edited =
        EditedMediaItem.Builder(mediaItem)
          .setEffects(Effects(emptyList(), effects))
          .build()

      val deferred = CompletableDeferred<Boolean>()
      val transformer =
        Transformer.Builder(context)
          .addListener(
            object : Transformer.Listener {
              override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                deferred.complete(true)
              }

              override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                deferred.complete(false)
              }
            }
          )
          .build()

      onProgress(10, "حرق طابع التوثيق والفلتر اللوني عبر Media3...")
      transformer.start(edited, outFile.absolutePath)

      val holder = ProgressHolder()
      val poller =
        launch {
          while (!deferred.isCompleted && isActive) {
            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
              onProgress(holder.progress.coerceIn(10, 96), "تجهيز فيديو التوثيق (${holder.progress}%)...")
            }
            delay(200L)
          }
        }
      val ok = deferred.await()
      poller.cancel()

      withContext(Dispatchers.IO) {
        try {
          if (!ok || !outFile.exists() || outFile.length() == 0L) return@withContext null
          onProgress(100, "تم حفظ فيديو التوثيق بنجاح")
          AutomationOutputStorage.persistVideoOutput(
            context,
            outFile,
            "Documentary_${System.currentTimeMillis()}.mp4",
            "video/mp4",
            saveFolderUriString,
          )
        } finally {
          outFile.delete()
        }
      }
    }

  private class LiveTimestampBitmapOverlay(
    private val context: Context,
    private val baseEpochMs: Long,
    private val badge: String,
  ) : BitmapOverlay() {
    private var bmp: Bitmap? = null
    private var canvas: Canvas? = null
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.ENGLISH)
    private val monoFont by lazy {
      runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull() ?: Typeface.MONOSPACE
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA080D18.toInt() }
    private val textPaint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE5B95C.toInt()
        isFakeBoldText = true
      }

    override fun configure(videoSize: Size) {
      super.configure(videoSize)
      val w = videoSize.width.coerceIn(480, 1280)
      val h = videoSize.height.coerceIn(320, 1280)
      if (bmp == null || bmp?.width != w || bmp?.height != h) {
        bmp?.recycle()
        bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { canvas = Canvas(it) }
      }
      textPaint.typeface = monoFont
      textPaint.textSize = (h * 0.036f).coerceIn(18f, 38f)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
      val b = bmp ?: Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).also {
        bmp = it; canvas = Canvas(it)
      }
      val c = canvas ?: Canvas(b)
      c.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
      val stamp = dateFmt.format(Date(baseEpochMs + (presentationTimeUs / 1000L)))
      val label = if (badge.isNotBlank()) "REC • $badge • $stamp" else "REC • $stamp"
      val tw = textPaint.measureText(label)
      val pad = 20f
      val boxH = textPaint.textSize * 1.65f
      val left = 24f
      val top = b.height - boxH - 24f
      c.drawRoundRect(RectF(left, top, left + tw + pad * 2f, top + boxH), 14f, 14f, bgPaint)
      c.drawText(label, left + pad, top + boxH * 0.68f, textPaint)
      return b
    }

    override fun release() {
      bmp?.recycle()
      bmp = null
      canvas = null
      super.release()
    }
  }
}

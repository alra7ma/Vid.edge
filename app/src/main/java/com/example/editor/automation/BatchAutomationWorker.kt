package com.example.editor.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.VidehatakApplication
import com.example.data.local.db.entity.TaskLogEntity
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Background WorkManager CoroutineWorker for Phase (8/14) Batch Processing:
 * - Batch Smart Compression (H.264 / HEVC)
 * - Multi-Aspect Batch Export (16:9 + 9:16 + 1:1)
 * - Batch Intro/Outro Stamping
 * - Multi-Mode Video Splitting
 * - Batch Lossless Fast-Start moov relocation
 */
class BatchAutomationWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  companion object {
    const val KEY_PAYLOAD_JSON = "batch_payload_json"
    const val KEY_PROGRESS = "progress_pct"
    const val KEY_STATUS_TEXT = "status_text"
    const val KEY_OUTPUT_COUNT = "output_count"
    const val CHANNEL_ID = "videhatak_batch_channel"
    const val TAG_BATCH_WORK = "videhatak_batch_automation"

    private val json = Json { ignoreUnknownKeys = true }

    fun enqueue(
      context: Context,
      payload: BatchJobPayload,
      requiresCharging: Boolean = false,
    ): UUID {
      val serialized = json.encodeToString(BatchJobPayload.serializer(), payload)
      val constraints =
        Constraints.Builder()
          .setRequiresCharging(requiresCharging)
          .build()
      val req =
        OneTimeWorkRequestBuilder<BatchAutomationWorker>()
          .setInputData(Data.Builder().putString(KEY_PAYLOAD_JSON, serialized).build())
          .setConstraints(constraints)
          .let { builder ->
            if (!requiresCharging) builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            else builder
          }
          .addTag(TAG_BATCH_WORK)
          .build()
      val uniqueName = "videhatak_batch_${payload.kind.name}_${payload.sourceUris.joinToString("|").hashCode()}"
      WorkManager.getInstance(context).enqueueUniqueWork(
        uniqueName,
        androidx.work.ExistingWorkPolicy.KEEP,
        req,
      )
      return req.id
    }
  }

  override suspend fun doWork(): Result {
    val raw = inputData.getString(KEY_PAYLOAD_JSON) ?: return Result.failure()
    val payload = runCatching { json.decodeFromString(BatchJobPayload.serializer(), raw) }.getOrNull()
      ?: return Result.failure()

    val app = applicationContext as VidehatakApplication
    val mediaDao = app.database.mediaAndSystemDao()
    val startMs = System.currentTimeMillis()

    ensureNotificationChannel()
    val notifId = (startMs % 100_000L).toInt() + 4000
    setForeground(createForegroundInfo(notifId, payload.title, 0, "جاري بدء المعالجة الجماعية..."))

    var outputsCount = 0
    var totalBytes = 0L

    val updateProgress: suspend (Int, String) -> Unit = { pct, status ->
      setProgress(
        Data.Builder()
          .putInt(KEY_PROGRESS, pct)
          .putString(KEY_STATUS_TEXT, status)
          .build()
      )
      setForeground(createForegroundInfo(notifId, payload.title, pct, status))
    }

    return try {
      when (payload.kind) {
        BatchJobKind.BATCH_COMPRESS -> {
          val total = payload.sourceUris.size.coerceAtLeast(1)
          payload.sourceUris.forEachIndexed { idx, uriStr ->
            val out =
              SmartCompressionAndPackagingEngine.compressVideo(
                context = applicationContext,
                sourceUriString = uriStr,
                config = payload.compressionConfig,
                saveFolderUriString = payload.saveFolderUri,
              ) { p, _ ->
                val overall = ((idx * 100 + p) / total).coerceIn(1, 99)
                setProgressAsync(Data.Builder().putInt(KEY_PROGRESS, overall).putString(KEY_STATUS_TEXT, "ضغط ملف ${idx + 1}/$total (${p}%)").build())
              }
            if (out != null) {
              outputsCount++
              totalBytes += out.sizeBytes
            }
          }
        }
        BatchJobKind.MULTI_ASPECT_EXPORT -> {
          val firstUri = payload.sourceUris.firstOrNull()
          if (firstUri != null) {
            val res =
              SmartCompressionAndPackagingEngine.exportMultiAspectBatch(
                context = applicationContext,
                sourceUriString = firstUri,
                titleBase = payload.title,
                ratios = payload.aspectRatios,
                saveFolderUriString = payload.saveFolderUri,
              ) { p, msg ->
                setProgressAsync(Data.Builder().putInt(KEY_PROGRESS, p).putString(KEY_STATUS_TEXT, msg).build())
              }
            outputsCount = res.size
            totalBytes = res.sumOf { it.sizeBytes }
          }
        }
        BatchJobKind.INTRO_OUTRO_STAMP -> {
          val res =
            SmartCompressionAndPackagingEngine.stampBatchIntroOutro(
              context = applicationContext,
              introUri = payload.introUri,
              outroUri = payload.outroUri,
              targetVideoUris = payload.sourceUris,
              saveFolderUriString = payload.saveFolderUri,
            ) { p, msg ->
              setProgressAsync(Data.Builder().putInt(KEY_PROGRESS, p).putString(KEY_STATUS_TEXT, msg).build())
            }
          outputsCount = res.size
          totalBytes = res.sumOf { it.sizeBytes }
        }
        BatchJobKind.BATCH_SPLIT -> {
          val firstUri = payload.sourceUris.firstOrNull()
          if (firstUri != null) {
            val res =
              SmartCompressionAndPackagingEngine.splitVideo(
                context = applicationContext,
                sourceUriString = firstUri,
                mode = payload.splitMode,
                paramValue = payload.splitParamValue,
                saveFolderUriString = payload.saveFolderUri,
              ) { p, msg ->
                setProgressAsync(Data.Builder().putInt(KEY_PROGRESS, p).putString(KEY_STATUS_TEXT, msg).build())
              }
            outputsCount = res.size
            totalBytes = res.sumOf { it.sizeBytes }
          }
        }
        BatchJobKind.LOSSLESS_FAST_START -> {
          val total = payload.sourceUris.size.coerceAtLeast(1)
          payload.sourceUris.forEachIndexed { idx, uriStr ->
            val (out, _) =
              SmartCompressionAndPackagingEngine.losslessApplyFastStart(
                context = applicationContext,
                videoUriString = uriStr,
                saveFolderUriString = payload.saveFolderUri,
              ) { p, _ ->
                val overall = ((idx * 100 + p) / total).coerceIn(1, 99)
                setProgressAsync(Data.Builder().putInt(KEY_PROGRESS, overall).putString(KEY_STATUS_TEXT, "تهيئة Fast-Start (${idx + 1}/$total)").build())
              }
            if (out != null) {
              outputsCount++
              totalBytes += out.sizeBytes
            }
          }
        }
      }

      updateProgress(100, "اكتملت المعالجة ($outputsCount ملفات)")
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "BATCH_WORKMANAGER",
          title = payload.title,
          details = "${payload.kind.labelAr}: تم إنتاج $outputsCount ملف بنجاح",
          status = if (outputsCount > 0) "SUCCESS" else "FAILED",
          bytesProcessed = totalBytes,
          durationMs = System.currentTimeMillis() - startMs,
        )
      )

      if (outputsCount > 0) {
        Result.success(
          Data.Builder()
            .putInt(KEY_PROGRESS, 100)
            .putInt(KEY_OUTPUT_COUNT, outputsCount)
            .putString(KEY_STATUS_TEXT, "تم إنتاج $outputsCount ملفات")
            .build()
        )
      } else {
        Result.failure()
      }
    } catch (e: Exception) {
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "BATCH_WORKMANAGER",
          title = payload.title,
          details = "فشلت المهمة: ${e.message ?: "خطأ غير متوقع"}",
          status = "FAILED",
          durationMs = System.currentTimeMillis() - startMs,
        )
      )
      Result.failure()
    }
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = applicationContext.getSystemService(NotificationManager::class.java)
      if (nm.getNotificationChannel(CHANNEL_ID) == null) {
        nm.createNotificationChannel(
          NotificationChannel(CHANNEL_ID, "المعالجة الجماعية والأتمتة", NotificationManager.IMPORTANCE_LOW)
        )
      }
    }
  }

  private fun createForegroundInfo(
    notificationId: Int,
    title: String,
    progressPct: Int,
    statusText: String,
  ): ForegroundInfo {
    val notif =
      NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(title)
        .setContentText(statusText)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(100, progressPct.coerceIn(0, 100), progressPct <= 0)
        .build()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(notificationId, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    } else {
      ForegroundInfo(notificationId, notif)
    }
  }
}

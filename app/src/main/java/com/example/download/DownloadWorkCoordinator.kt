package com.example.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.example.VidehatakApplication
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.domain.model.AppSettings
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Coordinates WorkManager download scheduling, Wi-Fi-only constraints, scheduled start delay,
 * cancellation, and automated local playlist/channel checks.
 */
object DownloadWorkCoordinator {

  fun enqueueDownload(
    context: Context,
    recordId: Long,
    settings: AppSettings,
    forceAllowDuplicate: Boolean = false,
  ): UUID {
    val networkType =
      if (settings.wifiOnlyDownloads) NetworkType.UNMETERED else NetworkType.CONNECTED

    val constraints = Constraints.Builder().setRequiredNetworkType(networkType).build()

    val builder =
      OneTimeWorkRequestBuilder<DownloadWorker>()
        .setConstraints(constraints)
        .setInputData(
          Data.Builder()
            .putLong(DownloadWorker.KEY_RECORD_ID, recordId)
            .putBoolean(DownloadWorker.KEY_FORCE_ALLOW_DUPLICATE, forceAllowDuplicate)
            .build()
        )
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
        .addTag("videhatak_download_$recordId")

    if (settings.scheduledDownloadEnabled) {
      val delayMs = computeDelayToScheduleMs(settings.scheduledHour, settings.scheduledMinute)
      if (delayMs > 60_000L) {
        builder.setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
      } else {
        builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
      }
    } else {
      builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
    }

    val req = builder.build()
    WorkManager.getInstance(context).enqueueUniqueWork(
      "videhatak_dl_rec_$recordId",
      ExistingWorkPolicy.KEEP,
      req,
    )
    return req.id
  }

  fun cancelDownload(context: Context, record: DownloadRecordEntity) {
    YoutubeDlExtractorService.cancelProcess("dl_proc_${record.id}")
    if (record.workRequestId.isNotBlank()) {
      runCatching {
        WorkManager.getInstance(context).cancelWorkById(UUID.fromString(record.workRequestId))
      }
    }
    WorkManager.getInstance(context).cancelAllWorkByTag("videhatak_download_${record.id}")
  }

  fun computeDelayToScheduleMs(targetHour: Int, targetMinute: Int): Long {
    val now = Calendar.getInstance()
    val target =
      Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, targetHour.coerceIn(0, 23))
        set(Calendar.MINUTE, targetMinute.coerceIn(0, 59))
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
      }
    return (target.timeInMillis - now.timeInMillis).coerceAtLeast(0L)
  }

  suspend fun checkSubscriptionForNewVideos(
    context: Context,
    sub: PlaylistSubscriptionEntity,
    settings: AppSettings,
  ): Int {
    val app = context.applicationContext as VidehatakApplication
    val studioDao = app.database.studioDao()
    val config = DownloadNetworkConfig.fromSettings(settings)
    val details = YoutubeDlExtractorService.fetchMediaDetails(context, sub.playlistUrl, config)
    if (details.playlistEntries.isEmpty()) return 0

    val knownIds =
      sub.lastKnownEntryIdsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val newEntries = details.playlistEntries.filter { it.id !in knownIds }

    var queuedCount = 0
    if (sub.autoDownload && newEntries.isNotEmpty()) {
      for (entry in newEntries.take(10)) {
        val dup = studioDao.findCompletedDuplicateDownload(entry.url, entry.url)
        if (dup == null) {
          val recId =
            studioDao.insertDownloadRecord(
              DownloadRecordEntity(
                sourceUrl = entry.url,
                title = entry.title,
                platform = details.platform,
                qualityLabel = sub.preferredQuality,
                format = "MP4",
                seriesIndex = entry.index,
                playlistTitle = details.playlistTitle.ifBlank { sub.title },
                status = "QUEUED",
              )
            )
          val workId = enqueueDownload(context, recId, settings)
          studioDao.updateDownloadWorkId(recId, workId.toString())
          queuedCount++
        }
      }
    }

    val updatedKnownCsv =
      (knownIds + details.playlistEntries.map { it.id }).toList().takeLast(150).joinToString(",")
    studioDao.upsertPlaylistSubscription(
      sub.copy(
        title = details.playlistTitle.ifBlank { sub.title },
        channelName = details.uploader.ifBlank { sub.channelName },
        itemCount = details.playlistEntries.size,
        lastKnownEntryIdsCsv = updatedKnownCsv,
        lastCheckedAt = System.currentTimeMillis(),
      )
    )
    return queuedCount
  }
}

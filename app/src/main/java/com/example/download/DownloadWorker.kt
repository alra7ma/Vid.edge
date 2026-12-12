package com.example.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.VidehatakApplication
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.model.AppSettings
import com.example.domain.util.Formatters
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * WorkManager CoroutineWorker driving real background downloads with a dataSync Foreground
 * Notification, concurrency semaphore, speed throttling, Byte-Range resume, DASH/HLS muxing,
 * VTT->SRT batch conversion, and SAF organized folder persistence.
 */
class DownloadWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  companion object {
    const val KEY_RECORD_ID = "download_record_id"
    const val KEY_FORCE_ALLOW_DUPLICATE = "force_duplicate"
    const val CHANNEL_ID = "videhatak_downloads_channel"

    @Volatile private var currentMaxPermits = 2
    @Volatile private var concurrencySemaphore = Semaphore(2)
    private val semLock = Any()

    fun acquireSemaphore(maxConcurrent: Int): Semaphore {
      val clamped = maxConcurrent.coerceIn(1, 4)
      synchronized(semLock) {
        if (clamped != currentMaxPermits) {
          currentMaxPermits = clamped
          concurrencySemaphore = Semaphore(clamped)
        }
        return concurrencySemaphore
      }
    }
  }

  override suspend fun doWork(): Result {
    val recordId = inputData.getLong(KEY_RECORD_ID, -1L)
    if (recordId <= 0L) return Result.failure()
    val forceDuplicate = inputData.getBoolean(KEY_FORCE_ALLOW_DUPLICATE, false)

    val app = applicationContext as VidehatakApplication
    val studioDao = app.database.studioDao()
    val mediaDao = app.database.mediaAndSystemDao()
    val settings = app.settingsRepository.settingsFlow.first()

    val record = studioDao.getDownloadById(recordId) ?: return Result.failure()
    val networkConfig = DownloadNetworkConfig.fromSettings(settings, record.customCookieHeader)
    val processId = "dl_proc_${record.id}"

    ensureNotificationChannel()
    setForeground(createForegroundInfo(record.id.toInt(), record.title, 0, "جاري تهيئة المحرك..."))

    return try {
      val sem = acquireSemaphore(settings.maxConcurrentDownloads)
      sem.withPermit {
        val expandedUrl =
          DownloadNetworkClientFactory.resolveExpandedUrl(record.sourceUrl, networkConfig)

        if (!forceDuplicate) {
          val dup = studioDao.findCompletedDuplicateDownload(record.sourceUrl, expandedUrl)
          if (dup != null && dup.id != record.id) {
            studioDao.updateDownloadRecord(
              record.copy(
                canonicalUrl = expandedUrl,
                status = "COMPLETED",
                progressPercent = 100,
                outputUri = dup.outputUri,
                outputFileName = dup.outputFileName,
                bytesDownloaded = dup.bytesDownloaded,
                totalBytes = dup.totalBytes,
                errorMessage = "تم تخطي التنزيل المكرر — الملف موجود مسبقاً (${dup.outputFileName})",
              )
            )
            mediaDao.insertTaskLog(
              TaskLogEntity(
                taskType = "DOWNLOAD",
                title = "منع تكرار التنزيل: ${record.title}",
                details = "تم العثور على نسخة مكتملة مسبقاً بنفس الرابط",
                status = "WARNING",
              )
            )
            return@withPermit Result.success()
          }
        }

        studioDao.updateDownloadRecord(
          record.copy(canonicalUrl = expandedUrl, status = "DOWNLOADING", progressPercent = 2)
        )

        val workDir =
          File(applicationContext.cacheDir, "dl_job_${record.id}_${System.currentTimeMillis()}")
            .apply { mkdirs() }
        val persistentPartDir =
          File(applicationContext.filesDir, "partial_downloads").apply { mkdirs() }

        val targetExt =
          when {
            record.isAudioOnly -> record.audioFormat.lowercase()
            else -> "mp4"
          }
        val formattedFileName =
          DashLocalMuxerEngine.formatOutputFilename(
            template = settings.filenameTemplate,
            title = record.title,
            quality = record.qualityLabel,
            ext = targetExt,
            seriesIndex = record.seriesIndex,
            uploader = record.platform,
          )
        val subfolder =
          DashLocalMuxerEngine.resolveSubfolderName(
            organizeMode = settings.organizeByFolderMode,
            platform = record.platform,
            playlistTitle = record.playlistTitle,
          )

        val lowerUrl = expandedUrl.lowercase()
        val isHlsUrl = lowerUrl.contains(".m3u8")
        val isDirectHttpFile =
          !isHlsUrl &&
            !lowerUrl.startsWith("rtsp://") &&
            record.clipRangeSpec.isBlank() &&
            !record.splitChapters &&
            !record.downloadAllSubtitles &&
            listOf(".mp4", ".m4v", ".mov", ".mkv", ".webm", ".m4a", ".mp3", ".opus")
              .any { ext -> lowerUrl.substringBefore('?').endsWith(ext) }

        val producedFiles = mutableListOf<File>()
        val producedSubtitles = mutableListOf<String>()

        when {
          isHlsUrl && record.clipRangeSpec.isBlank() && !record.isAudioOnly -> {
            setForeground(createForegroundInfo(record.id.toInt(), record.title, 5, "تنزيل بث HLS / فك AES-128..."))
            val outMp4 = File(workDir, formattedFileName)
            val ok =
              HlsM3u8Downloader.downloadHlsStreamToFile(
                playlistUrl = expandedUrl,
                workDir = workDir,
                outputMergedFile = outMp4,
                config = networkConfig,
                preferredQuality = record.qualityLabel,
              ) { pct, bytes ->
                studioDao.updateDownloadProgress(record.id, "DOWNLOADING", pct, bytes, bytes, 0L)
                setForeground(
                  createForegroundInfo(
                    record.id.toInt(),
                    record.title,
                    pct,
                    "HLS · ${Formatters.formatBytes(bytes)}",
                  )
                )
              }
            if (!ok || !outMp4.exists()) throw IllegalStateException("تعذر تنزيل بث HLS")
            producedFiles.add(outMp4)
          }

          isDirectHttpFile -> {
            val partKey = expandedUrl.hashCode().toString()
            val partFile = File(persistentPartDir, "dl_${partKey}.part")
            val finalTempFile = File(workDir, formattedFileName)
            val res =
              DownloadNetworkClientFactory.downloadDirectWithByteRangeResume(
                url = expandedUrl,
                partFile = partFile,
                finalFile = finalTempFile,
                config = networkConfig,
              ) { downloaded, total, speed ->
                val pct =
                  if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(1, 99)
                  else 50
                studioDao.updateDownloadProgress(
                  record.id,
                  "DOWNLOADING",
                  pct,
                  downloaded,
                  total.coerceAtLeast(downloaded),
                  speed,
                )
                setForeground(
                  createForegroundInfo(
                    record.id.toInt(),
                    record.title,
                    pct,
                    "${Formatters.formatBytes(downloaded)} · ${Formatters.formatBytes(speed)}/ث",
                  )
                )
              }
            producedFiles.add(res.file)
          }

          else -> {
            val engineReady = YoutubeDlExtractorService.ensureInitialized(applicationContext)
            if (!engineReady) {
              throw IllegalStateException("تعذر تهيئة محرك yt-dlp على هذا الجهاز")
            }

            val baseOutName = formattedFileName.substringBeforeLast('.')
            val req =
              YoutubeDLRequest(expandedUrl).apply {
                addOption(
                  "-f",
                  YoutubeDlExtractorService.buildFormatSelector(
                    qualityLabel = record.qualityLabel,
                    isAudioOnly = record.isAudioOnly,
                    editorReadyMode = record.editorReadyMode,
                    selectedFormatId = record.selectedFormatId,
                  ),
                )
                addOption("-o", "${workDir.absolutePath}/$baseOutName.%(ext)s")
                addOption("--no-playlist")
                addOption("--newline")

                if (record.isAudioOnly) {
                  addOption("-x")
                  addOption("--audio-format", record.audioFormat.lowercase())
                } else {
                  addOption("--merge-output-format", "mp4")
                }

                if (record.clipRangeSpec.isNotBlank()) {
                  addOption("--download-sections", "*${record.clipRangeSpec.trim()}")
                }
                if (record.splitChapters) {
                  addOption("--split-chapters")
                }
                if (record.downloadAllSubtitles) {
                  addOption("--write-subs")
                  addOption("--write-auto-subs")
                  addOption("--all-subs")
                  addOption("--sub-format", "vtt/srt/best")
                }

                YoutubeDlExtractorService.applyNetworkOptions(this, networkConfig)
              }

            var lastPct = 0
            YoutubeDL.getInstance().execute(req, processId) { progress, etaSec, line ->
              val pct = progress.toInt().coerceIn(0, 99)
              if (pct != lastPct) {
                lastPct = pct
                val etaText = if (etaSec > 0) "متبقي ${etaSec}ث" else line.take(40)
                setForegroundAsync(createForegroundInfo(record.id.toInt(), record.title, pct, etaText))
              }
            }

            // Collect media & convert any VTT subtitle files into clean SRT
            val allOutFiles = workDir.listFiles()?.toList().orEmpty()
            val vttFiles = allOutFiles.filter { it.extension.equals("vtt", true) }
            for (vtt in vttFiles) {
              val srtText = VttToSrtConverter.convert(vtt.readText())
              if (srtText.isNotBlank()) {
                val srtFile = File(workDir, "${vtt.nameWithoutExtension}.srt")
                srtFile.writeText(srtText)
                val persistedSub =
                  DashLocalMuxerEngine.persistFileToDownloadsFolder(
                    context = applicationContext,
                    sourceFile = srtFile,
                    targetFileName = srtFile.name,
                    mimeType = "application/x-subrip",
                    subfolderName = subfolder,
                    saveFolderUriString = settings.saveFolderUri,
                  )
                producedSubtitles.add(persistedSub.uriString)
              }
            }
            allOutFiles
              .filter { it.extension.equals("srt", true) }
              .forEach { srtFile ->
                val persistedSub =
                  DashLocalMuxerEngine.persistFileToDownloadsFolder(
                    context = applicationContext,
                    sourceFile = srtFile,
                    targetFileName = srtFile.name,
                    mimeType = "application/x-subrip",
                    subfolderName = subfolder,
                    saveFolderUriString = settings.saveFolderUri,
                  )
                producedSubtitles.add(persistedSub.uriString)
              }

            // If separate unmuxed DASH files remain (.fXXX.mp4 + .fYYY.m4a), merge locally via MediaMuxer
            val mediaCandidates =
              allOutFiles.filter {
                it.isFile &&
                  it.extension.lowercase() in
                    setOf("mp4", "mkv", "webm", "mov", "m4a", "mp3", "opus")
              }
            val dashVideo =
              mediaCandidates.firstOrNull {
                it.name.contains(".f") && it.extension.lowercase() in setOf("mp4", "mov")
              }
            val dashAudio =
              mediaCandidates.firstOrNull {
                it.name.contains(".f") && it.extension.lowercase() in setOf("m4a", "aac")
              }
            if (dashVideo != null && dashAudio != null && mediaCandidates.size == 2) {
              studioDao.updateDownloadProgress(record.id, "MUXING", 95, 0L, 0L, 0L)
              val muxed = File(workDir, formattedFileName)
              if (DashLocalMuxerEngine.muxVideoAndAudioToMp4(dashVideo, dashAudio, muxed)) {
                producedFiles.add(muxed)
              } else {
                producedFiles.addAll(mediaCandidates)
              }
            } else {
              producedFiles.addAll(mediaCandidates)
            }
          }
        }

        if (producedFiles.isEmpty()) {
          throw IllegalStateException("لم يتم إنتاج أي ملف وسائط من الرابط")
        }

        val persistedUris = mutableListOf<Uri>()
        var totalFinalBytes = 0L
        var primaryUri = ""
        var primaryName = formattedFileName

        producedFiles.forEachIndexed { idx, file ->
          val mime =
            when (file.extension.lowercase()) {
              "mp3" -> "audio/mpeg"
              "m4a" -> "audio/mp4"
              "opus" -> "audio/opus"
              "webm" -> "video/webm"
              "mkv" -> "video/x-matroska"
              else -> "video/mp4"
            }
          val outName =
            if (producedFiles.size == 1) formattedFileName
            else "${formattedFileName.substringBeforeLast('.')}_part${idx + 1}.${file.extension}"
          val persisted =
            DashLocalMuxerEngine.persistFileToDownloadsFolder(
              context = applicationContext,
              sourceFile = file,
              targetFileName = outName,
              mimeType = mime,
              subfolderName = subfolder,
              saveFolderUriString = settings.saveFolderUri,
            )
          totalFinalBytes += persisted.sizeBytes
          if (idx == 0) {
            primaryUri = persisted.uriString
            primaryName = persisted.displayName
          }
          if (!record.isAudioOnly) {
            persistedUris.add(Uri.parse(persisted.uriString))
          }
        }

        if (persistedUris.isNotEmpty()) {
          app.mediaRepository.importPickedVideos(persistedUris)
        }
        app.settingsRepository.addNetworkBytesTracked(totalFinalBytes)

        studioDao.updateDownloadRecord(
          record.copy(
            canonicalUrl = expandedUrl,
            status = "COMPLETED",
            progressPercent = 100,
            bytesDownloaded = totalFinalBytes,
            totalBytes = totalFinalBytes,
            speedBytesPerSec = 0L,
            outputUri = primaryUri,
            outputFileName = primaryName,
            subtitlePathsCsv = producedSubtitles.joinToString(","),
            errorMessage = "",
          )
        )
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "DOWNLOAD",
            title = "اكتمل تنزيل: ${record.title}",
            details =
              buildString {
                append(primaryName)
                if (producedSubtitles.isNotEmpty()) {
                  append(" · ${producedSubtitles.size} ملف ترجمة SRT")
                }
              },
            status = "SUCCESS",
            bytesProcessed = totalFinalBytes,
          )
        )

        workDir.deleteRecursively()
        Result.success()
      }
    } catch (ce: CancellationException) {
      YoutubeDlExtractorService.cancelProcess(processId)
      studioDao.updateDownloadRecord(
        record.copy(status = "CANCELLED", speedBytesPerSec = 0L)
      )
      throw ce
    } catch (e: Exception) {
      YoutubeDlExtractorService.cancelProcess(processId)
      studioDao.updateDownloadRecord(
        record.copy(
          status = "FAILED",
          speedBytesPerSec = 0L,
          errorMessage = e.message ?: "فشل غير متوقع أثناء التحميل",
        )
      )
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "DOWNLOAD",
          title = "فشل تنزيل: ${record.title}",
          details = e.message ?: "خطأ في الاتصال أو الاستخراج",
          status = "FAILED",
        )
      )
      Result.failure(Data.Builder().putString("error", e.message).build())
    }
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm =
        applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (nm.getNotificationChannel(CHANNEL_ID) == null) {
        val ch =
          NotificationChannel(
            CHANNEL_ID,
            "تنزيلات فيديوهاتك",
            NotificationManager.IMPORTANCE_LOW,
          ).apply { description = "إشعارات تقدم التحميل عبر محرك فيديوهاتك" }
        nm.createNotificationChannel(ch)
      }
    }
  }

  private fun createForegroundInfo(
    notificationId: Int,
    title: String,
    percent: Int,
    subtitle: String,
  ): ForegroundInfo {
    val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
    val notif =
      NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher_round)
        .setContentTitle(title)
        .setContentText(subtitle)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(100, percent.coerceIn(0, 100), percent <= 0)
        .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف", cancelIntent)
        .build()

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(
        2000 + (notificationId % 500),
        notif,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      ForegroundInfo(2000 + (notificationId % 500), notif)
    }
  }
}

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
      androidx.work.ExistingWorkPolicy.KEEP,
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

package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.MediaAssetEntity
import com.example.data.local.db.entity.MediaTagEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.analyzer.DuplicateDetector
import com.example.domain.analyzer.HardwareCodecInspector
import com.example.domain.analyzer.MediaScannerAnalyzer
import com.example.domain.analyzer.PerceptualHashCalculator
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.DurationTier
import com.example.domain.model.HardwareCodecInfo
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaFilterState
import com.example.domain.model.ResolutionTier
import com.example.domain.model.SmartAlbumSummary
import com.example.domain.model.SmartAlbumType
import com.example.domain.model.StorageBreakdownItem
import com.example.domain.model.StorageDashboardStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class MediaRepository(
  private val context: Context,
  private val mediaDao: MediaAndSystemDao,
  private val studioDao: StudioDao,
  private val settingsDataStore: SettingsDataStore,
  private val scannerAnalyzer: MediaScannerAnalyzer,
) {

  val allMediaFlow: Flow<List<MediaAsset>> =
    mediaDao.observeAllMedia().map { entities -> entities.map { it.toDomain() } }

  val tagsFlow: Flow<List<MediaTagEntity>> = mediaDao.observeTags()

  val taskLogsFlow: Flow<List<TaskLogEntity>> = mediaDao.observeTaskLogs()

  suspend fun importPickedVideos(uris: List<Uri>): Int {
    if (uris.isEmpty()) return 0
    val startMs = System.currentTimeMillis()
    val settings = settingsDataStore.settingsFlow.first()
    val imported = mutableListOf<MediaAssetEntity>()
    for (uri in uris) {
      val existing = mediaDao.getMediaByUri(uri.toString())
      val analyzed =
        scannerAnalyzer.analyzeSingleUri(
          uri = uri,
          folderName = "منتقي الوسائط",
          computeHashes = settings.autoComputeHashes,
        )
      if (analyzed != null) {
        imported.add(
          if (existing != null) {
            analyzed.copy(
              id = existing.id,
              isFavorite = existing.isFavorite,
              tagsCsv = existing.tagsCsv,
            )
          } else {
            analyzed
          }
        )
      }
    }
    if (imported.isNotEmpty()) {
      mediaDao.upsertMediaAssets(imported)
    }
    val elapsed = System.currentTimeMillis() - startMs
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "IMPORT",
        title = "استيراد وسائط عبر منتقي النظام",
        details = "تم فهرسة ${imported.size} مقطع فيديو وحساب البصمة البصرية",
        status = if (imported.isNotEmpty()) "SUCCESS" else "WARNING",
        bytesProcessed = imported.sumOf { it.sizeBytes },
        durationMs = elapsed,
      )
    )
    return imported.size
  }

  suspend fun scanSafFolder(treeUri: Uri): Int {
    val startMs = System.currentTimeMillis()
    val settings = settingsDataStore.settingsFlow.first()
    val scanned =
      scannerAnalyzer.scanSafTreeFolder(
        treeUri = treeUri,
        computeHashes = settings.autoComputeHashes,
      )
    val merged =
      scanned.map { item ->
        val existing = mediaDao.getMediaByUri(item.uriString)
        if (existing != null) {
          item.copy(
            id = existing.id,
            isFavorite = existing.isFavorite,
            tagsCsv = existing.tagsCsv,
          )
        } else {
          item
        }
      }
    if (merged.isNotEmpty()) {
      mediaDao.upsertMediaAssets(merged)
    }
    settingsDataStore.updateLastScanTimestamp(System.currentTimeMillis())
    val elapsed = System.currentTimeMillis() - startMs
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "SCAN",
        title = "فحص مجلد SAF",
        details = "تمت فهرسة ${merged.size} فيديو مع البصمة البصرية dHash و SHA-256",
        status = "SUCCESS",
        bytesProcessed = merged.sumOf { it.sizeBytes },
        durationMs = elapsed,
      )
    )
    return merged.size
  }

  suspend fun rescanAllConnectedFolders(): Int {
    val settings = settingsDataStore.settingsFlow.first()
    var total = 0
    for (uriStr in settings.scanFolderUris) {
      total += scanSafFolder(Uri.parse(uriStr))
    }
    return total
  }

  suspend fun toggleFavorite(assetId: Long, newFavorite: Boolean) {
    mediaDao.setFavorite(assetId, newFavorite)
  }

  suspend fun addTagToAsset(asset: MediaAsset, tagName: String) {
    val cleanTag = tagName.trim()
    if (cleanTag.isEmpty()) return
    mediaDao.insertTag(MediaTagEntity(name = cleanTag))
    val updated = (asset.tags + cleanTag).distinct()
    mediaDao.updateMediaTags(asset.id, updated.joinToString(","))
  }

  suspend fun removeTagFromAsset(asset: MediaAsset, tagName: String) {
    val updated = asset.tags.filterNot { it == tagName }
    mediaDao.updateMediaTags(asset.id, updated.joinToString(","))
  }

  suspend fun deleteMediaEntry(asset: MediaAsset, deleteUnderlyingFile: Boolean): Boolean {
    var deletedPhysical = false
    if (deleteUnderlyingFile) {
      deletedPhysical =
        withContext(Dispatchers.IO) {
          runCatching {
            val uri = Uri.parse(asset.uriString)
            val doc = DocumentFile.fromSingleUri(context, uri)
            doc?.delete() == true
          }.getOrDefault(false)
        }
    }
    mediaDao.deleteMediaById(asset.id)
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "CLEANUP",
        title = if (deletedPhysical) "حذف ملف فيديو فعلي" else "إزالة سجل من الفهرس",
        details = asset.displayName,
        status = "SUCCESS",
        bytesProcessed = asset.sizeBytes,
      )
    )
    return deletedPhysical
  }

  suspend fun computeDuplicates(
    assets: List<MediaAsset>,
    hammingThreshold: Int,
  ): List<DuplicateGroup> =
    withContext(Dispatchers.Default) {
      DuplicateDetector.findDuplicates(assets, hammingThreshold)
    }

  suspend fun inspectHardwareCodecs(): List<HardwareCodecInfo> =
    withContext(Dispatchers.Default) {
      HardwareCodecInspector.inspectDeviceCodecs()
    }

  suspend fun buildStorageStats(
    assets: List<MediaAsset>,
    duplicateGroups: List<DuplicateGroup>,
    largeFileThresholdMb: Int,
  ): StorageDashboardStats =
    withContext(Dispatchers.Default) {
      val downloadedBytes = studioDao.observeTotalDownloadedBytes().first()
      val totalVideoBytes = assets.sumOf { it.sizeBytes }
      val thresholdBytes = largeFileThresholdMb.toLong() * 1024L * 1024L
      val largeFiles = assets.filter { it.sizeBytes >= thresholdBytes }
      val reclaimable = duplicateGroups.sumOf { it.reclaimableBytes }

      val resGroups =
        listOf(
          "4K" to assets.filter { it.is4K },
          "1080p" to assets.filter { it.is1080p },
          "720p" to assets.filter { it.is720p },
          "SD" to assets.filter { !it.is4K && !it.is1080p && !it.is720p },
        )
          .filter { it.second.isNotEmpty() }
          .map { (label, list) ->
            val bytes = list.sumOf { it.sizeBytes }
            StorageBreakdownItem(
              label = label,
              count = list.size,
              bytes = bytes,
              fraction =
                if (totalVideoBytes > 0L) (bytes.toFloat() / totalVideoBytes.toFloat()) else 0f,
            )
          }

      val fmtGroups =
        assets
          .groupBy { it.formatLabel }
          .entries
          .sortedByDescending { entry -> entry.value.sumOf { it.sizeBytes } }
          .map { (format, list) ->
            val bytes = list.sumOf { it.sizeBytes }
            StorageBreakdownItem(
              label = format,
              count = list.size,
              bytes = bytes,
              fraction =
                if (totalVideoBytes > 0L) (bytes.toFloat() / totalVideoBytes.toFloat()) else 0f,
            )
          }

      val (freeBytes, totalDeviceBytes) = queryDeviceStorage()

      StorageDashboardStats(
        totalVideos = assets.size,
        totalVideoBytes = totalVideoBytes,
        totalTrackedDownloadsBytes = downloadedBytes,
        reclaimableDuplicateBytes = reclaimable,
        largeFilesCount = largeFiles.size,
        largeFilesBytes = largeFiles.sumOf { it.sizeBytes },
        deviceFreeBytes = freeBytes,
        deviceTotalBytes = totalDeviceBytes,
        byResolution = resGroups,
        byFormat = fmtGroups,
      )
    }

  private fun queryDeviceStorage(): Pair<Long, Long> {
    return runCatching {
      val stat = StatFs(Environment.getDataDirectory().path)
      val free = stat.availableBlocksLong * stat.blockSizeLong
      val total = stat.blockCountLong * stat.blockSizeLong
      free to total
    }.getOrDefault(0L to 0L)
  }

  fun filterMedia(
    assets: List<MediaAsset>,
    filter: MediaFilterState,
    largeFileThresholdMb: Int,
  ): List<MediaAsset> {
    val thresholdBytes = largeFileThresholdMb.toLong() * 1024L * 1024L
    return assets.filter { item ->
      val albumMatch =
        when (filter.selectedAlbum) {
          SmartAlbumType.ALL -> true
          SmartAlbumType.UHD_4K -> item.is4K
          SmartAlbumType.FHD_1080 -> item.is1080p
          SmartAlbumType.PORTRAIT -> item.isPortrait
          SmartAlbumType.LANDSCAPE -> item.isLandscape
          SmartAlbumType.HIGH_FPS -> item.isHighFps
          SmartAlbumType.LARGE_FILES -> item.sizeBytes >= thresholdBytes
          SmartAlbumType.FAVORITES -> item.isFavorite
        }
      val queryMatch =
        filter.query.isBlank() ||
          item.displayName.contains(filter.query, ignoreCase = true) ||
          item.folderName.contains(filter.query, ignoreCase = true) ||
          item.tags.any { it.contains(filter.query, ignoreCase = true) }
      val formatMatch =
        filter.selectedFormat == "الكل" ||
          item.formatLabel.equals(filter.selectedFormat, ignoreCase = true)
      val resMatch =
        when (filter.resolutionTier) {
          ResolutionTier.ALL -> true
          ResolutionTier.UHD_4K -> item.is4K
          ResolutionTier.FHD_1080 -> item.is1080p
          ResolutionTier.HD_720 -> item.is720p
          ResolutionTier.SD -> !item.is4K && !item.is1080p && !item.is720p
        }
      val durMatch =
        when (filter.durationTier) {
          DurationTier.ALL -> true
          DurationTier.SHORT -> item.durationMs in 1..119_999
          DurationTier.MEDIUM -> item.durationMs in 120_000..600_000
          DurationTier.LONG -> item.durationMs > 600_000
        }
      val tagMatch = filter.selectedTag == null || item.tags.contains(filter.selectedTag)
      val sizeMatch =
        filter.minSizeMb <= 0 || item.sizeBytes >= filter.minSizeMb.toLong() * 1024L * 1024L
      val favMatch = !filter.favoritesOnly || item.isFavorite

      albumMatch && queryMatch && formatMatch && resMatch && durMatch && tagMatch && sizeMatch && favMatch
    }
  }

  fun buildSmartAlbums(assets: List<MediaAsset>, largeFileThresholdMb: Int): List<SmartAlbumSummary> {
    val thresholdBytes = largeFileThresholdMb.toLong() * 1024L * 1024L
    return SmartAlbumType.entries.map { type ->
      val matching =
        when (type) {
          SmartAlbumType.ALL -> assets
          SmartAlbumType.UHD_4K -> assets.filter { it.is4K }
          SmartAlbumType.FHD_1080 -> assets.filter { it.is1080p }
          SmartAlbumType.PORTRAIT -> assets.filter { it.isPortrait }
          SmartAlbumType.LANDSCAPE -> assets.filter { it.isLandscape }
          SmartAlbumType.HIGH_FPS -> assets.filter { it.isHighFps }
          SmartAlbumType.LARGE_FILES -> assets.filter { it.sizeBytes >= thresholdBytes }
          SmartAlbumType.FAVORITES -> assets.filter { it.isFavorite }
        }
      SmartAlbumSummary(
        type = type,
        count = matching.size,
        totalBytes = matching.sumOf { it.sizeBytes },
      )
    }
  }

  private fun MediaAssetEntity.toDomain(): MediaAsset {
    return MediaAsset(
      id = id,
      uriString = uriString,
      displayName = displayName,
      mimeType = mimeType,
      formatLabel = formatLabel,
      sizeBytes = sizeBytes,
      durationMs = durationMs,
      width = width,
      height = height,
      frameRate = frameRate,
      bitrateBps = bitrateBps,
      folderName = folderName,
      isFavorite = isFavorite,
      tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
      sha256Hash = sha256Hash,
      dHashes = PerceptualHashCalculator.decodeHashesCsv(dHashesCsv),
      dateAddedMs = dateAddedMs,
    )
  }
}

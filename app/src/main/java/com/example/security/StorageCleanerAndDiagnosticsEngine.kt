package com.example.security

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.data.local.db.entity.TaskLogEntity
import com.example.domain.model.AppSettings
import com.example.domain.util.Formatters
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class CleanableCategory(
  val titleAr: String,
  val descriptionAr: String,
) {
  PROXIES(
    titleAr = "ملفات البروكسي 720p",
    descriptionAr = "نسخ المعاينة المؤقتة للمحرر (لا يمس المشاريع أو الأصل)",
  ),
  THUMBNAILS_AND_IMAGES(
    titleAr = "المصغرات وذاكرة الصور",
    descriptionAr = "مصغرات الخط الزمني وكاش Coil المؤقت",
  ),
  TEMP_RENDER_CACHE(
    titleAr = "مؤقتات المعالجة والتصوير",
    descriptionAr = "مجلدات automation_tmp و capture_tmp و screen_recordings المؤقتة",
  ),
  DECRYPTED_AND_SHARE_TEMP(
    titleAr = "مؤقتات التشغيل المشفّر والمشاركة",
    descriptionAr = "ملفات التشغيل المؤقتة للخزنة (vault_play) وحزم ZIP المؤقتة (encrypted_shares)",
  ),
}

data class CategoryStorageInfo(
  val category: CleanableCategory,
  val sizeBytes: Long,
  val fileCount: Int,
)

data class CleanableStorageReport(
  val categories: List<CategoryStorageInfo> = emptyList(),
  val totalCleanableBytes: Long = 0L,
  val vaultProtectedBytes: Long = 0L,
  val exportsProtectedBytes: Long = 0L,
)

data class DiagnosticExportResult(
  val file: File,
  val contentUri: Uri,
  val sizeBytes: Long,
  val previewText: String,
)

/**
 * Smart Storage Cleaner & Diagnostic Log Exporter for Phase (11/14):
 * - Scans and cleans ONLY temporary cache subdirectories under cacheDir.
 * - Never touches `filesDir/private_vault`, `filesDir/exports`, or Room databases.
 * - Generates redacted diagnostic logs as shareable `.txt` files via FileProvider or SAF.
 */
object StorageCleanerAndDiagnosticsEngine {

  private fun dirsForCategory(context: Context, category: CleanableCategory): List<File> {
    val cache = context.cacheDir
    return when (category) {
      CleanableCategory.PROXIES ->
        listOf(File(cache, "proxies"), File(cache, "editor_proxies"))
      CleanableCategory.THUMBNAILS_AND_IMAGES ->
        listOf(File(cache, "thumbs"), File(cache, "image_cache"), File(cache, "coil_cache"))
      CleanableCategory.TEMP_RENDER_CACHE ->
        listOf(
          File(cache, "automation_tmp"),
          File(cache, "capture_tmp"),
          File(cache, "screen_recordings"),
          File(cache, "doctor_tmp"),
          File(cache, "audio_tmp"),
          File(cache, "dl_tmp"),
        )
      CleanableCategory.DECRYPTED_AND_SHARE_TEMP ->
        listOf(
          File(cache, "vault_play"),
          File(cache, "vault_restore"),
          File(cache, "encrypted_shares"),
          File(cache, "diagnostics"),
        )
    }
  }

  private fun measureDir(dir: File): Pair<Long, Int> {
    if (!dir.exists()) return 0L to 0
    var bytes = 0L
    var count = 0
    dir.walkTopDown().forEach { f ->
      if (f.isFile) {
        bytes += f.length()
        count++
      }
    }
    return bytes to count
  }

  private fun isInsideProtectedPath(context: Context, candidate: File): Boolean {
    val cPath = runCatching { candidate.canonicalPath }.getOrNull() ?: return true
    val vaultPath = File(context.filesDir, "private_vault").canonicalPath
    val exportsPath = File(context.filesDir, "exports").canonicalPath
    val dbPath = context.getDatabasePath("videhatak_studio.db").parentFile?.canonicalPath
    return cPath.startsWith(vaultPath) ||
      cPath.startsWith(exportsPath) ||
      (dbPath != null && cPath.startsWith(dbPath))
  }

  suspend fun scanCleanableStorage(context: Context): CleanableStorageReport =
    withContext(Dispatchers.IO) {
      val catList =
        CleanableCategory.entries.map { cat ->
          var totalB = 0L
          var totalF = 0
          dirsForCategory(context, cat).forEach { dir ->
            val (b, f) = measureDir(dir)
            totalB += b
            totalF += f
          }
          CategoryStorageInfo(cat, totalB, totalF)
        }
      val (vaultB, _) = measureDir(File(context.filesDir, "private_vault"))
      val (exportsB, _) = measureDir(File(context.filesDir, "exports"))
      CleanableStorageReport(
        categories = catList,
        totalCleanableBytes = catList.sumOf { it.sizeBytes },
        vaultProtectedBytes = vaultB,
        exportsProtectedBytes = exportsB,
      )
    }

  suspend fun cleanCategories(
    context: Context,
    categories: Set<CleanableCategory>,
  ): Long =
    withContext(Dispatchers.IO) {
      var reclaimed = 0L
      categories.forEach { cat ->
        dirsForCategory(context, cat).forEach { dir ->
          if (dir.exists() && !isInsideProtectedPath(context, dir)) {
            val (b, _) = measureDir(dir)
            val deleted = runCatching { dir.deleteRecursively() }.getOrDefault(false)
            if (deleted) {
              reclaimed += b
            }
          }
        }
      }
      reclaimed
    }

  fun buildDiagnosticReportText(
    context: Context,
    taskLogs: List<TaskLogEntity>,
    settings: AppSettings,
    health: DeviceHealthSnapshot,
    storage: CleanableStorageReport,
  ): String {
    val sb = StringBuilder()
    val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
    val pkgInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    @Suppress("DEPRECATION")
    val versionCode =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo?.longVersionCode ?: 1L
      else pkgInfo?.versionCode?.toLong() ?: 1L

    sb.appendLine("=== Videhatak Diagnostic Report ===")
    sb.appendLine("Timestamp: $dateStr")
    sb.appendLine("Package: ${context.packageName}")
    sb.appendLine("App Version: ${pkgInfo?.versionName ?: "1.0"} (code=$versionCode)")
    sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    sb.appendLine("Supported ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
    sb.appendLine()
    sb.appendLine("--- Device Health ---")
    sb.appendLine("Battery: ${health.batteryPercent}% | Charging=${health.isCharging} | Temp=${String.format(Locale.US, "%.1f", health.batteryTempC)}C")
    sb.appendLine("Thermal Status Code: ${health.thermalStatusCode}")
    sb.appendLine()
    sb.appendLine("--- Storage Snapshot ---")
    sb.appendLine("Cleanable Cache Total: ${Formatters.formatBytes(storage.totalCleanableBytes)}")
    storage.categories.forEach {
      sb.appendLine("  - ${it.category.name}: ${Formatters.formatBytes(it.sizeBytes)} (${it.fileCount} files)")
    }
    sb.appendLine("Protected Vault Size: ${Formatters.formatBytes(storage.vaultProtectedBytes)}")
    sb.appendLine("Protected Exports Size: ${Formatters.formatBytes(storage.exportsProtectedBytes)}")
    sb.appendLine()
    sb.appendLine("--- Redacted App Settings ---")
    sb.appendLine("Theme=${settings.themeMode.name}, Language=${settings.appLanguage}, PreferredQuality=${settings.preferredQuality}")
    sb.appendLine("ExportDefaults=${settings.defaultExportFps}fps / ${settings.defaultExportBitrateMbps}Mbps / HDR2SDR=${settings.defaultExportHdrToSdr}")
    sb.appendLine("ThermalGuard=${settings.thermalGuardEnabled}, RequireCharging=${settings.requireChargingForHeavyExports}, FloatingToolbox=${settings.floatingToolboxEnabled}")
    sb.appendLine("Network: WifiOnly=${settings.wifiOnlyDownloads}, DoH=${settings.dnsOverHttpsEnabled}, ProxyConfigured=${settings.proxyHost.isNotBlank()}")
    sb.appendLine("VaultPinSet=${settings.vaultPinHash.isNotBlank()}, ScanFoldersCount=${settings.scanFolderUris.size}")
    sb.appendLine()
    sb.appendLine("--- Recent Task Logs (${taskLogs.size}) ---")
    val logTimeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    taskLogs.take(40).forEach { log ->
      val t = logTimeFmt.format(Date(log.createdAt))
      sb.appendLine("[$t] [${log.status}] [${log.taskType}] ${log.title} :: ${log.details} (${log.durationMs}ms, ${log.bytesProcessed}B)")
    }
    return sb.toString()
  }

  suspend fun exportDiagnosticLogFile(
    context: Context,
    taskLogs: List<TaskLogEntity>,
    settings: AppSettings,
  ): DiagnosticExportResult? =
    withContext(Dispatchers.IO) {
      val health = ThermalAndBatteryGuard.readDeviceHealth(context)
      val storage = scanCleanableStorage(context)
      val report = buildDiagnosticReportText(context, taskLogs, settings, health, storage)
      val dir = File(context.cacheDir, "diagnostics").apply { mkdirs() }
      val outFile = File(dir, "videhatak_diagnostics_${System.currentTimeMillis()}.txt")
      val written =
        runCatching {
          outFile.writeText(report, Charsets.UTF_8)
          outFile.exists() && outFile.length() > 0L
        }.getOrDefault(false)
      if (!written) return@withContext null
      val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
      DiagnosticExportResult(
        file = outFile,
        contentUri = uri,
        sizeBytes = outFile.length(),
        previewText = report,
      )
    }

  suspend fun writeDiagnosticLogToSafUri(
    context: Context,
    targetUri: Uri,
    taskLogs: List<TaskLogEntity>,
    settings: AppSettings,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val health = ThermalAndBatteryGuard.readDeviceHealth(context)
      val storage = scanCleanableStorage(context)
      val report = buildDiagnosticReportText(context, taskLogs, settings, health, storage)
      runCatching {
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
          out.write(report.toByteArray(Charsets.UTF_8))
        }
        true
      }.getOrDefault(false)
    }
}

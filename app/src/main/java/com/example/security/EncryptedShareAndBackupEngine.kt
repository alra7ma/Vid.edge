package com.example.security

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.AutomationRecipeEntity
import com.example.data.local.db.entity.MediaTagEntity
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.data.local.db.entity.ProjectEntity
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.data.local.db.entity.VideoBookmarkEntity
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ThemeMode
import com.example.editor.automation.AutomationOutputStorage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod

@Serializable
data class BackupProjectDto(
  val title: String,
  val description: String = "",
  val status: String = "DRAFT",
  val targetResolution: String = "1080p",
  val aspectRatio: String = "16:9",
  val timelineJson: String = "",
  val proxyEnabled: Boolean = true,
  val targetFps: Int = 30,
  val hdrToSdr: Boolean = true,
)

@Serializable
data class BackupTemplateDto(
  val name: String,
  val category: String,
  val presetJson: String,
  val targetFormat: String = "MP4",
  val targetResolution: String = "1080p",
  val targetFps: Int = 60,
)

@Serializable
data class BackupRecipeDto(
  val name: String,
  val triggerType: String,
  val actionsJson: String,
  val isEnabled: Boolean = true,
)

@Serializable
data class BackupSceneDto(
  val sceneOrder: Int,
  val heading: String,
  val bodyText: String,
  val estimatedSeconds: Int = 15,
)

@Serializable
data class BackupScriptDto(
  val title: String,
  val language: String = "ar",
  val scrollSpeedWpm: Int = 130,
  val fontSizeSp: Int = 28,
  val mirrorText: Boolean = false,
  val targetDurationSec: Int = 60,
  val scenes: List<BackupSceneDto> = emptyList(),
)

@Serializable
data class BackupBookmarkDto(
  val mediaUri: String,
  val mediaTitle: String,
  val positionMs: Long,
  val note: String = "",
  val tagColorHex: String = "#E5B95C",
)

@Serializable
data class BackupSettingsDto(
  val themeMode: String = ThemeMode.DARK.name,
  val appLanguage: String = "ar",
  val preferredQuality: String = "1080p",
  val defaultExportFps: Int = 30,
  val defaultExportBitrateMbps: Int = 8,
  val defaultExportHdrToSdr: Boolean = true,
  val thermalGuardEnabled: Boolean = true,
  val requireChargingForHeavyExports: Boolean = false,
  val wifiOnlyDownloads: Boolean = false,
  val proxyHost: String = "",
  val proxyPort: Int = 0,
  val dnsOverHttpsEnabled: Boolean = false,
  val filenameTemplate: String = "{index} - {title} [{quality}]",
)

@Serializable
data class VidehatakFullBackupPayload(
  val schemaVersion: Int = 1,
  val exportedAtMs: Long = System.currentTimeMillis(),
  val settings: BackupSettingsDto = BackupSettingsDto(),
  val projects: List<BackupProjectDto> = emptyList(),
  val templates: List<BackupTemplateDto> = emptyList(),
  val recipes: List<BackupRecipeDto> = emptyList(),
  val scripts: List<BackupScriptDto> = emptyList(),
  val bookmarks: List<BackupBookmarkDto> = emptyList(),
  val tags: List<String> = emptyList(),
  val subscriptionUrls: List<Pair<String, String>> = emptyList(),
)

data class EncryptedShareResult(
  val zipFile: File,
  val contentUri: Uri,
  val sizeBytes: Long,
)

data class BackupRestoreSummary(
  val projectsRestored: Int,
  val templatesRestored: Int,
  val recipesRestored: Int,
  val scriptsRestored: Int,
)

/**
 * Handles Password-Protected AES-256 Encrypted ZIP sharing (via Zip4j) and Full App Backup ZIP export/import.
 */
object EncryptedShareAndBackupEngine {

  private const val MAX_BACKUP_JSON_BYTES = 25 * 1024 * 1024
  private val json = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    encodeDefaults = true
  }

  /**
   * Packages a local or SAF video URI into an AES-256 encrypted, password-protected ZIP archive
   * and generates a FileProvider content:// URI ready for Intent.ACTION_SEND sharing.
   */
  suspend fun createPasswordProtectedZip(
    context: Context,
    sourceUriString: String,
    password: String,
    customBaseName: String? = null,
    saveToSafFolderUri: String? = null,
  ): EncryptedShareResult? =
    withContext(Dispatchers.IO) {
      if (password.length < 4) return@withContext null
      val probe = AutomationOutputStorage.probeMediaUri(context, sourceUriString)
      val rawName = customBaseName?.takeIf { it.isNotBlank() } ?: probe.displayName
      val ext = probe.displayName.substringAfterLast('.', "mp4").take(6).ifBlank { "mp4" }
      val safeBase = AutomationOutputStorage.sanitizeFileName(rawName.substringBeforeLast('.'), "protected_video")

      val shareDir = File(context.cacheDir, "encrypted_shares").apply { mkdirs() }
      val stagedInput = File(shareDir, "$safeBase.$ext")
      val zipOutFile = File(shareDir, "${safeBase}_protected_${System.currentTimeMillis()}.zip")

      try {
        val copied =
          runCatching {
            context.contentResolver.openInputStream(sourceUriString.toUri())?.use { input ->
              stagedInput.outputStream().use { out -> input.copyTo(out) }
            }
            stagedInput.exists() && stagedInput.length() > 0L
          }.getOrDefault(false)
        if (!copied) return@withContext null

        val params =
          ZipParameters().apply {
            isEncryptFiles = true
            encryptionMethod = EncryptionMethod.AES
            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            compressionMethod = CompressionMethod.STORE
          }
        ZipFile(zipOutFile, password.toCharArray()).use { zip ->
          zip.addFile(stagedInput, params)
        }
        if (!zipOutFile.exists() || zipOutFile.length() == 0L) return@withContext null

        if (!saveToSafFolderUri.isNullOrBlank()) {
          AutomationOutputStorage.persistVideoOutput(
            context = context,
            sourceTempFile = zipOutFile,
            fileName = zipOutFile.name,
            mimeType = "application/zip",
            saveFolderUriString = saveToSafFolderUri,
            keepCacheCopy = false,
          )
        }

        val shareUri =
          FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zipOutFile)
        EncryptedShareResult(zipOutFile, shareUri, zipOutFile.length())
      } catch (_: Exception) {
        zipOutFile.delete()
        null
      } finally {
        stagedInput.delete()
      }
    }

  suspend fun collectFullBackupPayload(
    studioDao: StudioDao,
    mediaDao: MediaAndSystemDao,
    settingsRepository: SettingsRepository,
  ): VidehatakFullBackupPayload =
    withContext(Dispatchers.IO) {
      val s = settingsRepository.settingsFlow.first()
      val projects = studioDao.observeProjects().first().map {
        BackupProjectDto(
          title = it.title,
          description = it.description,
          status = it.status,
          targetResolution = it.targetResolution,
          aspectRatio = it.aspectRatio,
          timelineJson = it.timelineJson,
          proxyEnabled = it.proxyEnabled,
          targetFps = it.targetFps,
          hdrToSdr = it.hdrToSdr,
        )
      }
      val templates = studioDao.observeTemplates().first().map {
        BackupTemplateDto(it.name, it.category, it.presetJson, it.targetFormat, it.targetResolution, it.targetFps)
      }
      val recipes = studioDao.observeAutomationRecipes().first().map {
        BackupRecipeDto(it.name, it.triggerType, it.actionsJson, it.isEnabled)
      }
      val scripts = studioDao.observeScripts().first().map { sc ->
        val scenes = studioDao.getScenesForScriptOnce(sc.id).map { sn ->
          BackupSceneDto(sn.sceneOrder, sn.heading, sn.bodyText, sn.estimatedSeconds)
        }
        BackupScriptDto(
          title = sc.title,
          language = sc.language,
          scrollSpeedWpm = sc.scrollSpeedWpm,
          fontSizeSp = sc.fontSizeSp,
          mirrorText = sc.mirrorText,
          targetDurationSec = sc.targetDurationSec,
          scenes = scenes,
        )
      }
      val bookmarks = mediaDao.observeBookmarks().first().map {
        BackupBookmarkDto(it.mediaUri, it.mediaTitle, it.positionMs, it.note, it.tagColorHex)
      }
      val tags = mediaDao.observeTags().first().map { it.name }
      val subs = studioDao.observePlaylistSubscriptions().first().map { it.playlistUrl to it.title }

      VidehatakFullBackupPayload(
        settings =
          BackupSettingsDto(
            themeMode = s.themeMode.name,
            appLanguage = s.appLanguage,
            preferredQuality = s.preferredQuality,
            defaultExportFps = s.defaultExportFps,
            defaultExportBitrateMbps = s.defaultExportBitrateMbps,
            defaultExportHdrToSdr = s.defaultExportHdrToSdr,
            thermalGuardEnabled = s.thermalGuardEnabled,
            requireChargingForHeavyExports = s.requireChargingForHeavyExports,
            wifiOnlyDownloads = s.wifiOnlyDownloads,
            proxyHost = s.proxyHost,
            proxyPort = s.proxyPort,
            dnsOverHttpsEnabled = s.dnsOverHttpsEnabled,
            filenameTemplate = s.filenameTemplate,
          ),
        projects = projects,
        templates = templates,
        recipes = recipes,
        scripts = scripts,
        bookmarks = bookmarks,
        tags = tags,
        subscriptionUrls = subs,
      )
    }

  fun writeBackupZipToStream(payload: VidehatakFullBackupPayload, out: OutputStream) {
    val jsonBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
    ZipOutputStream(out).use { zip ->
      zip.putNextEntry(ZipEntry("videhatak_backup.json"))
      zip.write(jsonBytes)
      zip.closeEntry()

      val readme =
        "Videhatak Full Backup v${payload.schemaVersion}\nProjects=${payload.projects.size}\nScripts=${payload.scripts.size}\nTemplates=${payload.templates.size}\n"
          .toByteArray(Charsets.UTF_8)
      zip.putNextEntry(ZipEntry("backup_manifest.txt"))
      zip.write(readme)
      zip.closeEntry()
    }
  }

  fun decodeBackupZipStream(inputStream: InputStream): VidehatakFullBackupPayload? {
    ZipInputStream(inputStream).use { zip ->
      var entry = zip.nextEntry
      while (entry != null) {
        val cleanName = entry.name.substringAfterLast('/')
        if (!entry.isDirectory && cleanName == "videhatak_backup.json") {
          val bos = ByteArrayOutputStream()
          val buf = ByteArray(8192)
          var total = 0
          while (true) {
            val r = zip.read(buf)
            if (r <= 0) break
            total += r
            if (total > MAX_BACKUP_JSON_BYTES) return null // Zip-bomb safeguard
            bos.write(buf, 0, r)
          }
          return runCatching {
            json.decodeFromString<VidehatakFullBackupPayload>(bos.toString(Charsets.UTF_8.name()))
          }.getOrNull()
        }
        entry = zip.nextEntry
      }
    }
    return null
  }

  fun decodeBackupZipBytes(bytes: ByteArray): VidehatakFullBackupPayload? =
    decodeBackupZipStream(ByteArrayInputStream(bytes))

  suspend fun exportFullBackupToSafUri(
    context: Context,
    targetUri: Uri,
    studioDao: StudioDao,
    mediaDao: MediaAndSystemDao,
    settingsRepository: SettingsRepository,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val payload = collectFullBackupPayload(studioDao, mediaDao, settingsRepository)
      runCatching {
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
          writeBackupZipToStream(payload, out)
        }
        true
      }.getOrDefault(false)
    }

  suspend fun importFullBackupFromSafUri(
    context: Context,
    sourceUri: Uri,
    studioDao: StudioDao,
    mediaDao: MediaAndSystemDao,
    settingsRepository: SettingsRepository,
  ): BackupRestoreSummary? =
    withContext(Dispatchers.IO) {
      val payload =
        runCatching {
          context.contentResolver.openInputStream(sourceUri)?.use { input ->
            decodeBackupZipStream(input)
          }
        }.getOrNull() ?: return@withContext null

      // Restore Settings
      val cur = settingsRepository.settingsFlow.first()
      val theme = runCatching { ThemeMode.valueOf(payload.settings.themeMode) }.getOrDefault(cur.themeMode)
      settingsRepository.setThemeMode(theme)
      settingsRepository.setAppLanguage(payload.settings.appLanguage)
      settingsRepository.setPreferredQuality(payload.settings.preferredQuality)
      settingsRepository.setDefaultExportPreferences(
        fps = payload.settings.defaultExportFps,
        bitrateMbps = payload.settings.defaultExportBitrateMbps,
        hdrToSdr = payload.settings.defaultExportHdrToSdr,
      )
      settingsRepository.setThermalAndBatteryGuard(
        thermalEnabled = payload.settings.thermalGuardEnabled,
        requireCharging = payload.settings.requireChargingForHeavyExports,
      )
      settingsRepository.updateDownloadNetworkSettings(
        wifiOnly = payload.settings.wifiOnlyDownloads,
        editorReadyDefault = cur.editorReadyFormatDefault,
        maxConcurrent = cur.maxConcurrentDownloads,
        speedLimitKbps = cur.speedLimitKbps,
        proxyHost = payload.settings.proxyHost,
        proxyPort = payload.settings.proxyPort,
        dnsOverHttps = payload.settings.dnsOverHttpsEnabled,
        userAgent = cur.customUserAgent,
        referer = cur.customReferer,
        filenameTemplate = payload.settings.filenameTemplate,
        organizeByFolderMode = cur.organizeByFolderMode,
        scheduleEnabled = cur.scheduledDownloadEnabled,
        scheduleHour = cur.scheduledHour,
        scheduleMinute = cur.scheduledMinute,
      )

      // Restore Projects, Templates, Recipes, Scripts + Scenes, Bookmarks, Tags, Subscriptions
      payload.projects.forEach { p ->
        studioDao.upsertProject(
          ProjectEntity(
            title = p.title,
            description = p.description,
            status = p.status,
            targetResolution = p.targetResolution,
            aspectRatio = p.aspectRatio,
            timelineJson = p.timelineJson,
            proxyEnabled = p.proxyEnabled,
            targetFps = p.targetFps,
            hdrToSdr = p.hdrToSdr,
          )
        )
      }
      payload.templates.forEach { t ->
        studioDao.upsertTemplate(
          PersonalTemplateEntity(
            name = t.name,
            category = t.category,
            presetJson = t.presetJson,
            targetFormat = t.targetFormat,
            targetResolution = t.targetResolution,
            targetFps = t.targetFps,
          )
        )
      }
      payload.recipes.forEach { r ->
        studioDao.upsertRecipe(AutomationRecipeEntity(name = r.name, triggerType = r.triggerType, actionsJson = r.actionsJson, isEnabled = r.isEnabled))
      }
      payload.scripts.forEach { sc ->
        val newScriptId =
          studioDao.upsertScript(
            TeleprompterScriptEntity(
              title = sc.title,
              language = sc.language,
              scrollSpeedWpm = sc.scrollSpeedWpm,
              fontSizeSp = sc.fontSizeSp,
              mirrorText = sc.mirrorText,
              targetDurationSec = sc.targetDurationSec,
            )
          )
        sc.scenes.forEach { sn ->
          studioDao.upsertScene(
            TeleprompterSceneEntity(
              scriptId = newScriptId,
              sceneOrder = sn.sceneOrder,
              heading = sn.heading,
              bodyText = sn.bodyText,
              estimatedSeconds = sn.estimatedSeconds,
            )
          )
        }
      }
      payload.bookmarks.forEach { b ->
        mediaDao.insertBookmark(VideoBookmarkEntity(mediaUri = b.mediaUri, mediaTitle = b.mediaTitle, positionMs = b.positionMs, note = b.note, tagColorHex = b.tagColorHex))
      }
      payload.tags.forEach { tagName ->
        mediaDao.insertTag(MediaTagEntity(name = tagName))
      }
      payload.subscriptionUrls.forEach { (url, title) ->
        studioDao.upsertPlaylistSubscription(PlaylistSubscriptionEntity(playlistUrl = url, title = title))
      }

      BackupRestoreSummary(
        projectsRestored = payload.projects.size,
        templatesRestored = payload.templates.size,
        recipesRestored = payload.recipes.size,
        scriptsRestored = payload.scripts.size,
      )
    }
}

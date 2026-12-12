package com.example.data.local.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val title: String,
  val description: String = "",
  val status: String = "DRAFT", // DRAFT, ACTIVE, EXPORTED
  val targetResolution: String = "1080p",
  val aspectRatio: String = "16:9",
  val sourceVideoUri: String? = null,
  val durationMs: Long = 0L,
  val timelineJson: String = "",
  val proxyEnabled: Boolean = true,
  val targetFps: Int = 30,
  val hdrToSdr: Boolean = true,
  val updatedAt: Long = System.currentTimeMillis(),
  val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "personal_templates")
data class PersonalTemplateEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  val category: String,
  val presetJson: String,
  val targetFormat: String = "MP4",
  val targetResolution: String = "1080p",
  val targetFps: Int = 60,
  val usageCount: Int = 0,
  val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "automation_recipes")
data class AutomationRecipeEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  val triggerType: String, // FOLDER_WATCH, MANUAL_BATCH, SCHEDULED
  val actionsJson: String,
  val isEnabled: Boolean = true,
  val lastRunAt: Long? = null,
  val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "download_records")
data class DownloadRecordEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val sourceUrl: String,
  val canonicalUrl: String = "",
  val title: String,
  val platform: String = "WEB",
  val qualityLabel: String = "1080p",
  val format: String = "MP4",
  val thumbnailUrl: String = "",
  val durationMs: Long = 0L,
  val bytesDownloaded: Long = 0L,
  val totalBytes: Long = 0L,
  val progressPercent: Int = 0,
  val speedBytesPerSec: Long = 0L,
  val status: String = "QUEUED", // QUEUED, DOWNLOADING, MUXING, PAUSED, COMPLETED, FAILED, CANCELLED
  val outputUri: String? = null,
  val outputFileName: String = "",
  val subtitlePathsCsv: String = "",
  val isAudioOnly: Boolean = false,
  val audioFormat: String = "M4A",
  val editorReadyMode: Boolean = false,
  val downloadAllSubtitles: Boolean = false,
  val splitChapters: Boolean = false,
  val clipRangeSpec: String = "", // e.g. "00:15-01:10"
  val selectedFormatId: String = "",
  val seriesIndex: Int? = null,
  val playlistTitle: String = "",
  val customCookieHeader: String = "",
  val errorMessage: String = "",
  val workRequestId: String = "",
  val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
  tableName = "clipboard_url_history",
  indices = [Index("url", unique = true)],
)
data class ClipboardUrlHistoryEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val url: String,
  val label: String = "",
  val sourceType: String = "CLIPBOARD", // CLIPBOARD, SHARE_SHEET, SNIFFER, TXT_BATCH
  val lastUsedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlist_subscriptions")
data class PlaylistSubscriptionEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val playlistUrl: String,
  val title: String,
  val channelName: String = "",
  val autoDownload: Boolean = false,
  val wifiOnly: Boolean = true,
  val preferredQuality: String = "1080p",
  val itemCount: Int = 0,
  val lastKnownEntryIdsCsv: String = "",
  val lastCheckedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "teleprompter_scripts")
data class TeleprompterScriptEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val title: String,
  val language: String = "ar",
  val scrollSpeedWpm: Int = 130,
  val fontSizeSp: Int = 28,
  val mirrorText: Boolean = false,
  val targetDurationSec: Int = 60,
  val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
  tableName = "teleprompter_scenes",
  foreignKeys = [
    ForeignKey(
      entity = TeleprompterScriptEntity::class,
      parentColumns = ["id"],
      childColumns = ["scriptId"],
      onDelete = ForeignKey.CASCADE,
    )
  ],
  indices = [Index("scriptId")],
)
data class TeleprompterSceneEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val scriptId: Long,
  val sceneOrder: Int,
  val heading: String,
  val bodyText: String,
  val estimatedSeconds: Int = 15,
  val recordedTakeUri: String = "",
  val takeCount: Int = 0,
)

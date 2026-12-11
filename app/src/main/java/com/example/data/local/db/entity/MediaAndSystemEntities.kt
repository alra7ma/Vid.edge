package com.example.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
  tableName = "media_assets",
  indices = [Index("uriString", unique = true), Index("sha256Hash")],
)
data class MediaAssetEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val uriString: String,
  val displayName: String,
  val mimeType: String,
  val formatLabel: String, // MP4, MKV, WEBM, MOV
  val sizeBytes: Long,
  val durationMs: Long,
  val width: Int,
  val height: Int,
  val frameRate: Float,
  val bitrateBps: Long,
  val folderName: String,
  val isFavorite: Boolean = false,
  val tagsCsv: String = "",
  val sha256Hash: String = "",
  val dHashesCsv: String = "", // Comma-separated 64-bit hex perceptual dHashes for distributed frames
  val dateAddedMs: Long = System.currentTimeMillis(),
  val lastScannedMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "video_bookmarks")
data class VideoBookmarkEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val mediaUri: String,
  val mediaTitle: String,
  val positionMs: Long,
  val note: String = "",
  val tagColorHex: String = "#E5B95C",
  val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
  tableName = "media_tags",
  indices = [Index("name", unique = true)],
)
data class MediaTagEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  val colorHex: String = "#38BDF8",
  val isPinnedFavorite: Boolean = false,
  val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "vault_items")
data class VaultItemEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val originalName: String,
  val encryptedFilePath: String,
  val mimeType: String,
  val sizeBytes: Long,
  val durationMs: Long,
  val lockedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "task_logs")
data class TaskLogEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val taskType: String, // SCAN, DUPLICATE_CHECK, CODEC_AUDIT, IMPORT, EXPORT, CLIP, GIF, WIFI, DLNA, PIPELINE
  val title: String,
  val details: String,
  val status: String, // RUNNING, SUCCESS, WARNING, FAILED
  val bytesProcessed: Long = 0L,
  val durationMs: Long = 0L,
  val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
  tableName = "playback_progress",
  indices = [Index("mediaUri", unique = true)],
)
data class PlaybackProgressEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val mediaUri: String,
  val positionMs: Long,
  val durationMs: Long,
  val playbackSpeed: Float = 1.0f,
  val loopStartMs: Long? = null,
  val loopEndMs: Long? = null,
  val updatedAt: Long = System.currentTimeMillis(),
)

package com.example.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.db.entity.MediaAssetEntity
import com.example.data.local.db.entity.MediaTagEntity
import com.example.data.local.db.entity.PlaybackProgressEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.local.db.entity.VaultItemEntity
import com.example.data.local.db.entity.VideoBookmarkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaAndSystemDao {
  @Query("SELECT * FROM media_assets ORDER BY dateAddedMs DESC")
  fun observeAllMedia(): Flow<List<MediaAssetEntity>>

  @Query("SELECT * FROM media_assets ORDER BY dateAddedMs DESC")
  suspend fun getAllMediaSnapshot(): List<MediaAssetEntity>

  @Query("SELECT * FROM media_assets WHERE uriString = :uriString LIMIT 1")
  suspend fun getMediaByUri(uriString: String): MediaAssetEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMediaAsset(asset: MediaAssetEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMediaAssets(assets: List<MediaAssetEntity>)

  @Query("UPDATE media_assets SET isFavorite = :isFavorite WHERE id = :id")
  suspend fun setFavorite(id: Long, isFavorite: Boolean)

  @Query("UPDATE media_assets SET tagsCsv = :tagsCsv WHERE id = :id")
  suspend fun updateMediaTags(id: Long, tagsCsv: String)

  @Query("DELETE FROM media_assets WHERE id = :id")
  suspend fun deleteMediaById(id: Long)

  @Query("SELECT * FROM video_bookmarks ORDER BY createdAt DESC")
  fun observeBookmarks(): Flow<List<VideoBookmarkEntity>>

  @Query("SELECT * FROM video_bookmarks WHERE mediaUri = :mediaUri ORDER BY positionMs ASC")
  fun observeBookmarksForMedia(mediaUri: String): Flow<List<VideoBookmarkEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertBookmark(bookmark: VideoBookmarkEntity): Long

  @Query("DELETE FROM video_bookmarks WHERE id = :id")
  suspend fun deleteBookmark(id: Long)

  @Query("SELECT * FROM playback_progress WHERE mediaUri = :mediaUri LIMIT 1")
  suspend fun getPlaybackProgress(mediaUri: String): PlaybackProgressEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPlaybackProgress(progress: PlaybackProgressEntity): Long

  @Query("SELECT * FROM media_tags ORDER BY isPinnedFavorite DESC, name ASC")
  fun observeTags(): Flow<List<MediaTagEntity>>

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertTag(tag: MediaTagEntity): Long

  @Query("DELETE FROM media_tags WHERE id = :id")
  suspend fun deleteTag(id: Long)

  @Query("SELECT * FROM vault_items ORDER BY lockedAt DESC")
  fun observeVaultItems(): Flow<List<VaultItemEntity>>

  @Query("SELECT * FROM vault_items ORDER BY lockedAt DESC")
  suspend fun getVaultItemsSnapshot(): List<VaultItemEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertVaultItem(item: VaultItemEntity): Long

  @Query("DELETE FROM vault_items WHERE id = :id")
  suspend fun deleteVaultItem(id: Long)

  @Query("SELECT * FROM task_logs ORDER BY createdAt DESC LIMIT 100")
  fun observeTaskLogs(): Flow<List<TaskLogEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertTaskLog(log: TaskLogEntity): Long

  @Query("DELETE FROM task_logs")
  suspend fun clearTaskLogs()
}

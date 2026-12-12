package com.example.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.db.entity.AutomationRecipeEntity
import com.example.data.local.db.entity.ClipboardUrlHistoryEntity
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.data.local.db.entity.ProjectEntity
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudioDao {
  @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
  fun observeProjects(): Flow<List<ProjectEntity>>

  @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
  suspend fun getProjectById(id: Long): ProjectEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertProject(project: ProjectEntity): Long

  @Query("DELETE FROM projects WHERE id = :id")
  suspend fun deleteProject(id: Long)

  @Query("SELECT COUNT(*) FROM projects")
  fun observeProjectCount(): Flow<Int>

  @Query("SELECT * FROM personal_templates ORDER BY usageCount DESC, createdAt DESC")
  fun observeTemplates(): Flow<List<PersonalTemplateEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertTemplate(template: PersonalTemplateEntity): Long

  @Query("DELETE FROM personal_templates WHERE id = :id")
  suspend fun deleteTemplate(id: Long)

  @Query("SELECT * FROM automation_recipes ORDER BY createdAt DESC")
  fun observeAutomationRecipes(): Flow<List<AutomationRecipeEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertRecipe(recipe: AutomationRecipeEntity): Long

  @Query("DELETE FROM automation_recipes WHERE id = :id")
  suspend fun deleteRecipe(id: Long)

  @Query("SELECT * FROM download_records ORDER BY createdAt DESC")
  fun observeDownloadRecords(): Flow<List<DownloadRecordEntity>>

  @Query("SELECT * FROM download_records WHERE id = :id LIMIT 1")
  suspend fun getDownloadById(id: Long): DownloadRecordEntity?

  @Query(
    "SELECT * FROM download_records WHERE (sourceUrl = :url OR canonicalUrl = :canonicalUrl) AND status = 'COMPLETED' LIMIT 1"
  )
  suspend fun findCompletedDuplicateDownload(url: String, canonicalUrl: String): DownloadRecordEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertDownloadRecord(record: DownloadRecordEntity): Long

  @Update
  suspend fun updateDownloadRecord(record: DownloadRecordEntity)

  @Query("UPDATE download_records SET status = :status WHERE id = :id")
  suspend fun updateDownloadStatus(id: Long, status: String)

  @Query(
    "UPDATE download_records SET status = :status, progressPercent = :progress, bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, speedBytesPerSec = :speedBytesPerSec WHERE id = :id"
  )
  suspend fun updateDownloadProgress(
    id: Long,
    status: String,
    progress: Int,
    bytesDownloaded: Long,
    totalBytes: Long,
    speedBytesPerSec: Long,
  )

  @Query("UPDATE download_records SET workRequestId = :workId WHERE id = :id")
  suspend fun updateDownloadWorkId(id: Long, workId: String)

  @Query("DELETE FROM download_records WHERE id = :id")
  suspend fun deleteDownloadRecord(id: Long)

  @Query("SELECT COALESCE(SUM(bytesDownloaded), 0) FROM download_records")
  fun observeTotalDownloadedBytes(): Flow<Long>

  @Query("SELECT * FROM clipboard_url_history ORDER BY lastUsedAt DESC LIMIT 30")
  fun observeClipboardHistory(): Flow<List<ClipboardUrlHistoryEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertClipboardHistory(item: ClipboardUrlHistoryEntity): Long

  @Query("DELETE FROM clipboard_url_history WHERE id = :id")
  suspend fun deleteClipboardHistory(id: Long)

  @Query("DELETE FROM clipboard_url_history")
  suspend fun clearClipboardHistory()

  @Query("SELECT * FROM playlist_subscriptions ORDER BY lastCheckedAt DESC")
  fun observePlaylistSubscriptions(): Flow<List<PlaylistSubscriptionEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPlaylistSubscription(sub: PlaylistSubscriptionEntity): Long

  @Query("DELETE FROM playlist_subscriptions WHERE id = :id")
  suspend fun deletePlaylistSubscription(id: Long)

  @Query("SELECT * FROM teleprompter_scripts ORDER BY updatedAt DESC")
  fun observeScripts(): Flow<List<TeleprompterScriptEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertScript(script: TeleprompterScriptEntity): Long

  @Query("DELETE FROM teleprompter_scripts WHERE id = :scriptId")
  suspend fun deleteScript(scriptId: Long)

  @Query("SELECT * FROM teleprompter_scenes WHERE scriptId = :scriptId ORDER BY sceneOrder ASC")
  fun observeScenesForScript(scriptId: Long): Flow<List<TeleprompterSceneEntity>>

  @Query("SELECT * FROM teleprompter_scenes WHERE scriptId = :scriptId ORDER BY sceneOrder ASC")
  suspend fun getScenesForScriptOnce(scriptId: Long): List<TeleprompterSceneEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertScene(scene: TeleprompterSceneEntity): Long

  @Query("DELETE FROM teleprompter_scenes WHERE id = :sceneId")
  suspend fun deleteScene(sceneId: Long)

  @Query("UPDATE teleprompter_scenes SET recordedTakeUri = :uri, takeCount = takeCount + 1 WHERE id = :sceneId")
  suspend fun updateSceneTake(sceneId: Long, uri: String)

  @Update
  suspend fun updateProject(project: ProjectEntity)
}

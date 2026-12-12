package com.example.data.repository

import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.AutomationRecipeEntity
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.data.local.db.entity.ProjectEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.data.local.db.entity.VaultItemEntity
import com.example.data.local.db.entity.VideoBookmarkEntity
import kotlinx.coroutines.flow.Flow

class StudioRepository(
  private val studioDao: StudioDao,
  private val mediaAndSystemDao: MediaAndSystemDao,
) {
  val projectsFlow: Flow<List<ProjectEntity>> = studioDao.observeProjects()
  val templatesFlow: Flow<List<PersonalTemplateEntity>> = studioDao.observeTemplates()
  val recipesFlow: Flow<List<AutomationRecipeEntity>> = studioDao.observeAutomationRecipes()
  val downloadsFlow: Flow<List<DownloadRecordEntity>> = studioDao.observeDownloadRecords()
  val playlistsFlow: Flow<List<PlaylistSubscriptionEntity>> = studioDao.observePlaylistSubscriptions()
  val scriptsFlow: Flow<List<TeleprompterScriptEntity>> = studioDao.observeScripts()
  val bookmarksFlow: Flow<List<VideoBookmarkEntity>> = mediaAndSystemDao.observeBookmarks()
  val vaultItemsFlow: Flow<List<VaultItemEntity>> = mediaAndSystemDao.observeVaultItems()
  val taskLogsFlow: Flow<List<TaskLogEntity>> = mediaAndSystemDao.observeTaskLogs()

  suspend fun createDraftProject(
    title: String,
    targetResolution: String,
    aspectRatio: String,
  ): Long {
    val id =
      studioDao.upsertProject(
        ProjectEntity(
          title = title.trim().ifEmpty { "مشروع فيديو جديد" },
          status = "DRAFT",
          targetResolution = targetResolution,
          aspectRatio = aspectRatio,
        )
      )
    mediaAndSystemDao.insertTaskLog(
      TaskLogEntity(
        taskType = "PROJECT",
        title = "إنشاء مسودة مشروع",
        details = "$title • $targetResolution ($aspectRatio)",
        status = "SUCCESS",
      )
    )
    return id
  }

  suspend fun deleteProject(id: Long) {
    studioDao.deleteProject(id)
  }

  suspend fun logCodecAudit(hardwareCount: Int) {
    mediaAndSystemDao.insertTaskLog(
      TaskLogEntity(
        taskType = "CODEC_AUDIT",
        title = "فحص قدرات الترميز بالعتاد",
        details = "تم رصد $hardwareCount وحدة ترميز مدعومة بالعتاد",
        status = "SUCCESS",
      )
    )
  }

  fun observeScenesForScript(scriptId: Long): Flow<List<TeleprompterSceneEntity>> =
    studioDao.observeScenesForScript(scriptId)

  suspend fun saveScript(script: TeleprompterScriptEntity): Long =
    studioDao.upsertScript(script.copy(updatedAt = System.currentTimeMillis()))

  suspend fun deleteScript(scriptId: Long) {
    studioDao.deleteScript(scriptId)
  }

  suspend fun saveScene(scene: TeleprompterSceneEntity): Long =
    studioDao.upsertScene(scene)

  suspend fun deleteScene(sceneId: Long) {
    studioDao.deleteScene(sceneId)
  }

  suspend fun recordSceneTake(sceneId: Long, takeUri: String) {
    studioDao.updateSceneTake(sceneId, takeUri)
  }
}

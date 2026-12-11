package com.example.domain.automation

import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.AutomationRecipeEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import kotlinx.coroutines.flow.first

enum class PipelineStepType(val id: String, val labelAr: String) {
  RESCAN_SAF("RESCAN_SAF", "إعادة فحص مجلدات SAF"),
  AUDIT_DUPLICATES("AUDIT_DUPLICATES", "كشف التكرار البصري dHash و SHA-256"),
  AUDIT_LARGE_FILES("AUDIT_LARGE_FILES", "حصر الملفات الضخمة"),
  AUDIT_CODECS("AUDIT_CODECS", "فحص قدرات العتاد MediaCodecList"),
  PREPARE_WIFI_PORTAL("PREPARE_WIFI_PORTAL", "تجهيز فهرس البوابة اللاسلكية"),
}

data class PipelineExecutionResult(
  val recipeName: String,
  val stepsExecuted: Int,
  val summaryAr: String,
)

class AutomationPipelineEngine(
  private val mediaRepository: MediaRepository,
  private val studioDao: StudioDao,
  private val mediaDao: MediaAndSystemDao,
  private val settingsRepository: SettingsRepository,
) {

  suspend fun seedDefaultRecipesIfEmpty() {
    val existing = studioDao.observeAutomationRecipes().first()
    if (existing.isNotEmpty()) return

    val defaults =
      listOf(
        AutomationRecipeEntity(
          name = "فحص وتنظيف المكتبة الشامل",
          triggerType = "MANUAL_BATCH",
          actionsJson =
            "${PipelineStepType.RESCAN_SAF.id},${PipelineStepType.AUDIT_DUPLICATES.id},${PipelineStepType.AUDIT_LARGE_FILES.id}",
        ),
        AutomationRecipeEntity(
          name = "تدقيق الجاهزية والعتاد السريع",
          triggerType = "MANUAL_BATCH",
          actionsJson = "${PipelineStepType.AUDIT_CODECS.id},${PipelineStepType.PREPARE_WIFI_PORTAL.id}",
        ),
      )
    defaults.forEach { studioDao.upsertRecipe(it) }
  }

  suspend fun runRecipe(recipe: AutomationRecipeEntity): PipelineExecutionResult {
    val startMs = System.currentTimeMillis()
    val stepIds =
      recipe.actionsJson
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    val settings = settingsRepository.settingsFlow.first()
    val summaries = mutableListOf<String>()

    for (stepId in stepIds) {
      when (stepId) {
        PipelineStepType.RESCAN_SAF.id -> {
          val scanned = mediaRepository.rescanAllConnectedFolders()
          summaries.add("فحص SAF ($scanned فيديو)")
        }
        PipelineStepType.AUDIT_DUPLICATES.id -> {
          val media = mediaRepository.allMediaFlow.first()
          val dups = mediaRepository.computeDuplicates(media, settings.dHashHammingThreshold)
          summaries.add("التكرار (${dups.size} مجموعة)")
        }
        PipelineStepType.AUDIT_LARGE_FILES.id -> {
          val media = mediaRepository.allMediaFlow.first()
          val thresholdBytes = settings.largeFileThresholdMb.toLong() * 1024L * 1024L
          val largeCount = media.count { it.sizeBytes >= thresholdBytes }
          summaries.add("الملفات الضخمة ($largeCount)")
        }
        PipelineStepType.AUDIT_CODECS.id -> {
          val codecs = mediaRepository.inspectHardwareCodecs()
          summaries.add("العتاد (${codecs.count { it.isHardwareAccelerated }} وحدة)")
        }
        PipelineStepType.PREPARE_WIFI_PORTAL.id -> {
          val media = mediaRepository.allMediaFlow.first()
          summaries.add("فهرس البوابة (${media.size} عنصر)")
        }
      }
    }

    val summaryText =
      if (summaries.isEmpty()) "اكتملت الوصفة" else summaries.joinToString(" • ")

    studioDao.upsertRecipe(recipe.copy(lastRunAt = System.currentTimeMillis()))
    mediaDao.insertTaskLog(
      TaskLogEntity(
        taskType = "PIPELINE",
        title = "تشغيل وصفة: ${recipe.name}",
        details = summaryText,
        status = "SUCCESS",
        durationMs = System.currentTimeMillis() - startMs,
      )
    )

    return PipelineExecutionResult(
      recipeName = recipe.name,
      stepsExecuted = stepIds.size,
      summaryAr = summaryText,
    )
  }
}

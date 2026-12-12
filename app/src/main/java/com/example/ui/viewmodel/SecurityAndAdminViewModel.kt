package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.local.db.entity.VaultItemEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.MediaAsset
import com.example.domain.util.Formatters
import com.example.security.BackupRestoreSummary
import com.example.security.CleanableCategory
import com.example.security.CleanableStorageReport
import com.example.security.DeviceHealthSnapshot
import com.example.security.DiagnosticExportResult
import com.example.security.EncryptedShareAndBackupEngine
import com.example.security.EncryptedShareResult
import com.example.security.FloatingToolboxService
import com.example.security.PrivateVaultEngine
import com.example.security.StorageCleanerAndDiagnosticsEngine
import com.example.security.ThermalAndBatteryGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SecurityAndAdminUiState(
  val settings: AppSettings = AppSettings(),
  val vaultItems: List<VaultItemEntity> = emptyList(),
  val vaultUnlocked: Boolean = false,
  val libraryMedia: List<MediaAsset> = emptyList(),
  val deviceHealth: DeviceHealthSnapshot? = null,
  val cleanableReport: CleanableStorageReport = CleanableStorageReport(),
  val selectedCleanCategories: Set<CleanableCategory> = CleanableCategory.entries.toSet(),
  val lastEncryptedShare: EncryptedShareResult? = null,
  val lastDiagnosticExport: DiagnosticExportResult? = null,
  val lastBackupSummary: BackupRestoreSummary? = null,
  val taskLogsCount: Int = 0,
  val floatingServiceRunning: Boolean = false,
  val isBusy: Boolean = false,
  val statusMessage: String? = null,
)

class SecurityAndAdminViewModel(
  application: Application,
  private val studioDao: StudioDao,
  private val mediaDao: MediaAndSystemDao,
  private val mediaRepository: MediaRepository,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val _uiState = MutableStateFlow(SecurityAndAdminUiState())
  val uiState: StateFlow<SecurityAndAdminUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      settingsRepository.settingsFlow.collect { s ->
        _uiState.update { it.copy(settings = s) }
      }
    }
    viewModelScope.launch {
      mediaDao.observeVaultItems().collect { items ->
        _uiState.update { it.copy(vaultItems = items) }
      }
    }
    viewModelScope.launch {
      mediaRepository.allMediaFlow.collect { media ->
        _uiState.update { it.copy(libraryMedia = media) }
      }
    }
    viewModelScope.launch {
      mediaDao.observeTaskLogs().collect { logs ->
        _uiState.update { it.copy(taskLogsCount = logs.size) }
      }
    }
    viewModelScope.launch {
      FloatingToolboxService.isRunning.collect { running ->
        _uiState.update { it.copy(floatingServiceRunning = running) }
      }
    }
    refreshDeviceHealth()
    refreshStorageScan()
  }

  fun unlockVault() {
    _uiState.update { it.copy(vaultUnlocked = true, statusMessage = "تم فتح الخزنة الخاصة") }
  }

  fun lockVault() {
    PrivateVaultEngine.clearDecryptedPlaybackCache(getApplication())
    _uiState.update { it.copy(vaultUnlocked = false, statusMessage = "تم قفل الخزنة الخاصة") }
  }

  fun setOrUpdateVaultPin(pin: String) {
    val clean = pin.trim()
    if (clean.length < 4) {
      _uiState.update { it.copy(statusMessage = "رمز القفل يجب أن يكون 4 أرقام أو أحرف على الأقل") }
      return
    }
    viewModelScope.launch {
      val hash = withContext(Dispatchers.Default) { PrivateVaultEngine.hashPinPbkdf2(clean) }
      settingsRepository.setVaultPinHash(hash)
      _uiState.update { it.copy(vaultUnlocked = true, statusMessage = "تم حفظ رمز القفل الاحتياطي وتفعيل الخزنة") }
    }
  }

  fun verifyVaultPinAndUnlock(pin: String, onResult: (Boolean) -> Unit) {
    val clean = pin.trim()
    viewModelScope.launch {
      val storedHash = settingsRepository.settingsFlow.first().vaultPinHash
      if (storedHash.isBlank()) {
        onResult(false)
        return@launch
      }
      val ok = withContext(Dispatchers.Default) { PrivateVaultEngine.verifyPinPbkdf2(clean, storedHash) }
      if (ok) {
        _uiState.update { it.copy(vaultUnlocked = true, statusMessage = "تم التحقق وفتح الخزنة") }
      } else {
        _uiState.update { it.copy(statusMessage = "رمز القفل غير صحيح") }
      }
      onResult(ok)
    }
  }

  fun importVideoToVault(sourceUri: Uri) {
    if (_uiState.value.isBusy || !com.example.domain.util.GlobalActionDebouncer.instance.allow("vault_import")) return
    val srcBytes = com.example.domain.util.StoragePreflightGuard.estimateMediaUriBytes(getApplication(), sourceUri.toString())
    val space = com.example.domain.util.StoragePreflightGuard.checkStorageForTask(getApplication(), srcBytes)
    if (!space.hasEnoughSpace) {
      _uiState.update { it.copy(statusMessage = space.messageAr) }
      return
    }
    viewModelScope.launch {
      val t0 = System.currentTimeMillis()
      _uiState.update { it.copy(isBusy = true) }
      val imported = PrivateVaultEngine.importToVault(getApplication(), sourceUri.toString(), mediaDao)
      if (imported != null) {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "PRIVATE_VAULT",
            title = "تشفير ونقل للخزنة: ${imported.originalName}",
            details = "AES-256-GCM + عزل .nomedia",
            status = "SUCCESS",
            bytesProcessed = imported.sizeBytes,
            durationMs = System.currentTimeMillis() - t0,
          )
        )
        _uiState.update {
          it.copy(isBusy = false, statusMessage = "تم تشفير «${imported.originalName}» وعزله في الخزنة")
        }
      } else {
        _uiState.update { it.copy(isBusy = false, statusMessage = "تعذّر تشفير الفيديو وإضافته للخزنة") }
      }
      refreshStorageScan()
    }
  }

  fun openVaultItemForPlayback(item: VaultItemEntity, onReadyUri: (String, String) -> Unit) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val tmp = PrivateVaultEngine.decryptToTempFile(getApplication(), item)
      _uiState.update { it.copy(isBusy = false) }
      if (tmp != null) {
        onReadyUri(tmp.toUri().toString(), item.originalName)
      } else {
        _uiState.update { it.copy(statusMessage = "تعذّر فك تشفير الملف للتشغيل") }
      }
    }
  }

  fun restoreVaultItem(item: VaultItemEntity) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val saveFolder = settingsRepository.settingsFlow.first().saveFolderUri
      val restored = PrivateVaultEngine.restoreFromVault(getApplication(), item, saveFolder, mediaDao)
      _uiState.update {
        it.copy(
          isBusy = false,
          statusMessage =
            if (restored != null) "تمت استعادة «${restored.displayName}» إلى المعرض/مجلد الحفظ"
            else "تعذّرت استعادة الملف من الخزنة",
        )
      }
      refreshStorageScan()
    }
  }

  fun deleteVaultItem(item: VaultItemEntity) {
    viewModelScope.launch {
      PrivateVaultEngine.deleteVaultItemLocked(getApplication(), item, mediaDao)
      _uiState.update { it.copy(statusMessage = "تم حذف «${item.originalName}» نهائياً من الخزنة") }
      refreshStorageScan()
    }
  }

  fun createEncryptedShareZip(sourceUriString: String, password: String, customBaseName: String?) {
    if (_uiState.value.isBusy || !com.example.domain.util.GlobalActionDebouncer.instance.allow("aes_zip_share")) return
    if (password.length < 4) {
      _uiState.update { it.copy(statusMessage = "أدخل كلمة مرور من 4 أحرف على الأقل") }
      return
    }
    val srcBytes = com.example.domain.util.StoragePreflightGuard.estimateMediaUriBytes(getApplication(), sourceUriString)
    val space = com.example.domain.util.StoragePreflightGuard.checkStorageForTask(getApplication(), srcBytes)
    if (!space.hasEnoughSpace) {
      _uiState.update { it.copy(statusMessage = space.messageAr) }
      return
    }
    viewModelScope.launch {
      val t0 = System.currentTimeMillis()
      _uiState.update { it.copy(isBusy = true) }
      val saveFolder = settingsRepository.settingsFlow.first().saveFolderUri
      val result =
        EncryptedShareAndBackupEngine.createPasswordProtectedZip(
          context = getApplication(),
          sourceUriString = sourceUriString,
          password = password,
          customBaseName = customBaseName,
          saveToSafFolderUri = saveFolder,
        )
      if (result != null) {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "AES_ZIP_SHARE",
            title = "حزمة ZIP مشفّرة: ${result.zipFile.name}",
            details = "تشفير AES-256 محمي بكلمة مرور",
            status = "SUCCESS",
            bytesProcessed = result.sizeBytes,
            durationMs = System.currentTimeMillis() - t0,
          )
        )
        _uiState.update {
          it.copy(
            isBusy = false,
            lastEncryptedShare = result,
            statusMessage = "تم إنشاء حزمة ZIP مشفّرة (${Formatters.formatBytes(result.sizeBytes)})",
          )
        }
      } else {
        _uiState.update { it.copy(isBusy = false, statusMessage = "فشل إنشاء الأرشيف المشفّر") }
      }
      refreshStorageScan()
    }
  }

  fun createEncryptedShareFromVaultItem(item: VaultItemEntity, password: String) {
    if (password.length < 4) {
      _uiState.update { it.copy(statusMessage = "أدخل كلمة مرور من 4 أحرف على الأقل") }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val decTemp = PrivateVaultEngine.decryptToTempFile(getApplication(), item, purposeDirName = "vault_restore")
      if (decTemp == null) {
        _uiState.update { it.copy(isBusy = false, statusMessage = "تعذّر تجهيز ملف الخزنة للتشفير") }
        return@launch
      }
      val saveFolder = settingsRepository.settingsFlow.first().saveFolderUri
      val res =
        try {
          EncryptedShareAndBackupEngine.createPasswordProtectedZip(
            context = getApplication(),
            sourceUriString = decTemp.toUri().toString(),
            password = password,
            customBaseName = item.originalName,
            saveToSafFolderUri = saveFolder,
          )
        } finally {
          decTemp.delete()
        }
      _uiState.update {
        it.copy(
          isBusy = false,
          lastEncryptedShare = res,
          statusMessage =
            if (res != null) "تم تغليف «${item.originalName}» في ZIP مشفّر AES-256"
            else "تعذّر تغليف الملف",
        )
      }
      refreshStorageScan()
    }
  }

  fun refreshDeviceHealth() {
    val snap = ThermalAndBatteryGuard.readDeviceHealth(getApplication())
    _uiState.update { it.copy(deviceHealth = snap) }
  }

  fun refreshStorageScan() {
    viewModelScope.launch {
      val report = StorageCleanerAndDiagnosticsEngine.scanCleanableStorage(getApplication())
      _uiState.update { it.copy(cleanableReport = report) }
    }
  }

  fun toggleCleanCategory(category: CleanableCategory) {
    _uiState.update { state ->
      val next = state.selectedCleanCategories.toMutableSet()
      if (!next.add(category)) next.remove(category)
      state.copy(selectedCleanCategories = next)
    }
  }

  fun cleanSelectedCategories() {
    val selected = _uiState.value.selectedCleanCategories
    if (selected.isEmpty()) {
      _uiState.update { it.copy(statusMessage = "اختر فئة واحدة على الأقل للتنظيف") }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val freed = StorageCleanerAndDiagnosticsEngine.cleanCategories(getApplication(), selected)
      val refreshed = StorageCleanerAndDiagnosticsEngine.scanCleanableStorage(getApplication())
      mediaDao.insertTaskLog(
        TaskLogEntity(
          taskType = "STORAGE_CLEAN",
          title = "تنظيف الكاش الذكي",
          details = "تحرير ${Formatters.formatBytes(freed)} من الملفات المؤقتة دون مساس الخزنة",
          status = "SUCCESS",
          bytesProcessed = freed,
        )
      )
      _uiState.update {
        it.copy(
          isBusy = false,
          cleanableReport = refreshed,
          statusMessage = "تم تحرير ${Formatters.formatBytes(freed)} بأمان",
        )
      }
    }
  }

  fun exportDiagnosticReport() {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val logs = mediaDao.observeTaskLogs().first()
      val settings = settingsRepository.settingsFlow.first()
      val res = StorageCleanerAndDiagnosticsEngine.exportDiagnosticLogFile(getApplication(), logs, settings)
      _uiState.update {
        it.copy(
          isBusy = false,
          lastDiagnosticExport = res,
          statusMessage =
            if (res != null) "تم توليد سجل التشخيص (${Formatters.formatBytes(res.sizeBytes)})"
            else "تعذّر إنشاء سجل التشخيص",
        )
      }
      refreshStorageScan()
    }
  }

  fun saveDiagnosticReportToSaf(targetUri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true) }
      val logs = mediaDao.observeTaskLogs().first()
      val settings = settingsRepository.settingsFlow.first()
      val ok = StorageCleanerAndDiagnosticsEngine.writeDiagnosticLogToSafUri(getApplication(), targetUri, logs, settings)
      _uiState.update {
        it.copy(
          isBusy = false,
          statusMessage = if (ok) "تم حفظ سجل التشخيص في المجلد المختار" else "تعذّر حفظ سجل التشخيص",
        )
      }
    }
  }

  fun exportFullBackup(targetUri: Uri) {
    if (_uiState.value.isBusy || !com.example.domain.util.GlobalActionDebouncer.instance.allow("full_backup")) return
    val space = com.example.domain.util.StoragePreflightGuard.checkStorageForTask(getApplication(), 16L * 1024L * 1024L)
    if (!space.hasEnoughSpace) {
      _uiState.update { it.copy(statusMessage = space.messageAr) }
      return
    }
    viewModelScope.launch {
      val t0 = System.currentTimeMillis()
      _uiState.update { it.copy(isBusy = true) }
      val ok =
        EncryptedShareAndBackupEngine.exportFullBackupToSafUri(
          context = getApplication(),
          targetUri = targetUri,
          studioDao = studioDao,
          mediaDao = mediaDao,
          settingsRepository = settingsRepository,
        )
      if (ok) {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "FULL_BACKUP",
            title = "تصدير نسخة احتياطية كاملة ZIP",
            details = "المشاريع والقوالب والسكريبتات والإعدادات",
            status = "SUCCESS",
            durationMs = System.currentTimeMillis() - t0,
          )
        )
      }
      _uiState.update {
        it.copy(
          isBusy = false,
          statusMessage =
            if (ok) "تم تصدير النسخة الاحتياطية الشاملة بنجاح"
            else "تعذّر تصدير النسخة الاحتياطية",
        )
      }
    }
  }

  fun importFullBackup(sourceUri: Uri) {
    viewModelScope.launch {
      val t0 = System.currentTimeMillis()
      _uiState.update { it.copy(isBusy = true) }
      val summary =
        EncryptedShareAndBackupEngine.importFullBackupFromSafUri(
          context = getApplication(),
          sourceUri = sourceUri,
          studioDao = studioDao,
          mediaDao = mediaDao,
          settingsRepository = settingsRepository,
        )
      if (summary != null) {
        mediaDao.insertTaskLog(
          TaskLogEntity(
            taskType = "FULL_RESTORE",
            title = "استعادة نسخة احتياطية كاملة",
            details = "مشاريع=${summary.projectsRestored}، قوالب=${summary.templatesRestored}، سكريبتات=${summary.scriptsRestored}",
            status = "SUCCESS",
            durationMs = System.currentTimeMillis() - t0,
          )
        )
      }
      _uiState.update {
        it.copy(
          isBusy = false,
          lastBackupSummary = summary,
          statusMessage =
            if (summary != null) {
              "تمت استعادة ${summary.projectsRestored} مشاريع و ${summary.scriptsRestored} سكريبتات و ${summary.templatesRestored} قوالب"
            } else {
              "ملف النسخة الاحتياطية غير صالح أو تالف"
            },
        )
      }
    }
  }

  fun clearStatusMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }

  class Factory(
    private val application: Application,
    private val studioDao: StudioDao,
    private val mediaDao: MediaAndSystemDao,
    private val mediaRepository: MediaRepository,
    private val settingsRepository: SettingsRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return SecurityAndAdminViewModel(
        application = application,
        studioDao = studioDao,
        mediaDao = mediaDao,
        mediaRepository = mediaRepository,
        settingsRepository = settingsRepository,
      ) as T
    }
  }
}
